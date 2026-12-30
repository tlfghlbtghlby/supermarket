package com.supermarket.debtbook.kt

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * يحفظ رموز الدخول (access / refresh) مشفّرة بمفتاح لا يخرج من مخزن مفاتيح الجهاز (Android Keystore).
 * بقية القيم تبقى كما هي. القيم القديمة غير المشفّرة تُقرأ كما هي ثم تُشفَّر تلقائياً عند أول تشغيل.
 * إن تعذّر التشفير على جهاز نادر يُحفظ الرمز كما كان بدل أن يتعطل الدخول؛ وإن تعذّر فك التشفير يُطلب الدخول من جديد.
 */
class SecureAuthPrefs(private val sp: SharedPreferences) : SharedPreferences by sp {
    private companion object {
        const val ALIAS = "auth_tokens_v1"
        const val MARK = "enc1:"
        val SECRET = setOf("access", "refresh")
    }

    init {
        // نقل الرموز القديمة إلى الشكل المشفّر مرة واحدة
        val ed = sp.edit(); var changed = false
        for (k in SECRET) sp.getString(k, null)?.let { if (!it.startsWith(MARK) && it.isNotEmpty()) { ed.putString(k, enc(it)); changed = true } }
        if (changed) ed.apply()
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build(),
        )
        return g.generateKey()
    }

    private fun enc(plain: String): String = try {
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key())
        MARK + Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(c.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    } catch (_: Exception) { plain }

    private fun dec(s: String): String? {
        if (!s.startsWith(MARK)) return s
        return try {
            val p = s.removePrefix(MARK).split(":")
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(p[0], Base64.NO_WRAP)))
            String(c.doFinal(Base64.decode(p[1], Base64.NO_WRAP)), Charsets.UTF_8)
        } catch (_: Exception) { null }
    }

    override fun getString(key: String, defValue: String?): String? {
        val v = sp.getString(key, null) ?: return defValue
        return if (key in SECRET) (dec(v) ?: defValue) else v
    }

    override fun edit(): SharedPreferences.Editor = Ed(sp.edit())

    private inner class Ed(private val e: SharedPreferences.Editor) : SharedPreferences.Editor {
        override fun putString(k: String, v: String?) = also { e.putString(k, if (k in SECRET && v != null) enc(v) else v) }
        override fun putStringSet(k: String, v: MutableSet<String>?) = also { e.putStringSet(k, v) }
        override fun putInt(k: String, v: Int) = also { e.putInt(k, v) }
        override fun putLong(k: String, v: Long) = also { e.putLong(k, v) }
        override fun putFloat(k: String, v: Float) = also { e.putFloat(k, v) }
        override fun putBoolean(k: String, v: Boolean) = also { e.putBoolean(k, v) }
        override fun remove(k: String) = also { e.remove(k) }
        override fun clear() = also { e.clear() }
        override fun commit(): Boolean = e.commit()
        override fun apply() = e.apply()
    }
}
