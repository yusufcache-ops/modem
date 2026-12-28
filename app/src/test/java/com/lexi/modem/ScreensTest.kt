package com.lexi.modem

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.lexi.modem.ui.App
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Ekranları resme döker. Yalnızca EKRAN_KLASORU verilince çalışır (ağır). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xhdpi")
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val dir = System.getenv("EKRAN_KLASORU")

    private fun shot(name: String) {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(1500)
        val w = rule.activity.window
        val b = Bitmap.createBitmap(w.decorView.width, w.decorView.height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(w, b, { assertEquals(PixelCopy.SUCCESS, it) }, Handler(Looper.getMainLooper()))
        shadowOf(Looper.getMainLooper()).idle()
        File(dir!!, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun ekranlar() {
        assumeTrue(dir != null)
        val s = AppState(null)
        rule.mainClock.autoAdvance = false
        rule.setContent { App(s) }
        shot("1-giris")
        rule.runOnUiThread {
            s.latency.addAll(listOf(22, 24, 21, 29, 26, 33, 30, 35, 31, 37, 34, 18))
            s.rows = listOf(
                Row(Device("Yusuf-S26-Ultra", "52:00:00:00:00:01", "192.168.1.9"), false, true, true),
                Row(Device("POCO-X7-Pro", "d6:00:00:00:00:02", "192.168.1.6"), false, true, false),
                Row(Device("TECNO-CAMON-40", "0a:00:00:00:00:03", "192.168.1.7"), true, true, false),
                Row(Device("", "ea:00:00:00:00:04", "192.168.1.14"), false, true, false),
            )
            s.events.add(Event("21:58", "TECNO-CAMON-40 interneti kesildi", Tone.WARN)); s.events.add(Event("21:55", "Modeme bağlanıldı", Tone.OK))
            s.loggedIn = true
        }
        shot("2-pano")
        rule.onNodeWithContentDescription("Menüyü aç").performClick()
        shot("3-menu")
        rule.runOnUiThread { s.menuOpen = false; s.screen = Screen.DEVICES; s.notice = Notice("İnternet kesildi", "TECNO-CAMON-40", Tone.WARN) }
        shot("4-cihazlar")
        rule.runOnUiThread { s.notice = null; s.screen = Screen.SETTINGS }
        rule.mainClock.advanceTimeBy(4000)
        shot("5-ayarlar")
    }
}
