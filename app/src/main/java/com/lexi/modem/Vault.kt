package com.lexi.modem

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class Login(val host: String, val user: String, val password: String)

/** Giriş bilgilerini telefondan çıkarılamayan bir anahtarla (Android Keystore) şifreleyip saklar. */
class Vault(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("giris", Context.MODE_PRIVATE)

    fun save(l: Login) {
        runCatching {
            val c = Cipher.getInstance(MODE).apply { init(Cipher.ENCRYPT_MODE, key()) }
            val data = c.iv + c.doFinal(listOf(l.host, l.user, l.password).joinToString("\u0000").toByteArray())
            prefs.edit().putString("veri", Base64.encodeToString(data, Base64.NO_WRAP)).apply()
        }.onFailure { clear() }
    }

    /** Okunamayan kayıt (ör. telefon değişmişse) silinir, kullanıcı yeniden girer. */
    fun load(): Login? {
        val text = prefs.getString("veri", null) ?: return null
        return runCatching {
            val data = Base64.decode(text, Base64.NO_WRAP)
            val c = Cipher.getInstance(MODE).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12)) }
            val (h, u, p) = String(c.doFinal(data, 12, data.size - 12)).split("\u0000")
            Login(h, u, p)
        }.onFailure { clear() }.getOrNull()
    }

    fun clear() = prefs.edit().remove("veri").apply()

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            generateKey()
        }
    }

    private companion object { const val MODE = "AES/GCM/NoPadding"; const val ALIAS = "modem-giris" }
}
