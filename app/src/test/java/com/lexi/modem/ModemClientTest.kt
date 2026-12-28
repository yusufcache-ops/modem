package com.lexi.modem

import com.lexi.modem.update.Updater
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLDecoder
import kotlin.concurrent.thread

class ModemClientTest {
    private var posts = 0
    private var logged = false
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")).also { srv ->
        thread(isDaemon = true) { runCatching { while (true) srv.accept().use { serve(it) } } }
    }

    private fun serve(socket: java.net.Socket) {
        val input = socket.getInputStream().bufferedReader()
        val first = input.readLine() ?: return
        val head = generateSequence { input.readLine().takeIf { it.isNotEmpty() } }.toList()
        val q = first.split(" ")[1]
        val sid = head.any { it.startsWith("Cookie:") && "SID=abc" in it }
        val length = head.firstOrNull { it.startsWith("Content-Length:", true) }?.substringAfter(":")?.trim()?.toInt() ?: 0
        val body = CharArray(length).also { var n = 0; while (n < length) n += input.read(it, n, length - n) }.concatToString()
            val out = when {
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
                "wlan_homepage" in q && logged && sid -> "<r><OBJ_ACCESSDEV_ID><Instance><ParaName>HostName</ParaName><ParaValue>A&amp;B</ParaValue>" +
                    "<ParaName>MACAddress</ParaName><ParaValue>D6:26:00:00:00:01</ParaValue><ParaName>IPAddress</ParaName><ParaValue>192.168.1.6</ParaValue></Instance></OBJ_ACCESSDEV_ID></r>"
                else -> "<html></html>"
            }.toByteArray()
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

    @Test fun yanlisSifreTekDenenir() {
        val e = assertThrows(ModemException::class.java) { client.login("Epuser", "yanlis") }
        assertEquals("Hatalı şifre", e.message)
        assertEquals(1, posts)
        assertThrows(ModemException::class.java) { client.devices() }
    }

    @Test fun guncellemeSurumu() {
        val j = """{"tag_name":"build-5","name":"Modem 0.2.5","assets":[{"name":"modem-5.apk","browser_download_url":"u","size":1}]}"""
        assertEquals("0.2.5", Updater.parseRelease(j, 4)?.name)
        assertNull(Updater.parseRelease(j, 5))
    }
}
