package com.lexi.modem

import com.lexi.modem.update.Updater
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLDecoder
import java.security.KeyPairGenerator
import java.util.Base64
import javax.crypto.Cipher
import kotlin.concurrent.thread

class ModemClientTest {
    private val saved = mutableListOf<LinkedHashMap<String, String>>()
    private val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private var token = "555001"
    private var corrupt = false
    @Volatile private var bounce = false
    @Volatile private var down = 0
    private var page = ""

    private val policy = linkedMapOf("AP1" to "Disabled", "AP2" to "Disabled", "AP5" to "Disabled")
    private val acl = mutableListOf<LinkedHashMap<String, String>>()
    private var kicks = 0
    private fun kicked() = acl.any { it["MACAddress"] == mac && policy[it["Interface"]] == "Ban" }.also { if (it) kicks++ }
    private fun tokenScript() = "<script>_sessionTmpToken = \"" + token.map { "\\x%02x".format(it.code) }.joinToString("") + "\";</script>"
    private fun list(obj: String, rows: List<Map<String, String>>) = "<$obj>" + rows.joinToString("") { m ->
        "<Instance>" + m.entries.joinToString("") { "<ParaName>${it.key}</ParaName><ParaValue>${it.value}</ParaValue>" } + "</Instance>" } + "</$obj>"

    private fun aclPost(q: String, body: String, head: List<String>): String {
        val f = LinkedHashMap<String, String>()
        body.split("&").forEach { f[it.substringBefore("=")] = URLDecoder.decode(it.substringAfter("="), "UTF-8") }
        assertEquals(token, f["_sessionTOKEN"]); assertTrue(head.any { it.startsWith("Check:") })
        if ("policy" in q) down = if (bounce) 3 else 0
        if ("policy" in q) repeat(f["_InstNum"]!!.toInt()) { policy[f["_InstID_$it"]!!] = f["ACLPolicy_$it"]!! }
        else if (f["IF_ACTION"] == "Delete") acl.removeAll { it["_InstID"] == f["_InstID"] }
        else acl += LinkedHashMap(f).apply { put("_InstID", "ACL${acl.size + 1}"); remove("_sessionTOKEN"); remove("IF_ACTION") }
        // Gerçek modemdeki gibi satırlar silince yeniden numaralanır.
        acl.forEachIndexed { i, m -> m["_InstID"] = "ACL${i + 1}" }
        return "<r><IF_ERRORSTR>SUCC</IF_ERRORSTR><IF_ERRORPARAM>SUCC</IF_ERRORPARAM></r>"
    }

    @Test fun dusurVeTemizle() {
        acl += linkedMapOf("_InstID" to "ACL1", "Name" to "Elle", "MACAddress" to "cc:cc:cc:cc:cc:cc", "Interface" to "AP1")
        client.login("Epuser", "p&ş+")
        assertTrue(client.kick(mac) { })
        assertTrue(kicks > 0)
        assertEquals("elle eklenen satır kalır, bizimki gider", listOf("Elle"), acl.map { it["Name"] })
        assertEquals(mapOf("AP1" to "Ban", "AP2" to "Disabled", "AP5" to "Ban"), policy)
    }

    @Test fun kipDegisirkenWifiKopsaDaTemizlenir() {
        client.login("Epuser", "p&ş+")
        bounce = true
        assertTrue(client.kick(mac) { })
        assertTrue(acl.isEmpty())
        assertEquals("Ban", policy["AP1"])
    }

    @Test fun beyazListeyeDokunulmaz() {
        policy["AP5"] = "Allow"
        client.login("Epuser", "p&ş+")
        assertThrows(ModemException::class.java) { client.kick(mac) { } }
        assertTrue(acl.isEmpty()); assertEquals("Disabled", policy["AP1"])
    }

    private fun rulePost(body: String, head: List<String>): String {
        val check = head.first { it.startsWith("Check:") }.substringAfter(":").trim()
        val plain = Cipher.getInstance("RSA/ECB/PKCS1Padding").run { init(Cipher.DECRYPT_MODE, keys.private); String(doFinal(Base64.getDecoder().decode(check))) }
        val f = LinkedHashMap<String, String>()
        body.split("&").forEach { f[it.substringBefore("=")] = URLDecoder.decode(it.substringAfter("="), "UTF-8") }
        if (plain != ModemClient.sha256(body) || f.remove("_sessionTOKEN") != token) return "<r><IF_ERRORSTR>SessionTimeout</IF_ERRORSTR></r>"
        token = "555" + (100..999).random()
        val id = f["_InstID"]
        when (f.remove("IF_ACTION")) {
            "Delete" -> saved.removeAll { it["_InstID"] == id }
            else -> if (id == "-1") { f["_InstID"] = "DEV.N${saved.size}"; if (corrupt) f["ChildId"] = ""; saved += f }
                else saved.first { it["_InstID"] == id }.putAll(f)
        }
        return "<r><IF_ERRORSTR>SUCC</IF_ERRORSTR><IF_ERRORPARAM>SUCC</IF_ERRORPARAM></r>"
    }

    private var posts = 0
    private var logged = false
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")).also { srv ->
        thread(isDaemon = true) { runCatching { while (true) srv.accept().use { serve(it) } } }
    }

    private fun serve(socket: java.net.Socket) {
        // Wi-Fi koptuğunda modem yanıt vermez.
        if (down > 0) { down--; return }
        val input = socket.getInputStream().bufferedReader()
        val first = input.readLine() ?: return
        val head = generateSequence { input.readLine().takeIf { it.isNotEmpty() } }.toList()
        val q = first.split(" ")[1]
        val sid = head.any { it.startsWith("Cookie:") && "SID=abc" in it }
        val length = head.firstOrNull { it.startsWith("Content-Length:", true) }?.substringAfter(":")?.trim()?.toInt() ?: 0
        val body = CharArray(length).also { var n = 0; while (n < length) n += input.read(it, n, length - n) }.concatToString()
            if ("menuView" in q) page = q.substringAfter("_tag=").substringBefore("&").let { if (it == "homePage") "home" else it } else if (q == "/") page = "home"
            val dropReply = { bounce && down == 3 }
            val out = when {
                first.startsWith("POST") && "parentctrl" in q -> rulePost(body, head)
                first.startsWith("POST") && "macfilter" in q -> aclPost(q, body, head)
                "menuView" in q && "wlan" in q -> tokenScript()
                "wlansssidconf" in q -> if (page == "wlanBasic") list("OBJ_WLANAP_ID", policy.keys.map { mapOf("_InstID" to it, "Enable" to if (it in listOf("AP1", "AP5")) "1" else "0") }) else ""
                "aclpolicy" in q -> list("OBJ_WLANSETTING_ID", listOf(mapOf("_InstID" to "RD1", "RadioStatus" to "1"))) + list("OBJ_WLANAP_ID", policy.map { mapOf("_InstID" to it.key, "ACLPolicy" to it.value) })
                "macfilterrule" in q -> list("OBJ_ACLCFG_ID", acl)
                "menuView" in q && "parentCtrl" in q -> FORM + "<script>_sessionTmpToken = \"" + token.map { "\\x%02x".format(it.code) }.joinToString("") + "\";</script>"
                "parentctrl" in q -> "<r><OBJ_PARENT_CONTROL_ID>" + saved.joinToString("") { m ->
                    "<Instance>" + m.entries.joinToString("") { "<ParaName>${it.key}</ParaName><ParaValue>${it.value}</ParaValue>" } + "</Instance>" } + "</OBJ_PARENT_CONTROL_ID></r>"
                first.startsWith("POST") -> {
                    posts++
                    val f = body.split("&").associate {
                        it.substringBefore("=") to URLDecoder.decode(it.substringAfter("="), "UTF-8")
                    }
                    logged = sid && f["_sessionTOKEN"] == "99" && f["Password"] == ModemClient.sha256("p&ş+7391") && f["Username"] == "Epuser"
                    if (logged) """{"sess_token":"1","loginErrMsg":""}""" else """{"loginErrMsg":"Hatalı şifre"}"""
                }
                "login_entry" in q -> """{"lockingTime":0,"sess_token":"99"}"""
                "login_token" in q -> "<ajax_response_xml_root>7391</ajax_response_xml_root>"
                "wlan_homepage" in q && page == "home" && kicked() -> "<OBJ_ACCESSDEV_ID></OBJ_ACCESSDEV_ID>"
                "wlan_homepage" in q && logged && sid && page == "home" -> "<r><OBJ_ACCESSDEV_ID><Instance><ParaName>HostName</ParaName><ParaValue>A&amp;B</ParaValue>" +
                    "<ParaName>MACAddress</ParaName><ParaValue>D6:26:00:00:00:01</ParaValue><ParaName>IPAddress</ParaName><ParaValue>192.168.1.6</ParaValue></Instance></OBJ_ACCESSDEV_ID></r>"
                else -> "<html><script>var pubKey = \"-----BEGIN PUBLIC KEY-----\\n" +
                    Base64.getEncoder().encodeToString(keys.public.encoded).chunked(64).joinToString("\\n") + "\\n-----END PUBLIC KEY-----\";</script></html>"
            }.toByteArray()
        if (dropReply()) return
        val cookie = if (sid) "" else "Set-Cookie: SID=abc; path=/; HttpOnly\r\n"
        socket.getOutputStream().run {
            write("HTTP/1.1 200 OK\r\n${cookie}Content-Length: ${out.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(out); flush()
        }
    }

    private val client = ModemClient("http://127.0.0.1:${server.localPort}")

    @After fun stop() = server.close()

    @Test fun girisVeListe() {
        client.login("Epuser", "p&ş+")
        assertEquals(listOf(Device("A&B", "d6:26:00:00:00:01", "192.168.1.6")), client.devices())
    }

    private val mac = "d6:26:00:00:00:01"

    @Test fun kesVeAc() {
        saved += linkedMapOf("_InstID" to "DEV.X", "Name" to "Baskasi", "ChildId" to mac, "Enable" to "1")
        client.login("Epuser", "p&ş+")
        client.block(mac)
        assertEquals("kesmeden sonra liste okunabilir", 1, client.devices().size)
        val rule = saved.single { it["_InstID"] != "DEV.X" }
        assertEquals(listOf(mac, "127", "1", "NotAllowed", "0", "59"), listOf("ChildId", "Week", "Enable", "FilterMode", "StartHour", "EndMin").map { rule[it] })
        assertFalse("gönderilmemesi gerekenler", rule.keys.any { it.startsWith("sub_") || it.startsWith("URL") || it == "IPAddress" })
        client.block(mac)
        assertEquals("aynı kural iki kez eklenmez", 2, saved.size)
        client.unblock(mac)
        assertEquals("başkasının kuralına dokunulmaz", listOf("DEV.X"), saved.map { it["_InstID"] })
        assertFalse(mac in client.log())
    }

    @Test fun yanlisKaydedilenKuralGeriAlinir() {
        client.login("Epuser", "p&ş+")
        corrupt = true
        val e = assertThrows(ModemException::class.java) { client.block(mac) }
        assertTrue(e.message, "geri alındı" in e.message!!)
        assertTrue(saved.isEmpty())
    }

    @Test fun yanlisSifreTekDenenir() {
        val e = assertThrows(LoginRejected::class.java) { client.login("Epuser", "yanlis") }
        assertEquals("Hatalı şifre", e.message)
        assertEquals(1, posts)
        assertThrows(ModemException::class.java) { client.devices() }
    }

    @Test fun satirlar() {
        val d = listOf(Device("A", mac, "192.168.1.5"), Device("Ben", "aa:aa:aa:aa:aa:aa", "192.168.1.9"))
        val other = "bb:bb:bb:bb:bb:bb"
        val r = AppState.rowsOf(d, listOf(Rule("1", ModemClient.ruleName(mac), mac, true), Rule("2", ModemClient.ruleName(other), other, true), Rule("3", "Elle", "aa:aa:aa:aa:aa:aa", true)), "192.168.1.9")
        assertEquals(listOf("Ben" to false, "A" to true, "" to true), r.map { it.device.name to it.cut })
        assertEquals(listOf(true, false, false), r.map { it.own })
        assertFalse(r.last().online)
    }

    @Test fun guncellemeSurumu() {
        val j = """{"tag_name":"build-5","name":"Modem 0.2.5","assets":[{"name":"modem-5.apk","browser_download_url":"u","size":1}]}"""
        assertEquals("0.2.5", Updater.parseRelease(j, 4)?.name)
        assertNull(Updater.parseRelease(j, 5))
    }
}

private const val FORM = """<div id="template_ParentCtrl" style="display:none;"><form class="form_content">
<input type="radio" id="Enable1:ParentCtrl" name="Enable:ParentCtrl" value="1"/><input type="radio" id="Enable0:ParentCtrl" name="Enable:ParentCtrl" value="0" checked="checked"/>
<input type="hidden" id="_InstID" value="-1"><input type="hidden" id="ChildId" _LuQUID_splitMACID="sub_ChildId" value="">
<input type="hidden" class="PostIgnore" id="IPAddress" value=""><input type="hidden" id="Week" value="">
<input type="text" class="inputNorm" id="Name:ParentCtrl" name="Name:ParentCtrl" value=""/><input class="mac" name="sub_ChildId0" type="text">
<select id="StartHour" class="group_HourStart"></select><select id="EndMin" class="group_MinuteEnd"></select>
<select id="FilterMode" name="FilterMode"><option value="Allowed">a</option><option value="NotAllowed" selected>b</option></select>
<input type="hidden" id="URLCnt" value="0"><input type="button" id="Btn_apply" value="Apply"></form></div><input id="disarida" value="1">"""
