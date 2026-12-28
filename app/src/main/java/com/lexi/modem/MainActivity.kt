package com.lexi.modem

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.lexi.modem.update.UpdateState
import com.lexi.modem.update.Updater
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections

/**
 * Deneme ekranı: önce sayfasız girişi dener, sonra modem sayfasını aynı oturumla açar ve kullanıcının
 * orada kaydettiği ayarın istek yapısını öğrenir. Kendisi hiçbir ayarı değiştirmez, şifreyi saklamaz.
 */
class MainActivity : Activity() {
    private val lime = Color.parseColor("#C6F24E")
    private val soft = Color.parseColor("#9AA3A7")
    private val ui = Handler(Looper.getMainLooper())
    private val core by lazy { assets.open("core.js").bufferedReader().use { it.readText() } }

    private lateinit var address: EditText
    private lateinit var user: EditText
    private lateinit var pass: EditText
    private lateinit var go: Button
    private lateinit var status: TextView
    private lateinit var list: LinearLayout
    private lateinit var copy: Button
    private lateinit var web: WebView
    private lateinit var update: Button
    private lateinit var viaPage: Button
    private lateinit var form: LinearLayout
    private lateinit var topPane: ScrollView

    private var host = ""
    private var secret = ""
    private var tried = false
    private var direct = "denenmedi"
    private val posts = LinkedHashSet<String>()
    private var probed = false
    private var ticks = 0
    private var sinceLogin = 0
    private var found = 0
    private var fw = ""
    private var loginText = ""
    private var loginResult = "denenmedi"
    private var fields = JSONArray()
    private val requests: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun box(color: String, stroke: Boolean = false) = GradientDrawable().apply {
        cornerRadius = dp(16).toFloat()
        setColor(Color.parseColor(color))
        if (stroke) setStroke(dp(1), Color.parseColor("#2B3235"))
    }

    private fun input(hint: String, value: String, type: Int) = EditText(this).apply {
        this.hint = hint
        setText(value)
        inputType = type
        setTextColor(Color.WHITE)
        setHintTextColor(soft)
        textSize = 16f
        background = box("#14181A", true)
        setPadding(dp(16), dp(13), dp(16), dp(13))
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) }
    }

    private fun button(label: String, primary: Boolean, click: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 16f
        stateListAnimator = null
        setTextColor(if (primary) Color.BLACK else Color.WHITE)
        background = box(if (primary) "#C6F24E" else "#1D2326")
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(52)).apply { topMargin = dp(12) }
        setOnClickListener { click() }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val noSuggest = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        address = input("Modem adresi", "192.168.1.1", noSuggest)
        user = input("Kullanıcı adı", "", noSuggest)
        pass = input("Modem şifresi", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        go = button("Bağlan", true) { start(true) }
        viaPage = button("Modem sayfasından gir", false) { start(false) }.apply { visibility = View.GONE }
        update = button("Güncellemeleri denetle", false) { onUpdate() }
        status = TextView(this).apply {
            text = "Evdeki Wi-Fi'ye bağlıyken dene. Şifre kaydedilmez."
            setTextColor(soft); textSize = 14f; setPadding(0, dp(14), 0, 0); setTextIsSelectable(true)
        }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        copy = button("Raporu kopyala", false) { copyReport() }.apply { visibility = View.GONE }

        form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(20))
            addView(TextView(context).apply {
                text = "Modem ${BuildConfig.VERSION_NAME}"; textSize = 24f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            })
            listOf(address, user, pass, go, viaPage, status, list, copy, update).forEach { addView(it) }
        }
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.allowFileAccess = false
            @Suppress("DEPRECATION")
            settings.savePassword = false
            webViewClient = client
            visibility = View.GONE
        }
        topPane = ScrollView(this).apply { addView(form) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            addView(topPane, LinearLayout.LayoutParams(MATCH_PARENT, 0, 3f))
            addView(web, LinearLayout.LayoutParams(MATCH_PARENT, 0, 2f))
            setOnApplyWindowInsetsListener { v, i ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                    v.setPadding(b.left, b.top, b.right, b.bottom)
                } else @Suppress("DEPRECATION") {
                    v.setPadding(i.systemWindowInsetLeft, i.systemWindowInsetTop, i.systemWindowInsetRight, i.systemWindowInsetBottom)
                }
                i
            }
        }
        setContentView(root)
        Updater.listeners.add(onState)
        onState(Updater.state)
        Updater.check()
    }

    override fun onDestroy() {
        Updater.listeners.remove(onState)
        ui.removeCallbacksAndMessages(null)
        web.destroy()
        super.onDestroy()
    }

    private fun isPrivate(h: String): Boolean {
        val p = h.split(".").map { it.toIntOrNull() ?: return false }
        if (p.size != 4 || p.any { it !in 0..255 }) return false
        return p[0] == 10 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] in 16..31)
    }

    private fun say(text: String, color: Int = soft) { status.text = text; status.setTextColor(color) }

    private val onState: (UpdateState) -> Unit = { s ->
        update.isEnabled = s !is UpdateState.Checking && s !is UpdateState.Downloading && s !is UpdateState.Installing
        update.text = when (s) {
            UpdateState.Idle -> "Güncellemeleri denetle"
            UpdateState.Checking -> "Denetleniyor…"
            UpdateState.UpToDate -> "Uygulama güncel"
            UpdateState.Failed -> "Denetlenemedi: ${Updater.lastError}"
            is UpdateState.Available -> "Güncelle: ${s.info.name}"
            is UpdateState.Downloading -> "İndiriliyor %${s.percent}"
            is UpdateState.Installing -> "Kuruluyor…"
        }
    }

    private fun onUpdate() {
        if (Updater.state !is UpdateState.Available) return Updater.check(force = true)
        if (!packageManager.canRequestPackageInstalls()) {
            Toast.makeText(this, "Bu uygulamaya kurulum izni ver, geri dönüp tekrar bas", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        Updater.install(this)
    }

    private fun start(tryDirect: Boolean) {
        host = address.text.toString().trim().removePrefix("http://").trimEnd('/')
        secret = pass.text.toString()
        if (!isPrivate(host)) return say("Adres 192.168.1.1 gibi bir ev ağı adresi olmalı.", Color.parseColor("#FF9D5C"))
        if (user.text.isBlank() || secret.isEmpty()) return say("Kullanıcı adı ve şifreyi yaz.", Color.parseColor("#FF9D5C"))

        // Mobil veri ya da başka ağ açıkken bile isteklerin Wi-Fi'den gitmesi için.
        val cm = getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        val wifi = cm.allNetworks.firstOrNull {
            cm.getNetworkCapabilities(it)?.let { c ->
                c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            } == true
        } ?: return say("Wi-Fi bağlı görünmüyor. Ev ağına bağlanıp tekrar dene.", Color.parseColor("#FF9D5C"))
        cm.bindProcessToNetwork(wifi)

        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(pass.windowToken, 0)
        tried = false; probed = false; ticks = 0; sinceLogin = 0; found = 0
        fw = ""; loginText = ""; loginResult = "denenmedi"; fields = JSONArray(); requests.clear(); posts.clear()
        list.removeAllViews()
        copy.visibility = View.GONE
        viaPage.visibility = View.GONE
        go.isEnabled = false
        ui.removeCallbacksAndMessages(null)
        if (!tryDirect) return openPage(emptyList())

        say("Sayfa açmadan giriş deneniyor…")
        val base = "http://$host"
        val name = user.text.toString().trim()
        val key = secret
        Thread {
            val c = ModemClient(base)
            val result = runCatching { c.login(name, key); c.devices() }
            ui.post {
                if (isDestroyed) return@post
                result.onSuccess {
                    direct = "başarılı, ${it.size} cihaz"
                    openPage(c.cookieList())
                }.onFailure {
                    direct = "olmadı: ${it.message ?: it.javaClass.simpleName}"
                    finish("Sayfasız giriş $direct. İstersen bir kez \"Modem sayfasından gir\"i dene.", false)
                    viaPage.visibility = View.VISIBLE
                }
            }
        }.start()
    }

    /** Sayfasız giriş olduysa sayfa aynı oturumla açılır, ikinci bir giriş yapılmaz. */
    private fun openPage(cookies: List<String>) {
        web.visibility = View.VISIBLE
        say("Modem sayfası açılıyor…")
        val cm = CookieManager.getInstance()
        cm.removeAllCookies {
            cookies.forEach { cm.setCookie("http://$host/", "$it; path=/") }
            web.loadUrl("http://$host/")
            ui.postDelayed({ tick() }, 1500)
        }
    }

    /** Sayfadaki kayıt isteklerini saniyede bir toplar. */
    private fun watch() {
        js("__md.takePosts()") { raw ->
            val a = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
            for (i in 0 until a.length()) a.getJSONObject(i).let {
                posts.add("POST ${clean(Uri.parse("http://$host" + "/" + it.optString("u").trimStart('/')))}\n  başlık: ${it.optJSONArray("h")?.join(", ")?.replace("\"", "")}\n  gövde: ${it.optString("b")}\n  yanıt: ${it.optString("r")}")
            }
            if (a.length() > 0) say("${posts.size} ayar isteği öğrenildi.", lime)
        }
        ui.postDelayed({ watch() }, 1000)
    }

    private val client = object : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String) { if (Uri.parse(url).host == host) view.evaluateJavascript(core, null) }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.host != host

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val u = request.url
            val path = u.path.orEmpty()
            if (u.host == host && !path.contains(Regex("\\.(css|js|png|gif|jpe?g|ico|svg|woff2?|ttf)$")))
                requests.add(request.method + " " + clean(u))
            return null
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) finish("Modem sayfası açılmadı: ${error.description}", false)
        }
    }

    /** Adresten oturum anahtarı gibi değerleri çıkarır. */
    private fun clean(u: Uri): String {
        val q = u.queryParameterNames.filter { it != "_" }.joinToString("&") { k ->
            val v = u.getQueryParameter(k).orEmpty()
            val hide = Regex("token|pass|key|user|sess", RegexOption.IGNORE_CASE).containsMatchIn(k) || Regex("\\d{9,}|[0-9a-fA-F]{16,}").containsMatchIn(v)
            "$k=" + if (hide) "***" else v
        }
        return u.path.orEmpty() + if (q.isEmpty()) "" else "?$q"
    }

    private fun js(code: String, then: (String) -> Unit) =
        web.evaluateJavascript("$core;JSON.stringify($code)") { raw ->
            // evaluateJavascript sonucu JSON metni olarak bir kez daha sarar.
            then(runCatching { JSONArray("[$raw]").optString(0) }.getOrDefault(""))
        }

    private fun tick() {
        ticks++
        js("__md.state()") { raw ->
            val s = runCatching { JSONObject(raw) }.getOrNull()
            if (s != null) read(s)
            if (!go.isEnabled) {
                if (ticks > 40) finish(if (found > 0) "Tamam" else "Giriş yapıldı ama cihaz listesi okunamadı. Raporu bana gönder.", found > 0)
                else ui.postDelayed({ tick() }, 1000)
            }
        }
    }

    private fun read(s: JSONObject) {
        s.optString("fw").takeIf { it.isNotEmpty() }?.let { fw = it }
        val devices = s.getJSONArray("devices")
        if (s.getBoolean("login")) {
            loginText = s.optString("text")
            if (!tried) {
                tried = true
                say("Giriş yapılıyor…")
                js("__md.login(${JSONObject.quote(user.text.toString().trim())},${JSONObject.quote(secret)})") { r ->
                    loginResult = r.trim('"')
                    if (loginResult != "basildi") finish("Giriş kutuları bulunamadı ($loginResult). Raporu bana gönder.", false)
                }
            } else if (++sinceLogin > 10) {
                finish("Modem girişi kabul etmedi. Aşağıdaki modem sayfasında yazan hatanın ekran görüntüsünü al. Üst üste deneme.", false)
            }
            return
        }
        if (devices.length() == 0) {
            if (s.getBoolean("logged")) say("Giriş yapıldı, cihazlar okunuyor…", lime)
            return
        }
        found = devices.length()
        if (!probed) {
            probed = true
            show(devices)
            say("$found cihaz okundu, rapor hazırlanıyor…", lime)
            val urls = dataUrls().take(15)
            js("__md.probe(${JSONArray(urls)})") {
                ui.postDelayed({
                    js("window.__mdProbe") { r ->
                        fields = runCatching { JSONArray(r) }.getOrDefault(JSONArray())
                        finish("Girildi, $found cihaz okundu. Şimdi aşağıdaki sayfada ☰ → İnternet → Ebeveyn Kontrolü'nde kuralı ekle, sonra sil. Bitince raporu kopyala.", true)
                        listOf(address, user, pass, go, list, update).forEach { it.visibility = View.GONE }
                        (topPane.layoutParams as LinearLayout.LayoutParams).weight = 2f
                        (web.layoutParams as LinearLayout.LayoutParams).weight = 5f
                        web.requestLayout()
                        watch()
                    }
                }, 4000)
            }
        }
    }

    private fun show(devices: JSONArray) {
        list.removeAllViews()
        for (i in 0 until devices.length()) {
            val d = devices.getJSONObject(i)
            list.addView(TextView(this).apply {
                text = d.optString("name").ifEmpty { "Adsız cihaz" } + "\n" + d.optString("ip") + "   " + d.optString("mac")
                setTextColor(Color.WHITE); textSize = 15f
                background = box("#14181A", true)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) }
            })
        }
    }

    private fun finish(message: String, ok: Boolean) {
        ui.removeCallbacksAndMessages(null)
        secret = ""
        go.isEnabled = true
        copy.visibility = View.VISIBLE
        say(message, if (ok) lime else Color.parseColor("#FF9D5C"))
    }

    private fun dataUrls() = synchronized(requests) { requests.toList() }
        .filter { it.startsWith("GET ") && "***" !in it && Regex("_lua\\.lua|Data&").containsMatchIn(it) && !Regex("log(in|out)|token", RegexOption.IGNORE_CASE).containsMatchIn(it) }
        .map { it.removePrefix("GET ") }

    private fun copyReport() {
        if (found == 0) return putReport()
        copy.isEnabled = false
        js("__md.probe(${JSONArray(dataUrls().takeLast(25))})") {
            ui.postDelayed({
                js("window.__mdProbe") { r ->
                    runCatching { JSONArray(r) }.onSuccess { fields = it }
                    copy.isEnabled = true
                    putReport()
                }
            }, 3000)
        }
    }

    /** Cihaz adı, MAC, şifre ya da oturum anahtarı içermez. */
    private fun putReport() {
        val r = buildString {
            appendLine("Modem ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}")
            appendLine("Yazılım: $fw")
            appendLine("Sayfasız giriş: $direct")
            appendLine("Sayfadan giriş: $loginResult, cihaz sayısı: $found")
            if (found == 0) appendLine("Durum: ${status.text}\nGiriş sayfası: $loginText")
            appendLine("Ayar istekleri: ${posts.size}")
            posts.forEach { appendLine(it) }
            appendLine("İstekler:")
            synchronized(requests) { requests.toList() }.take(80).forEach { appendLine(it) }
            appendLine("Alanlar:")
            for (i in 0 until fields.length()) fields.getJSONObject(i).let {
                appendLine("${it.optInt("s")} ${it.optString("u")}: ${it.optJSONArray("n")?.join(", ")?.replace("\"", "")}")
            }
        }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Modem raporu", r))
        Toast.makeText(this, "Rapor kopyalandı", Toast.LENGTH_SHORT).show()
    }
}
