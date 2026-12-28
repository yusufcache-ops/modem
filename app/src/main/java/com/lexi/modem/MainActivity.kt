package com.lexi.modem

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
import android.view.View
import android.provider.Settings
import android.text.InputType
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.lexi.modem.update.UpdateState
import com.lexi.modem.update.Updater

/** Modeme sayfa açmadan girer, cihazları listeler, ayar komutlarının biçimini okur. Ayar değiştirmez, şifreyi saklamaz. */
class MainActivity : Activity() {
    private val lime = Color.parseColor("#C6F24E")
    private val soft = Color.parseColor("#9AA3A7")
    private lateinit var address: EditText
    private lateinit var user: EditText
    private lateinit var pass: EditText
    private lateinit var go: Button
    private lateinit var status: TextView
    private lateinit var list: LinearLayout
    private lateinit var copy: Button
    private lateinit var update: Button
    private var report = ""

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val noSuggest = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        address = input("Modem adresi", "192.168.1.1", noSuggest)
        user = input("Kullanıcı adı", "", noSuggest)
        pass = input("Modem şifresi", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        go = button("Bağlan", true) { start() }
        update = button("Güncellemeleri denetle", false) { onUpdate() }
        status = TextView(this).apply {
            text = "Evdeki Wi-Fi'ye bağlıyken dene. Şifre kaydedilmez."
            setTextColor(soft); textSize = 14f; setPadding(0, dp(14), 0, 0); setTextIsSelectable(true)
        }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        copy = button("Raporu kopyala", false) { copyReport() }.apply { visibility = View.GONE }

        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(20))
            addView(TextView(context).apply {
                text = "Modem ${BuildConfig.VERSION_NAME}"; textSize = 24f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            })
            listOf(address, user, pass, go, status, list, copy, update).forEach { addView(it) }
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            addView(ScrollView(context).apply { addView(form) }, LinearLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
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

    private fun start() {
        val warn = Color.parseColor("#FF9D5C")
        val host = address.text.toString().trim().removePrefix("http://").trimEnd('/')
        val name = user.text.toString().trim()
        val secret = pass.text.toString()
        if (!isPrivate(host)) return say("Adres 192.168.1.1 gibi bir ev ağı adresi olmalı.", warn)
        if (name.isEmpty() || secret.isEmpty()) return say("Kullanıcı adı ve şifreyi yaz.", warn)

        // Mobil veri ya da başka ağ açıkken bile isteklerin Wi-Fi'den gitmesi için.
        val cm = getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        val wifi = cm.allNetworks.firstOrNull {
            cm.getNetworkCapabilities(it)?.let { c ->
                c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            } == true
        } ?: return say("Wi-Fi bağlı görünmüyor. Ev ağına bağlanıp tekrar dene.", warn)
        cm.bindProcessToNetwork(wifi)
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(pass.windowToken, 0)

        go.isEnabled = false
        copy.visibility = View.GONE
        list.removeAllViews()
        say("Modeme giriliyor…")
        val head = "Modem ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}\n"
        Thread {
            var step = "giriş"
            var devices = emptyList<Device>()
            val result = runCatching {
                val c = ModemClient("http://$host")
                c.login(name, secret)
                step = "cihaz listesi"
                devices = c.devices()
                runOnUiThread { show(devices) }
                step = "komut okuma"
                c.explore { p -> runOnUiThread { say("${devices.size} cihaz bulundu. $p", lime) } }
            }
            val error = result.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }
            report = head + (if (error == null) "Durum: tamam" else "Durum: $step olmadı: $error") +
                "\nCihaz sayısı: ${devices.size}\n" + result.getOrDefault("")
            runOnUiThread {
                go.isEnabled = true
                copy.visibility = View.VISIBLE
                if (error == null) say("${devices.size} cihaz bulundu, rapor hazır. Raporu kopyala'ya bas.", lime)
                else say("${step.replaceFirstChar { it.uppercase() }} olmadı: $error. Üst üste deneme, raporu gönder.", warn)
            }
        }.start()
    }

    private fun show(devices: List<Device>) {
        list.removeAllViews()
        devices.forEach { d ->
            list.addView(TextView(this).apply {
                text = d.name.ifEmpty { "Adsız cihaz" } + "\n" + d.ip
                setTextColor(Color.WHITE); textSize = 15f
                background = box("#14181A", true)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) }
            })
        }
    }

    /** Rapor cihaz adı, MAC, şifre ya da oturum anahtarı içermez. */
    private fun copyReport() {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Modem raporu", report))
        Toast.makeText(this, "Rapor kopyalandı", Toast.LENGTH_SHORT).show()
    }
}
