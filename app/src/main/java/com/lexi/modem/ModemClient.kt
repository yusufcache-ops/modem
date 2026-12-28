package com.lexi.modem

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher

data class Device(val name: String, val mac: String, val ip: String)

/** Modemdeki ebeveyn kontrolü kuralı. */
data class Rule(val id: String, val name: String, val mac: String, val enabled: Boolean)

open class ModemException(message: String) : Exception(message)

/** Modem kullanıcı adını ya da şifreyi kabul etmedi. */
class LoginRejected(message: String) : ModemException(message)

/** ZTE F1611A ile web sayfası açmadan konuşur. Ağ işlemi yapar, arayüz iş parçacığından çağrılmaz. */
class ModemClient(private val base: String) {
    private val cookies = LinkedHashMap<String, String>()
    private var publicKey = ""
    private var home = ""
    private val log = StringBuilder()

    /** Gönderilen komutların gizlenmiş kaydı; sorun olursa neyin farklı olduğunu görmek için. */
    fun log(): String = log.toString()

    fun cookieList(): List<String> = cookies.map { "${it.key}=${it.value}" }

    private fun call(path: String, body: String? = null, check: String? = null): String {
        val c = URL(base + path).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 6_000
            c.readTimeout = 10_000
            c.instanceFollowRedirects = false
            c.setRequestProperty("X-Requested-With", "XMLHttpRequest")
            c.setRequestProperty("Referer", "$base/")
            if (cookies.isNotEmpty()) c.setRequestProperty("Cookie", cookieList().joinToString("; "))
            if (check != null) c.setRequestProperty("Check", check)
            if (body != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            c.headerFields.filterKeys { it.equals("Set-Cookie", true) }.values.flatten().forEach {
                val pair = it.substringBefore(';')
                cookies[pair.substringBefore('=').trim()] = pair.substringAfter('=', "").trim()
            }
            if (code !in 200..399) throw ModemException("modem yanıtı $code")
            return c.inputStream?.bufferedReader()?.readText().orEmpty()
        } finally {
            c.disconnect()
        }
    }

    /** Tek deneme yapar; yanlış şifrede yinelemek modemi kilitleyebilir. */
    fun login(user: String, password: String) {
        call("/")
        val entry = json(call("/?_type=loginData&_tag=login_entry"), "login_entry")
        if (entry.optInt("lockingTime") > 0) throw ModemException("modem girişi ${entry.optInt("lockingTime")} sn kilitli")
        val token = Regex(">([^<>\\s]+)<").find(call("/?_type=loginData&_tag=login_token"))?.groupValues?.get(1)
            ?: throw ModemException("login_token okunamadı")
        val form = linkedMapOf(
            "action" to "login",
            "Password" to sha256(password + token),
            "Username" to user,
            "_sessionTOKEN" to entry.optString("sess_token"),
        ).entries.joinToString("&") { it.key + "=" + URLEncoder.encode(it.value, "UTF-8") }
        val r = json(call("/?_type=loginData&_tag=login_entry", form), "giriş yanıtı")
        val error = r.optString("loginErrMsg").ifBlank { r.optString("promptMsg") }
        if (error.isNotBlank()) throw LoginRejected(error)
        home = call("/")
        publicKey = Regex("-----BEGIN PUBLIC KEY-----(.*?)-----END PUBLIC KEY-----", RegexOption.DOT_MATCHES_ALL)
            .find(home)?.groupValues?.get(1)?.replace("\\n", "")?.filterNot { it.isWhitespace() || it == '\\' }.orEmpty()
    }

    fun devices(): List<Device> {
        // Modem bu veriyi yalnızca son açılan sayfa ana sayfaysa verir; kural sayfasından sonra geri dönmek gerekir.
        val data = "/?_type=menuData&_tag=wlan_homepage_lua.lua&InstNum=5"
        call("/")
        var xml = call(data)
        if ("OBJ_ACCESSDEV_ID" !in xml) {
            call("/?_type=menuView&_tag=homePage&Menu3Location=0")
            xml = call(data)
        }
        if ("OBJ_ACCESSDEV_ID" !in xml) throw ModemException("cihaz listesi gelmedi (oturum açılmamış olabilir)")
        return parseDevices(xml)
    }

    /** Cihazın internetini keser. Kural modeme yazıldıktan sonra geri okunur; doğrulanamazsa silinir. */
    fun block(mac: String) {
        val m = mac.lowercase()
        require(MAC.matches(m)) { "geçersiz MAC" }
        rules().firstOrNull { it.mac == m && it.name == ruleName(m) }?.let { old ->
            if (old.enabled) return
            post(linkedMapOf("IF_ACTION" to "Apply", "Enable" to "1", "_InstID" to old.id))
            if (rules().none { it.id == old.id && it.enabled }) throw ModemException("kural açılamadı")
            return
        }
        val before = rules().map { it.id }.toSet()
        val form = formFields(view())
        for (need in listOf("Name", "ChildId", "Week", "Enable")) if (need !in form) throw ModemException("sayfada $need alanı yok")
        val body = linkedMapOf("IF_ACTION" to "Apply")
        body.putAll(form)
        body["Enable"] = "1"
        body["_InstID"] = "-1"
        body["ChildId"] = m
        body["Week"] = "127"
        body["Name"] = ruleName(m)
        if ("FilterMode" in form) body["FilterMode"] = "NotAllowed"
        val error = runCatching { post(body) }.exceptionOrNull()
        val added = rules().filter { it.id !in before }
        if (error == null && added.any { it.mac == m && it.enabled }) return
        // Beklenmeyen bir kural oluştuysa modemde bırakma.
        added.forEach { runCatching { remove(it.id) } }
        throw error ?: ModemException("modem kuralı beklendiği gibi kaydetmedi, geri alındı")
    }

    /** Yalnızca bu uygulamanın koyduğu kuralı kaldırır. */
    fun unblock(mac: String) {
        val m = mac.lowercase()
        val mine = rules().filter { it.mac == m && it.name == ruleName(m) }
        mine.forEach { remove(it.id) }
        if (rules().any { r -> mine.any { it.id == r.id && r.enabled } }) throw ModemException("kural kaldırılamadı")
    }

    fun rules(): List<Rule> {
        view()
        val xml = call(PARENT)
        if ("OBJ_PARENT_CONTROL_ID" !in xml) throw ModemException("kural listesi gelmedi (oturum kapanmış olabilir)")
        log.append("KURALLAR ").append(shape(xml)).append('\n')
        return instances(xml).map { v ->
            Rule(v["_InstID"].orEmpty(), v["Name"].orEmpty(), v["ChildId"].orEmpty().lowercase().replace('-', ':'), v["Enable"] == "1")
        }
    }

    private fun remove(id: String) {
        post(linkedMapOf("IF_ACTION" to "Delete", "_InstID" to id))
        // Silme kabul edilmediyse en azından etkisiz kalsın.
        if (rules().any { it.id == id }) post(linkedMapOf("IF_ACTION" to "Apply", "Enable" to "0", "_InstID" to id))
    }

    /**
     * Açık bağlantılar da bitsin diye cihazı Wi-Fi'den kısa süreliğine düşürür: kara listeye ekler, listeden kaybolunca çıkarır.
     * Kara liste boşken kimseyi engellemez; o yüzden kip açık bırakılır, her seferinde Wi-Fi ayarı değiştirilmez.
     * @return cihazın gerçekten düştüğü görüldüyse true
     */
    fun kick(mac: String, pause: (Long) -> Unit = Thread::sleep): Boolean {
        val m = mac.lowercase()
        require(MAC.matches(m)) { "geçersiz MAC" }
        page("wlanBasic")
        val on = instances(call(data("wlan_wlansssidconf_lua.lua"))).filter { it["Enable"] == "1" }.mapNotNull { it["_InstID"] }
        if (on.isEmpty()) throw ModemException("açık Wi-Fi ağı bulunamadı")
        page("wlanAdvanced")
        val policies = instances(call(data(POLICY)).substringAfter("OBJ_WLANAP_ID")).associate { it["_InstID"].orEmpty() to it["ACLPolicy"].orEmpty() }
        // Beyaz liste kullanılıyorsa ya da kip okunamıyorsa dokunma: yanlış ayar herkesi ağdan atabilir.
        if (on.any { policies[it] != "Disabled" && policies[it] != "Ban" }) throw ModemException("Wi-Fi erişim listesi başka bir kipte")
        try {
            on.forEach { ap ->
                post(linkedMapOf("IF_ACTION" to "Apply", "_InstNum" to "0", "_InstID" to "-1", "MACAddress" to m, "Name" to ruleName(m), "Interface" to ap), "wlanAdvanced", ACL)
            }
            if (on.any { policies[it] == "Disabled" }) {
                val form = linkedMapOf("IF_ACTION" to "Apply", "_InstNum" to policies.size.toString())
                policies.entries.forEachIndexed { i, (id, now) ->
                    form["_InstID_$i"] = id
                    form["ACLPolicy_$i"] = if (id in on) "Ban" else now
                }
                // Kip değişince Wi-Fi yeniden başlayabilir ve yanıt gelmeyebilir; sonuç aşağıda listeden anlaşılır.
                try { post(form, "wlanAdvanced", POLICY) } catch (e: IOException) { log.append("Kip yanıtı gelmedi: ").append(e.message).append('\n') }
            }
            repeat(10) {
                pause(2000)
                if (runCatching { devices().none { it.mac == m } }.getOrDefault(false)) return true
            }
            return false
        } finally {
            // Bu sırada telefonun Wi-Fi'si de kısa süre kopabilir; listeden çıkarmayı birkaç kez dene.
            for (i in 1..10) if (runCatching { clearKicks() }.isSuccess) break else pause(3000)
        }
    }

    /** Yarıda kalmış bir düşürme varsa temizler; yalnızca bu uygulamanın eklediği satırları siler. */
    fun clearKicks() {
        fun mine() = page("wlanAdvanced").let { call(data(ACL)) }.let { xml ->
            if ("OBJ_ACLCFG_ID" !in xml) throw ModemException("erişim listesi okunamadı (oturum kapanmış olabilir)")
            instances(xml).filter { v -> v["Name"] == ruleName(v["MACAddress"].orEmpty().lowercase()) }.mapNotNull { it["_InstID"] }
        }
        // Silince satır numaraları kayabilir; her seferinde yeniden oku.
        repeat(20) {
            val id = mine().firstOrNull() ?: return
            post(linkedMapOf("IF_ACTION" to "Delete", "_InstID" to id), "wlanAdvanced", ACL)
        }
        if (mine().isNotEmpty()) throw ModemException("erişim listesi temizlenemedi")
    }

    private fun page(id: String): String = call("/?_type=menuView&_tag=$id&Menu3Location=0")
    private fun data(tag: String) = "/?_type=menuData&_tag=$tag"

    private fun view(): String = page("parentCtrl")

    private fun post(fields: Map<String, String>, page: String = "parentCtrl", tag: String = "firewall_parentctrl_lua.lua") {
        val token = sessionToken(page(page)).ifEmpty { sessionToken(call("/")) }
        if (token.isEmpty()) throw ModemException("oturum anahtarı bulunamadı")
        val body = (fields + ("_sessionTOKEN" to token)).entries.joinToString("&") {
            it.key + "=" + URLEncoder.encode(it.value, "UTF-8").replace("+", "%20")
        }
        log.append("GÖNDERİLEN ").append(tag).append(' ').append(fields.entries.joinToString("&") { (k, v) -> "$k=" + if (k == "Name" || MAC.containsMatchIn(v)) "***" else v })
            .append(if (publicKey.isEmpty()) " (imzasız)" else " (imzalı)").append('\n')
        val reply = call(data(tag), body, if (publicKey.isEmpty()) null else rsa(sha256(body)))
        val result = Regex("<IF_ERRORSTR>(.*?)</IF_ERRORSTR>").find(reply)?.groupValues?.get(1)?.let(::decode).orEmpty()
        val param = Regex("<IF_ERRORPARAM>(.*?)</IF_ERRORPARAM>").find(reply)?.groupValues?.get(1).orEmpty()
        log.append("YANIT ").append(result).append(' ').append(param).append(" (").append(reply.length).append(")\n")
        if (result != "SUCC") throw ModemException("modem kabul etmedi: ${result.ifEmpty { "boş yanıt" }} $param".trim())
    }

    private fun rsa(text: String): String {
        val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicKey)))
        return Cipher.getInstance("RSA/ECB/PKCS1Padding").run {
            init(Cipher.ENCRYPT_MODE, key)
            Base64.getEncoder().encodeToString(doFinal(text.toByteArray()))
        }
    }

    /** Bir önceki raporda yarım kalan sayfa parçaları. Yalnızca okur. */
    fun details(): String = try {
        val wlan = page("wlanBasic")
        "\n=== WI-FI FORMU\n" + tags(wlan).take(14_000) +
            "\n=== WI-FI KODU\n" + redact(around(wlan, Regex("_PSKCONIG|EncryptionType|hiddenValueChangeByCustom"), 450)).take(20_000) +
            "\n=== ŞİFRELEME KODU\n" + redact(around(home, Regex("needEncode|encodeKey"), 500)).take(6_000)
    } catch (e: IOException) {
        "\nAyrıntı okunamadı: ${e.message}"
    }

    private fun json(text: String, what: String) =
        runCatching { JSONObject(text) }.getOrElse { throw ModemException("$what beklenen biçimde değil") }

    companion object {
        private const val POLICY = "wlan_macfilteraclpolicy_lua.lua"
        private const val ACL = "wlan_macfilterrule_lua.lua"
        private const val PARENT = "/?_type=menuData&_tag=firewall_parentctrl_lua.lua"
        private val MAC = Regex("\\b(?:[0-9a-fA-F]{2}[:-]){5}[0-9a-fA-F]{2}\\b")

        /** Eşleşmelerin çevresindeki kodu alır, üst üste binen parçaları birleştirir. */
        fun around(text: String, what: Regex, span: Int = 350): String {
            val out = StringBuilder()
            var end = 0
            for (m in what.findAll(text)) {
                val from = maxOf(end, m.range.first - span)
                val to = minOf(text.length, m.range.last + span)
                if (to <= from) continue
                if (from > end) out.append("\n…\n")
                out.append(text, from, to)
                end = to
            }
            return out.toString()
        }

        /** Oturum anahtarlarını ve MAC adreslerini gizler. */
        fun redact(text: String): String = text
            .replace(Regex("(?:\\\\x[0-9a-fA-F]{2}){4,}"), "***")
            .replace(Regex("(token\\w*[\"']?\\s*[:=]\\s*[\"'])[^\"'\\s]{4,}", RegexOption.IGNORE_CASE), "$1***")
            .replace(Regex("\\b\\d{12,}\\b"), "***")
            .replace(MAC, "**:**")

        /** Veri yanıtının yapısı: alan adları kalır, yalnızca kısa sayı değerleri gösterilir. */
        fun shape(xml: String): String =
            Regex("<(OBJ_\\w+|Instance)>|<ParaName>(.*?)</ParaName>\\s*(?:<ParaValue>(.*?)</ParaValue>|<ParaValue/>)", RegexOption.DOT_MATCHES_ALL)
                .findAll(xml).joinToString(" ") { m ->
                    val (tag, name, value) = m.destructured
                    when {
                        tag.isNotEmpty() -> "\n[$tag]"
                        value.isEmpty() || Regex("-?\\d{1,5}").matches(value) && !Regex("pass|key|pin|psk", RegexOption.IGNORE_CASE).containsMatchIn(name) -> "$name=$value"
                        name == "_InstID" || Regex("policy|mode|action", RegexOption.IGNORE_CASE).containsMatchIn(name) && Regex("\\w{1,20}").matches(value) -> "$name=$value"
                        else -> "$name=***"
                    }
                }

        fun sha256(s: String): String =
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

        fun ruleName(mac: String) = "Modem-" + mac.filter { it.isLetterOrDigit() }.takeLast(6)

        fun parseDevices(xml: String): List<Device> = instances(xml).mapNotNull { v ->
            val mac = v["MACAddress"].orEmpty()
            if (mac.isBlank()) null else Device(v["HostName"].orEmpty(), mac.lowercase(), v["IPAddress"].orEmpty())
        }.distinctBy { it.mac }

        private fun instances(xml: String): List<Map<String, String>> =
            Regex("<Instance>(.*?)</Instance>", RegexOption.DOT_MATCHES_ALL).findAll(xml).map { i ->
                Regex("<ParaName>(.*?)</ParaName>\\s*<ParaValue>(.*?)</ParaValue>", RegexOption.DOT_MATCHES_ALL)
                    .findAll(i.groupValues[1]).associate { decode(it.groupValues[1]) to decode(it.groupValues[2]) }
            }.toList()

        /** _sessionTmpToken = "\x31\x32…" değerini çözer; sayfada birden çoksa sonuncusu geçerlidir. */
        fun sessionToken(html: String): String =
            Regex("_sessionTmpToken\\s*=\\s*\"([^\"]+)\"").findAll(html).lastOrNull()?.groupValues?.get(1)
                ?.replace(Regex("\\\\x([0-9a-fA-F]{2})")) { it.groupValues[1].toInt(16).toChar().toString() }.orEmpty()

        private val TAG = Regex("<(input|select)\\b([^>]*)>(?:(?<=>)((?:(?!</select>|<input|<select).)*))?", RegexOption.DOT_MATCHES_ALL)
        private fun attrs(s: String) = Regex("([\\w:-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')").findAll(s)
            .associate { it.groupValues[1].lowercase() to it.groupValues[2] + it.groupValues[3] }

        /** Yeni kural formunun modeme gönderilen alanlarını ve boş kuraldaki değerlerini çıkarır. */
        fun formFields(html: String): LinkedHashMap<String, String> {
            val from = html.indexOf("id=\"template_ParentCtrl\"")
            if (from < 0) throw ModemException("kural formu bulunamadı")
            val form = html.substring(from).substringBefore("</form>")
            val out = LinkedHashMap<String, String>()
            for (t in TAG.findAll(form)) {
                val a = attrs(t.groupValues[2])
                val cls = a["class"].orEmpty()
                val name = (a["name"] ?: a["id"]).orEmpty().substringBefore(':')
                val type = a["type"].orEmpty()
                if (name.isEmpty() || "PostIgnore" in cls || type in setOf("button", "submit", "image")) continue
                if (Regex("^(sub_|URL|CatID|APPID|_stop)").containsMatchIn(name)) continue
                val clock = mapOf("group_HourStart" to "0", "group_MinuteStart" to "0", "group_HourEnd" to "23", "group_MinuteEnd" to "59")
                    .entries.firstOrNull { it.key in cls }?.value
                val value = when {
                    clock != null -> clock
                    type == "checkbox" -> if (name == "EveryDay") "1" else "0"
                    type == "radio" -> if (Regex("\\bchecked\\b").containsMatchIn(t.groupValues[2])) a["value"].orEmpty() else out[name] ?: continue
                    t.groupValues[1] == "select" -> {
                        val options = Regex("<option\\b([^>]*)>").findAll(t.groupValues[3]).map { it.groupValues[1] }.toList()
                        attrs(options.firstOrNull { "selected" in it } ?: options.firstOrNull().orEmpty())["value"] ?: "0"
                    }
                    else -> decode(a["value"].orEmpty())
                }
                out[name] = value
            }
            return out
        }

        /** Sayfadaki form alanlarının kısa dökümü. */
        private fun tags(html: String): String = TAG.findAll(html).map { t ->
            val a = attrs(t.groupValues[2])
            val options = Regex("<option\\b([^>]*)>").findAll(t.groupValues[3]).joinToString("|") { attrs(it.groupValues[1])["value"].orEmpty() }
            listOf(t.groupValues[1] + if (a["encode"] == "1") "(şifreli)" else "", a["type"], a["id"], a["name"], a["class"], a["value"], options.take(120)).joinToString(",") { it.orEmpty() }
        }.joinToString("\n")

        private fun decode(s: String) = Regex("&#(\\d+);").replace(s) { it.groupValues[1].toInt().toChar().toString() }
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
    }
}
