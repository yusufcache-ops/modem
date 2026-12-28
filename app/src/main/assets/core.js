(function () {
  if (window.__md) return;
  var MAC = /\b(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}\b/i, MACG = /\b(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}\b/gi;
  var IP4 = /\b\d{1,3}(?:\.\d{1,3}){3}\b/;

  function docs() {
    var out = [document];
    for (var i = 0; i < out.length; i++) {
      var f = out[i].querySelectorAll('iframe,frame');
      for (var j = 0; j < f.length; j++) try { if (f[j].contentDocument) out.push(f[j].contentDocument); } catch (e) {}
    }
    return out;
  }
  function visible(e) { return !!(e && e.getClientRects().length && getComputedStyle(e).visibility !== 'hidden'); }
  function all(sel) {
    var r = [];
    docs().forEach(function (d) { r = r.concat([].slice.call(d.querySelectorAll(sel))); });
    return r;
  }
  function passBox() { return all('input[type=password]').filter(visible)[0]; }
  function set(e, v) {
    var w = e.ownerDocument.defaultView;
    Object.getOwnPropertyDescriptor(w.HTMLInputElement.prototype, 'value').set.call(e, v);
    ['input', 'keyup', 'change'].forEach(function (n) { e.dispatchEvent(new w.Event(n, { bubbles: true })); });
  }
  function leaves(el) {
    var w = el.ownerDocument.createTreeWalker(el, 4), a = [], n;
    while ((n = w.nextNode())) {
      var tag = n.parentNode.nodeName, t = n.nodeValue.trim();
      if (t && tag !== 'SCRIPT' && tag !== 'STYLE') a.push({ t: t, el: n.parentNode });
    }
    return a;
  }

  function txt(el) { return leaves(el).map(function (x) { return x.t; }).join(' '); }

  // Kaydedilen isteklerin yapısını öğrenir. Ad, MAC, IP, şifre ve oturum değerleri burada gizlenir.
  function mask(k, v) {
    if (/pass|psk|key|token|sess|mac|name|ssid|user|addr|ip|url/i.test(k)) return v ? '***' : '';
    if (/^(IF_ACTION|_InstID)/.test(k)) return v.slice(0, 40);
    return MAC.test(v) || IP4.test(v) || v.length > 16 ? '***' : v;
  }
  window.__mdPosts = [];
  var P = XMLHttpRequest.prototype, open = P.open, send = P.send, head = P.setRequestHeader;
  P.open = function (m, u) { this.__r = { m: String(m).toUpperCase(), u: String(u), h: [] }; return open.apply(this, arguments); };
  P.setRequestHeader = function (k, v) { if (this.__r) this.__r.h.push(k + '(' + String(v).length + ')'); return head.apply(this, arguments); };
  P.send = function (b) {
    var r = this.__r;
    if (r && r.m === 'POST' && !/login/i.test(r.u)) {
      var e = { u: r.u, h: r.h, b: '', r: '' };
      if (typeof b === 'string') {
        var ps = []; new URLSearchParams(b).forEach(function (v, k) { ps.push(k.slice(0, 40) + '=' + mask(k, v)); });
        e.b = ps.join('&');
      } else e.b = b ? '[' + Object.prototype.toString.call(b) + ']' : '';
      this.addEventListener('load', function () {
        var t = ''; try { t = this.responseText; } catch (x) {}
        var m = t.match(/<IF_ERRORSTR>([^<]{0,60})/);
        e.r = this.status + ' ' + (m ? m[1] : t.length + ' karakter');
        window.__mdPosts.push(e);
      });
    }
    return send.apply(this, arguments);
  };

  window.__md = {
    takePosts: function () { return window.__mdPosts.splice(0); },

    // Giriş kutularını bulur; yalnızca bir kez çağrılır, yeniden denemez (modem kilitlenmesin).
    login: function (user, pass) {
      var p = passBox();
      if (!p) return 'kutu-yok';
      var d = p.ownerDocument;
      var u = d.getElementById('Frm_Username') || [].slice.call(d.querySelectorAll('input')).filter(function (e) {
        return visible(e) && /^(text|)$/.test(e.getAttribute('type') || '');
      })[0];
      if (!u) return 'kullanici-kutusu-yok';
      set(u, user); set(p, pass);
      var b = d.getElementById('LoginId');
      if (!visible(b)) b = [].slice.call(d.querySelectorAll('button,input[type=submit],input[type=button],a')).filter(function (e) {
        return visible(e) && /giri[şs]|oturum a|log ?in|sign ?in/i.test((e.value || '') + ' ' + e.textContent);
      })[0];
      if (!b) return 'dugme-yok';
      b.click();
      return 'basildi';
    },

    state: function () {
      var body = docs().map(function (d) { return d.body ? d.body.innerText : ''; }).join('\n');
      var fw = body.match(/\b[FH]\d{3,4}\w*\s+V[\w.]+/);
      var seen = {}, list = [];
      docs().forEach(function (d) {
        if (!d.body) return;
        leaves(d.body).forEach(function (l) {
          var m = l.t.match(MAC);
          if (!m) return;
          var row = l.el, hops = 0;
          while (row && hops++ < 6 && !IP4.test(txt(row))) row = row.parentElement;
          if (!row || !IP4.test(txt(row))) return;
          var macs = {};
          leaves(row).forEach(function (x) { (x.t.match(MACG) || []).forEach(function (q) { macs[q.toLowerCase()] = 1; }); });
          if (Object.keys(macs).length > 1) return;
          var name = leaves(row).filter(function (x) {
            return !MAC.test(x.t) && !IP4.test(x.t) && !/^[0-9a-f:]*:[0-9a-f:]*$/i.test(x.t) && !/^[-\d\s]*$/.test(x.t);
          })[0];
          var k = m[0].toLowerCase().replace(/-/g, ':');
          if (seen[k]) return;
          seen[k] = 1;
          list.push({ name: name ? name.t : '', mac: k, ip: txt(row).match(IP4)[0] });
        });
      });
      return {
        login: !!passBox(),
        logged: all('a,span,div,button').some(function (e) {
          return visible(e) && /^(çıkış yap|çıkış|logout|log out)$/i.test(e.textContent.trim());
        }),
        fw: fw ? fw[0] : '',
        text: passBox() ? body.replace(/\s+/g, ' ').trim().slice(0, 400) : '',
        devices: list
      };
    },

    // Sayfanın zaten okuduğu veri adreslerini bir kez daha okur; yalnızca alan ADLARINI saklar, değerleri değil.
    probe: function (urls) {
      window.__mdProbe = null;
      Promise.all(urls.map(function (u) {
        return fetch(u, { credentials: 'same-origin' }).then(function (r) { return r.text().then(function (t) {
          var n = {}, m, re = /<ParaName>([^<]{1,60})<\/ParaName>|<(OBJ_[A-Z0-9_]+)|"([A-Za-z_]\w{0,40})"\s*:/g;
          while ((m = re.exec(t))) n[m[1] || m[2] || m[3]] = 1;
          return { u: u, s: r.status, n: Object.keys(n).slice(0, 80) };
        }); }).catch(function () { return { u: u, s: 0, n: [] }; });
      })).then(function (r) { window.__mdProbe = r; });
      return 'ok';
    }
  };
})();
