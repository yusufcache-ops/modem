package com.lexi.modem

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

data class Device(val name: String, val mac: String, val ip: String)

class ModemException(message: String) : Exception(message)

/** ZTE F1611A ile web sayfası açmadan konuşur. Ağ işlemi yapar, arayüz iş parçacığından çağrılmaz. */
class ModemClient(private val base: String) {
    private val cookies = LinkedHashMap<String, String>()

    fun cookieList(): List<String> = cookies.map { "${it.key}=${it.value}" }

    private fun call(path: String, body: String? = null): String {
        val c = URL(base + path).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 6_000
            c.readTimeout = 10_000
            c.instanceFollowRedirects = false
            c.setRequestProperty("X-Requested-With", "XMLHttpRequest")
            c.setRequestProperty("Referer", "$base/")
            if (cookies.isNotEmpty()) c.setRequestProperty("Cookie", cookieList().joinToString("; "))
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
        if (error.isNotBlank()) throw ModemException(error)
        call("/")
    }

    fun devices(): List<Device> {
        val xml = call("/?_type=menuData&_tag=wlan_homepage_lua.lua&InstNum=5")
        if ("OBJ_ACCESSDEV_ID" !in xml) throw ModemException("cihaz listesi gelmedi (oturum açılmamış olabilir)")
        return parseDevices(xml)
    }

    /**
     * Ayar komutlarının biçimini modemin kendi sayfa dosyalarından okur. Yalnızca GET yapar, hiçbir şey kaydetmez.
     * Yeniden başlatma/sıfırlama için yalnızca sayfa metni okunur, veri adresine dokunulmaz.
     */
    fun explore(progress: (String) -> Unit): String {
        val out = StringBuilder()
        fun part(title: String, text: String, limit: Int) =
            out.append("\n=== ").append(title).append(" (").append(text.length).append(")\n").append(redact(text).take(limit)).append('\n')
        fun get(path: String) = try { call(path) } catch (e: Exception) { "HATA ${e.message}" }

        progress("Menü okunuyor…")
        val home = get("/")
        val menu = home.lines().filter { Regex("menu\\w*(tree|json|item)|Menu3Location", RegexOption.IGNORE_CASE).containsMatchIn(it) }.joinToString("\n")
        part("MENÜ", menu, 9_000)
        part("ANA SAYFA İSTEK KODU", around(home, REQUEST_CODE), 9_000)

        val ids = Regex("[\"']?id[\"']?\\s*[:=]\\s*[\"'](\\w{3,40})[\"']").findAll(home).map { it.groupValues[1] }.distinct()
            .filter { WANTED.containsMatchIn(it) }.toList()
        for (id in (KNOWN + ids).distinct().take(14)) {
            progress("Sayfa okunuyor: $id")
            val view = get("/?_type=menuView&_tag=$id&Menu3Location=0")
            if (view.length < 200) { part("SAYFA $id", view, 200); continue }
            val code = Regex("(?s)<!--.*?-->|<style.*?</style>").replace(view, "").lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
            part("SAYFA $id", code, if (id.contains("parent", true)) 32_000 else 11_000)
            if (Regex("reboot|reset|restore|manag|mgr", RegexOption.IGNORE_CASE).containsMatchIn(id)) continue
            Regex("_type=menuData&(?:amp;)?_tag=(\\w+\\.lua)").findAll(view).map { it.groupValues[1] }.distinct().take(4).forEach { tag ->
                part("VERİ $tag", shape(get("/?_type=menuData&_tag=$tag")), 3_000)
            }
        }
        Regex("<script[^>]+src=[\"']([^\"']+\\.js[^\"']*)[\"']").findAll(home).map { it.groupValues[1] }.distinct()
            .filter { !it.contains("://") && !it.startsWith("//") }.take(15).forEach { src ->
                progress("Kod okunuyor…")
                val hit = around(get("/" + src.trimStart('/', '.')), REQUEST_CODE)
                if (hit.isNotEmpty()) part("KOD $src", hit, 7_000)
            }
        return out.toString()
    }

    private fun json(text: String, what: String) =
        runCatching { JSONObject(text) }.getOrElse { throw ModemException("$what beklenen biçimde değil") }

    companion object {
        private val KNOWN = listOf("parentCtrl", "wlanBasic", "rebootAndReset")
        private val WANTED = Regex("parent|wlanbasic|wlan_?conf|reboot|devmgr|devmanag|sysmanag|sysmgr", RegexOption.IGNORE_CASE)
        private val REQUEST_CODE = Regex("setRequestHeader|_sessionTOKEN|_sessionTmpToken|encrypt|sha256|RSA", RegexOption.IGNORE_CASE)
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
                        name == "_InstID" -> "$name=$value"
                        else -> "$name=***"
                    }
                }

        fun sha256(s: String): String =
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

        fun parseDevices(xml: String): List<Device> =
            Regex("<Instance>(.*?)</Instance>", RegexOption.DOT_MATCHES_ALL).findAll(xml).mapNotNull { i ->
                val v = Regex("<ParaName>(.*?)</ParaName>\\s*<ParaValue>(.*?)</ParaValue>", RegexOption.DOT_MATCHES_ALL)
                    .findAll(i.groupValues[1]).associate { it.groupValues[1] to decode(it.groupValues[2]) }
                val mac = v["MACAddress"].orEmpty()
                if (mac.isBlank()) null else Device(v["HostName"].orEmpty(), mac.lowercase(), v["IPAddress"].orEmpty())
            }.distinctBy { it.mac }.toList()

        private fun decode(s: String) = Regex("&#(\\d+);").replace(s) { it.groupValues[1].toInt().toChar().toString() }
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
    }
}
