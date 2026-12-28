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

    private fun json(text: String, what: String) =
        runCatching { JSONObject(text) }.getOrElse { throw ModemException("$what beklenen biçimde değil") }

    companion object {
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
