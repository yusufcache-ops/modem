package com.lexi.modem

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lexi.modem.update.UpdateState
import com.lexi.modem.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import java.time.LocalTime
import java.time.format.DateTimeFormatter

enum class Screen(val title: String) { PANO("Gösterge panosu"), DEVICES("Cihazlar"), SETTINGS("Ayarlar") }
enum class Tone { OK, WARN, ERROR }

data class Row(val device: Device, val cut: Boolean, val online: Boolean, val own: Boolean)
data class Event(val time: String, val text: String, val tone: Tone)
data class Notice(val title: String, val detail: String, val tone: Tone)

/** Uygulamanın tek durumu. Modem işleri sırayla, arka planda yapılır. Şifre [Vault] içinde şifreli saklanır, çıkışta silinir. */
class AppState(private val ctx: Context?) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val io = Dispatchers.IO.limitedParallelism(1)
    private var client: ModemClient? = null
    private val net = ctx?.getSystemService(ConnectivityManager::class.java)
    @Volatile private var ownIp = ""
    private var user = ""
    private var secret = ""
    private var details = ""

    private val vault = ctx?.let(::Vault)
    var saved: Login? = vault?.load()
        private set
    var host by mutableStateOf(saved?.host ?: "192.168.1.1")
    var loggedIn by mutableStateOf(false)
    var screen by mutableStateOf(Screen.PANO)
    var menuOpen by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var busyMac by mutableStateOf<String?>(null)
    var loginError by mutableStateOf<String?>(null)
    var rows by mutableStateOf(emptyList<Row>())
    var notice by mutableStateOf<Notice?>(null)
    var update by mutableStateOf(Updater.state)
    var report by mutableStateOf("")
    val events = mutableStateListOf<Event>()
    /** Son ölçümler (ms); -1 internete ulaşılamadı demek. */
    val latency = mutableStateListOf<Int>()

    private val onUpdate: (UpdateState) -> Unit = { update = it }

    /**
     * Mobil veri açıkken bile istekler Wi-Fi'den gitsin. Wi-Fi kopup geri gelince Android yeni bir ağ açar ve eskisi ölür;
     * bu yüzden her yeni bağlantıda yeniden bağlanılır.
     */
    private val wifiWatch = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { net?.bindProcessToNetwork(network) }
        override fun onLinkPropertiesChanged(network: Network, link: LinkProperties) { ownIp = ip4(link) }
    }

    init {
        Updater.listeners.add(onUpdate)
        net?.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), wifiWatch)
    }

    fun close() {
        Updater.listeners.remove(onUpdate)
        net?.unregisterNetworkCallback(wifiWatch)
        scope.cancel()
    }

    /** Kayıtlı bilgilerle bir kez dener; modem reddederse kayıt silinir, yinelenmez. */
    fun autoLogin() { saved?.let { login(it.host, it.user, it.password) } }

    fun login(address: String, name: String, password: String) {
        val h = address.trim().removePrefix("http://").trimEnd('/')
        loginError = when {
            !isPrivate(h) -> "Adres 192.168.1.1 gibi bir ev ağı adresi olmalı"
            name.isBlank() || password.isEmpty() -> "Kullanıcı adı ve şifreyi yaz"
            !bindWifi() -> "Wi-Fi bağlı görünmüyor. Ev ağına bağlan."
            else -> null
        }
        if (loginError != null || busy) return
        host = h; user = name.trim(); secret = password
        busy = true
        scope.launch {
            val c = ModemClient("http://$h")
            val r = runCatching { withContext(io) { c.login(user, secret); runCatching { c.clearKicks() }; read(c).also { details = c.details() } } }
            busy = false
            r.onSuccess {
                saved = Login(h, user, secret).also { l -> vault?.save(l) }
                client = c; rows = it; loggedIn = true; screen = Screen.PANO
                log("Modeme bağlanıldı", Tone.OK)
            }.onFailure {
                loginError = text(it)
                if (it is LoginRejected) { forget(); loginError += ". Üst üste deneme, modem kilitlenebilir." }
            }
            keepReport(c, "Giriş", r.exceptionOrNull())
        }
    }

    fun logout() {
        forget()
        client = null; secret = ""; loggedIn = false; menuOpen = false
        rows = emptyList(); events.clear(); latency.clear()
    }

    private fun forget() { saved = null; vault?.clear() }

    fun refresh() = work("Yenileme", null) { }

    fun setInternet(row: Row, on: Boolean) {
        val name = label(row.device)
        work(if (on) "Açma" else "Kesme", row.device.mac, after = if (on) null else ({ dropFromWifi(row.device.mac, name) }), done = {
            val t = if (on) "$name interneti açıldı" else "$name interneti kesildi"
            log(t, if (on) Tone.OK else Tone.WARN)
            notice = Notice(if (on) "İnternet açıldı" else "İnternet kesildi", if (on) name else "$name Wi-Fi'den düşürülüyor, açık olanlar da bitecek", if (on) Tone.OK else Tone.WARN)
        }) { if (on) it.unblock(row.device.mac) else it.block(row.device.mac) }
    }

    /** Kesme zaten yapıldı; bu adım olmazsa yalnızca açık bağlantılar bir süre daha yaşar. */
    private suspend fun dropFromWifi(mac: String, name: String) {
        val r = runCatching { withContext(io) { withSession { it.kick(mac) } } }
        runCatching { withContext(io) { withSession { read(it) } } }.onSuccess { rows = it }
        notice = if (r.getOrNull() == true) Notice("İnternet tamamen kesildi", name, Tone.WARN)
        else Notice("Kesildi, ama açık olanlar sürebilir", "$name Wi-Fi'den düşürülemedi" + (r.exceptionOrNull()?.let { ": " + text(it) } ?: ""), Tone.ERROR)
    }

    private fun work(what: String, mac: String?, done: () -> Unit = {}, after: (suspend () -> Unit)? = null, job: (ModemClient) -> Unit) {
        if (busy || client == null) return
        if (!bindWifi()) { notice = Notice("$what olmadı", "Wi-Fi bağlı görünmüyor", Tone.ERROR); return }
        busy = true; busyMac = mac
        scope.launch {
            val r = runCatching { withContext(io) { withSession(job) } }
            // Liste tazelenemezse yapılan iş başarısız sayılmaz.
            val fresh = runCatching { withContext(io) { withSession { read(it) } } }
            fresh.onSuccess { rows = it }
            val error = r.exceptionOrNull() ?: fresh.exceptionOrNull().takeIf { mac == null }
            if (error == null) done()
            else {
                log("$what olmadı", Tone.ERROR)
                notice = Notice("$what olmadı", text(error), Tone.ERROR)
            }
            if (error == null) after?.invoke()
            busy = false; busyMac = null
            client?.let { keepReport(it, what, error) }
        }
    }

    /** Modem oturumu kapattıysa, daha önce kabul edilmiş şifreyle bir kez yeniden girer. */
    private fun <T> withSession(job: (ModemClient) -> T): T {
        val c = client ?: throw ModemException("oturum yok")
        return try { job(c) } catch (e: ModemException) {
            if (!Regex("oturum|SessionTimeout").containsMatchIn(e.message.orEmpty())) throw e
            val again = ModemClient("http://$host")
            again.login(user, secret)
            client = again
            job(again)
        }
    }

    private fun read(c: ModemClient): List<Row> {
        val rules = c.rules()
        return rowsOf(c.devices(), rules, ownIp)
    }

    private fun keepReport(c: ModemClient, what: String, error: Throwable?) {
        report = "Modem ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}\n$what: ${error?.let(::text) ?: "tamam"}\n" +
            "Cihaz sayısı: ${rows.size}\n${c.log()}$details"
    }

    /** Rapor cihaz adı, MAC, şifre ya da oturum anahtarı içermez. */
    fun copyReport() {
        ctx?.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Modem raporu", report))
        notice = Notice("Rapor kopyalandı", "Sohbete yapıştırabilirsin", Tone.OK)
    }

    fun tapUpdate() {
        if (update !is UpdateState.Available) return Updater.check(force = true)
        val c = ctx ?: return
        if (!c.packageManager.canRequestPackageInstalls()) {
            notice = Notice("Kurulum izni gerekli", "İzni ver, geri dönüp tekrar bas", Tone.WARN)
            c.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else Updater.install(c)
    }

    /** İnternete bir bağlantının kurulma süresini ölçer. */
    suspend fun measure() {
        val ms = withContext(Dispatchers.IO) {
            runCatching {
                Socket().use { s ->
                    val t = System.nanoTime()
                    s.connect(InetSocketAddress("1.1.1.1", 443), 2500)
                    ((System.nanoTime() - t) / 1_000_000).toInt().coerceAtLeast(1)
                }
            }.getOrDefault(-1)
        }
        latency.add(ms)
        while (latency.size > 24) latency.removeAt(0)
    }

    private fun log(text: String, tone: Tone) {
        events.add(0, Event(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")), text, tone))
        while (events.size > 20) events.removeAt(events.lastIndex)
    }

    private fun ip4(link: LinkProperties?) =
        link?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address }?.hostAddress.orEmpty()

    private fun bindWifi(): Boolean {
        val cm = net ?: return false
        @Suppress("DEPRECATION")
        val wifi = cm.allNetworks.firstOrNull {
            cm.getNetworkCapabilities(it)?.let { c ->
                c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            } == true
        } ?: return false
        cm.bindProcessToNetwork(wifi)
        ownIp = ip4(cm.getLinkProperties(wifi))
        return true
    }

    companion object {
        fun label(d: Device) = d.name.ifEmpty { "Adsız cihaz" }

        fun text(e: Throwable): String = when (e) {
            is java.net.SocketTimeoutException, is java.net.SocketException -> "modeme ulaşılamadı"
            else -> e.message ?: e.javaClass.simpleName
        }.replaceFirstChar { it.uppercase() }

        fun isPrivate(h: String): Boolean {
            val p = h.split(".").map { it.toIntOrNull() ?: return false }
            if (p.size != 4 || p.any { it !in 0..255 }) return false
            return p[0] == 10 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] in 16..31)
        }

        /** Kesilen cihaz ağdan düşmüş olsa da listede kalır ki yeniden açılabilsin. */
        fun rowsOf(devices: List<Device>, rules: List<Rule>, ownIp: String): List<Row> {
            val cut = rules.filter { it.enabled && it.name == ModemClient.ruleName(it.mac) }.map { it.mac }.toSet()
            val on = devices.map { Row(it, it.mac in cut, true, ownIp.isNotEmpty() && it.ip == ownIp) }
            val gone = cut.filter { m -> devices.none { it.mac == m } }.map { Row(Device("", it, ""), true, false, false) }
            return (on + gone).sortedByDescending { it.own }
        }
    }
}
