package com.lexi.modem.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lexi.modem.AppState
import com.lexi.modem.BuildConfig
import com.lexi.modem.Notice
import com.lexi.modem.Row as DeviceRow
import com.lexi.modem.Screen
import com.lexi.modem.Tone
import com.lexi.modem.update.UpdateState
import com.lexi.modem.update.Updater
import kotlinx.coroutines.delay

private fun tone(t: Tone) = when (t) { Tone.OK -> Mint; Tone.WARN -> Amber; Tone.ERROR -> Coral }

@Composable
fun App(s: AppState) {
    val layer = rememberGraphicsLayer()
    BackHandler(s.menuOpen || (s.loggedIn && s.screen != Screen.PANO)) {
        if (s.menuOpen) s.menuOpen = false else s.screen = Screen.PANO
    }
    Box(Modifier.fillMaxSize()) {
        GlassSource(layer) {
            Backdrop()
            AnimatedContent(if (s.loggedIn) s.screen else null, transitionSpec = {
                fadeIn(tween(320, 60, Smooth)) togetherWith fadeOut(tween(180))
            }, label = "ekran") { screen ->
                when (screen) {
                    null -> Login(s)
                    Screen.PANO -> Pano(s)
                    Screen.DEVICES -> Devices(s)
                    Screen.SETTINGS -> SettingsScreen(s)
                }
            }
        }
        SideMenu(s, layer)
        NoticeBar(s, layer)
    }
}

@Composable
private fun Page(s: AppState, screen: Screen, action: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.padding(vertical = 16.dp).height(48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            RoundButton(Icons.MENU, "Menüyü aç") { s.menuOpen = true }
            Label(screen.title, 20.sp, Modifier.weight(1f), weight = 600)
            action?.invoke()
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp), Arrangement.spacedBy(14.dp), content = content)
    }

/* ---------- Giriş ---------- */

@Composable
private fun Login(s: AppState) {
    var host by remember { mutableStateOf(s.host) }
    var user by remember { mutableStateOf(s.saved?.user.orEmpty()) }
    var pass by remember { mutableStateOf(s.saved?.password.orEmpty()) }
    val focus = LocalFocusManager.current
    val go = { focus.clearFocus(); s.login(host, user, pass) }
    Column(
        Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 32.dp),
        Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        Box(Modifier.enter(0).size(72.dp).clip(RoundedCornerShape(24.dp)).background(Mint), Alignment.Center) { Icon(Icons.NET, 36.dp, OnMint, 2f) }
        Label("Ev ağına bağlan", 24.sp, Modifier.enter(1).padding(top = 10.dp), weight = 600)
        Label("Wi-Fi'deyken modem bilgilerini gir", 14.sp, Modifier.enter(1).padding(bottom = 10.dp), ink(.72f))
        Column(Modifier.enter(2).fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            Field("Modem adresi", host, { host = it }, mono = true, type = KeyboardType.Uri)
            Field("Kullanıcı adı", user, { user = it }, type = KeyboardType.Password)
            Field("Modem şifresi", pass, { pass = it }, type = KeyboardType.Password, hidden = true, error = s.loginError, last = go)
        }
        Box(
            Modifier.enter(3).padding(top = 6.dp).fillMaxWidth().height(52.dp).graphicsLayer { alpha = if (s.busy) .6f else 1f }
                .press(!s.busy, onClick = go).clip(CircleShape).background(Mint), Alignment.Center,
        ) { Label(if (s.busy) "Bağlanıyor…" else "Bağlan", 15.sp, color = OnMint, weight = 600) }
        Label("Şifre bu telefonda şifreli saklanır, çıkışta silinir", 12.5.sp, Modifier.enter(4), ink(.62f))
        if (s.update is UpdateState.Available || s.update is UpdateState.Downloading || s.update is UpdateState.Installing)
            Label(updateText(s.update), 14.sp, Modifier.press { s.tapUpdate() }.padding(12.dp), Mint, 600)
        else if (s.report.isNotEmpty() && s.loginError != null)
            Label("Raporu kopyala", 14.sp, Modifier.press { s.copyReport() }.padding(12.dp), Mint, 600)
    }
}

@Composable
private fun Field(
    label: String, value: String, change: (String) -> Unit, mono: Boolean = false, type: KeyboardType = KeyboardType.Text,
    hidden: Boolean = false, error: String? = null, last: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val edge by animateColorAsState(if (error != null) Coral else if (focused) Mint else white(.14f), tween(200), label = "kenar")
    val halo by animateColorAsState(if (focused && error == null) Mint.copy(alpha = .16f) else Color.Transparent, tween(200), label = "hale")
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Label(label, 12.5.sp, Modifier.padding(start = 4.dp), ink(.72f))
        BasicTextField(
            value, change, Modifier.fillMaxWidth().semantics { contentDescription = label }.onFocusChanged { focused = it.isFocused },
            singleLine = true, textStyle = fieldStyle(mono), cursorBrush = cursor,
            visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = type, imeAction = if (last != null) ImeAction.Done else ImeAction.Next),
            keyboardActions = KeyboardActions(onDone = { last?.invoke() }),
        ) { inner ->
            Box(
                Modifier.fillMaxWidth().height(48.dp).border(4.dp, halo, CircleShape).clip(CircleShape).background(Color.Black.copy(alpha = .22f))
                    .border(1.dp, edge, CircleShape).padding(horizontal = 18.dp), Alignment.CenterStart,
            ) { inner() }
        }
        if (error != null) Label(error, 12.5.sp, Modifier.padding(start = 4.dp), Coral, lines = 3, line = 18.sp)
    }
}

/* ---------- Gösterge panosu ---------- */

@Composable
private fun Pano(s: AppState) {
    LaunchedEffect(Unit) { while (true) { s.measure(); delay(3000) } }
    val last = s.latency.lastOrNull()
    val good = s.latency.filter { it > 0 }
    Page(s, Screen.PANO) {
        Column(Modifier.enter(0).fillMaxWidth().card(24.dp).padding(18.dp), Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Label("İNTERNET", 11.sp, color = ink(.62f), weight = 600, spacing = 1.54.sp)
                val c = when { last == null -> ink(.72f); last < 0 -> Coral; else -> Mint }
                Row(Modifier.height(26.dp).clip(CircleShape).background(c.copy(alpha = .14f)).padding(horizontal = 10.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                    Dot(c); Label(when { last == null -> "Ölçülüyor"; last < 0 -> "Bağlantı yok"; else -> "Bağlı" }, 12.5.sp, color = c, weight = 500)
                }
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Label(if (good.isEmpty()) "–" else good.average().toInt().toString(), 44.sp, Modifier.alignByBaseline(), weight = 600)
                Label("ms", 16.sp, Modifier.alignByBaseline().padding(start = 6.dp), ink(.72f))
                Spacer(Modifier.weight(1f))
                Label("ortalama gecikme", 13.sp, Modifier.alignByBaseline(), ink(.72f))
            }
            Chart(s.latency)
        }
        Row(Modifier.enter(1), Arrangement.spacedBy(12.dp)) {
            Stat("Cihazlar", s.rows.count { it.online }, Icons.PHONE, Ink, Modifier.weight(1f)) { s.screen = Screen.DEVICES }
            val cut = s.rows.count { it.cut }
            Stat("İnterneti kesik", cut, Icons.CUT, if (cut > 0) Amber else Ink, Modifier.weight(1f)) { s.screen = Screen.DEVICES }
        }
        Section("SON OLAYLAR", Modifier.enter(2))
        Column(Modifier.enter(3).fillMaxWidth().card(22.dp).padding(horizontal = 16.dp, vertical = 4.dp)) {
            val shown = s.events.take(6)
            if (shown.isEmpty()) Box(Modifier.height(52.dp), Alignment.CenterStart) { Label("Henüz olay yok", 14.5.sp, color = ink(.68f)) }
            shown.forEachIndexed { i, e ->
                Row(Modifier.fillMaxWidth().height(52.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    Label(e.time, 12.5.sp, color = ink(.68f), mono = true)
                    Label(e.text, 14.5.sp, Modifier.weight(1f))
                    Dot(tone(e.tone), square = e.tone != Tone.OK)
                }
                if (i < shown.lastIndex) Line()
            }
        }
    }
}

@Composable private fun Line() = Box(Modifier.fillMaxWidth().height(1.dp).background(white(.1f)))

@Composable
private fun Stat(title: String, value: Int, icon: String, color: Color, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.height(92.dp).press(label = "$title: $value", onClick = onClick).card(20.dp).padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.SpaceBetween,
) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Label(title, 13.sp, color = ink(.72f)); Icon(icon, 18.dp, ink(.72f)) }
    Label("$value", 26.sp, color = color, weight = 600)
}

@Composable
private fun Chart(values: List<Int>) = Canvas(Modifier.fillMaxWidth().height(64.dp)) {
    drawLine(white(.14f), Offset(0f, size.height - 1), Offset(size.width, size.height - 1), 1.dp.toPx())
    val v = values.filter { it > 0 }
    if (v.size < 2) return@Canvas
    val top = (v.max() * 1.25f).coerceAtLeast(40f)
    val step = size.width / (v.size - 1)
    fun y(i: Int) = size.height * (1 - v[i] / top)
    val p = Path().apply {
        moveTo(0f, y(0))
        for (i in 1 until v.size) { val m = (i - .5f) * step; cubicTo(m, y(i - 1), m, y(i), i * step, y(i)) }
    }
    drawPath(p, Mint, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/* ---------- Cihazlar ---------- */

@Composable
private fun Devices(s: AppState) = Page(s, Screen.DEVICES, { RoundButton(Icons.REFRESH, "Yenile") { s.refresh() } }) {
    Section((if (s.busy) "MODEMLE KONUŞULUYOR" else "CİHAZLAR · ${s.rows.size}"), Modifier.enter(0))
    Column(Modifier.enter(1).fillMaxWidth().card(22.dp).padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)) {
        if (s.rows.isEmpty()) Box(Modifier.height(60.dp), Alignment.CenterStart) { Label("Bağlı cihaz yok", 15.sp, color = ink(.68f)) }
        s.rows.forEachIndexed { i, r ->
            DeviceLine(s, r)
            if (i < s.rows.lastIndex) Box(Modifier.padding(end = 8.dp)) { Line() }
        }
    }
    Label("Anahtarı kapatınca yeni bağlantılar hemen kesilir. Açık video ya da uygulama, cihaz Wi-Fi'yi yenileyene kadar sürebilir.", 12.5.sp, Modifier.enter(2).padding(horizontal = 4.dp), ink(.62f), lines = 3, line = 18.sp)
}

@Composable
private fun DeviceLine(s: AppState, r: DeviceRow) = Row(Modifier.fillMaxWidth().height(64.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    val name = if (r.online) AppState.label(r.device) else "Bağlı değil"
    Icon(if (r.cut) Icons.CUT else Icons.PHONE, 22.dp, if (r.cut) Amber else ink(.8f))
    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
        Label(name, 15.sp, weight = 500)
        Label(if (r.online) r.device.ip else r.device.mac, 12.5.sp, color = ink(.68f), mono = true)
    }
    if (r.own) Label("Bu telefon", 12.5.sp, Modifier.padding(end = 8.dp), Mint)
    else {
        if (r.cut) Label("Kesik", 12.5.sp, color = Amber)
        Toggle(!r.cut, !s.busy, "$name internet") { s.setInternet(r, r.cut) }
    }
}

/* ---------- Ayarlar ---------- */

private fun updateText(u: UpdateState) = when (u) {
    UpdateState.Idle -> "Denetle"
    UpdateState.Checking -> "Denetleniyor…"
    UpdateState.UpToDate -> "Güncel"
    UpdateState.Failed -> "Denetlenemedi: ${Updater.lastError}"
    is UpdateState.Available -> "Güncelle: ${u.info.name}"
    is UpdateState.Downloading -> "İndiriliyor %${u.percent}"
    is UpdateState.Installing -> "Kuruluyor…"
}

@Composable
private fun SettingsScreen(s: AppState) = Page(s, Screen.SETTINGS) {
    Row(Modifier.enter(0).fillMaxWidth().height(76.dp).card(24.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(Mint), Alignment.Center) { Icon(Icons.NET, 24.dp, OnMint, 2f) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Label("ZTE F1611A", 16.sp, weight = 600)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Dot(Mint); Label(s.host, 12.5.sp, color = ink(.7f), mono = true) }
        }
    }
    Section("UYGULAMA", Modifier.enter(1))
    Column(Modifier.enter(2).fillMaxWidth().card(22.dp).padding(horizontal = 16.dp, vertical = 4.dp)) {
        Setting("Sürüm", BuildConfig.VERSION_NAME)
        Line()
        Setting("Güncelleme", updateText(s.update), accent = s.update is UpdateState.Available) { s.tapUpdate() }
        Line()
        Setting("Raporu kopyala", "") { s.copyReport() }
    }
    Section("OTURUM", Modifier.enter(3))
    Box(Modifier.enter(4).fillMaxWidth().height(56.dp).press { s.logout() }.card(22.dp).padding(horizontal = 16.dp), Alignment.CenterStart) {
        Label("Çıkış yap", 15.sp, color = Coral, weight = 500)
    }
}

@Composable
private fun Setting(title: String, value: String, accent: Boolean = false, onClick: (() -> Unit)? = null) = Row(
    Modifier.fillMaxWidth().height(56.dp).then(if (onClick != null) Modifier.press(onClick = onClick) else Modifier), Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    Label(title, 15.sp)
    Spacer(Modifier.weight(1f))
    Label(value, 14.sp, color = if (accent) Mint else ink(.7f), weight = if (accent) 600 else 400)
    if (onClick != null) Icon(Icons.NEXT, 18.dp, ink(.6f))
}

/* ---------- Yan menü ve bildirim ---------- */

@Composable
private fun SideMenu(s: AppState, layer: GraphicsLayer) {
    val p by animateFloatAsState(if (s.menuOpen) 1f else 0f, spring(.86f, 320f), label = "menü")
    if (p < .002f && !s.menuOpen) return
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = p.coerceIn(0f, 1f) }.background(Night.copy(alpha = .35f))
        .clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Menüyü kapat") { s.menuOpen = false })
    Column(
        Modifier.systemBarsPadding().padding(16.dp).width(304.dp).fillMaxHeight()
            .graphicsLayer { translationX = (p - 1) * 340.dp.toPx() }
            .frosted(layer, RoundedCornerShape(36.dp))
            .clickable(remember { MutableInteractionSource() }, null) { }.padding(20.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Mint), Alignment.Center) { Icon(Icons.NET, 22.dp, OnMint, 2f) }
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { Label("Modem", 17.sp, weight = 600); Label("ev ağı", 12.5.sp, color = ink(.68f)) }
            RoundButton(Icons.BACK, "Menüyü kapat") { s.menuOpen = false }
        }
        Section("ANA", Modifier.padding(start = 12.dp, top = 16.dp, bottom = 8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Item(s, Screen.PANO, Icons.GRID)
            Item(s, Screen.DEVICES, Icons.PHONE, s.rows.count { it.online })
        }
        Section("UYGULAMA", Modifier.padding(start = 12.dp, top = 16.dp, bottom = 8.dp))
        Item(s, Screen.SETTINGS, Icons.GEAR)
        Spacer(Modifier.weight(1f))
        Box(Modifier.fillMaxWidth().height(1.dp).background(white(.14f)))
        Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(white(.12f)).border(1.dp, white(.2f), CircleShape), Alignment.Center) { Label("Y", 15.sp, weight = 600) }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Label("Yusuf", 15.sp, weight = 600)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Dot(Mint); Label("modeme bağlı", 12.5.sp, color = ink(.68f)) }
            }
        }
    }
}

@Composable
private fun Item(s: AppState, screen: Screen, icon: String, badge: Int = 0) {
    val on = s.screen == screen
    val fill by animateFloatAsState(if (on) .13f else 0f, tween(260), label = "satır")
    Row(
        Modifier.fillMaxWidth().height(48.dp).press { s.screen = screen; s.menuOpen = false }.clip(CircleShape).background(white(fill))
            .border(1.dp, white(fill * 1.7f), CircleShape).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Icon(icon, 20.dp, if (on) Mint else ink(.86f))
        Label(screen.title, 15.sp, Modifier.weight(1f), if (on) Ink else ink(.86f), if (on) 600 else 500)
        if (badge > 0) Box(Modifier.height(22.dp).clip(CircleShape).background(Mint.copy(alpha = .16f)).padding(horizontal = 10.dp), Alignment.Center) { Label("$badge", 12.sp, color = Mint, weight = 600) }
    }
}

@Composable
private fun NoticeBar(s: AppState, layer: GraphicsLayer) {
    var shown by remember { mutableStateOf<Notice?>(null) }
    LaunchedEffect(s.notice) { s.notice?.let { shown = it; delay(if (it.tone == Tone.ERROR) 6000 else 3200); s.notice = null } }
    Box(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp), Alignment.BottomCenter) {
        AnimatedVisibility(s.notice != null, enter = slideInVertically(spring(.8f, 380f)) { it * 2 } + fadeIn(), exit = slideOutVertically(tween(260)) { it * 2 } + fadeOut()) {
            val n = s.notice ?: shown ?: return@AnimatedVisibility
            val c = tone(n.tone)
            Row(Modifier.fillMaxWidth().frosted(layer, RoundedCornerShape(22.dp), .1f, .2f).press { s.notice = null }.padding(14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(c.copy(alpha = .16f)), Alignment.Center) { Icon(if (n.tone == Tone.OK) Icons.CHECK else if (n.tone == Tone.WARN) Icons.CUT else Icons.ALERT, 18.dp, c, 2f) }
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { Label(n.title, 14.5.sp, weight = 600); Label(n.detail, 12.5.sp, color = ink(.72f), lines = 3, line = 17.sp) }
            }
        }
    }
}
