package com.supermarket.debtbook.kt

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import java.security.MessageDigest
import java.security.SecureRandom

/** تسجيل الدخول بحساب Google عبر مدير بيانات الاعتماد الرسمي. يعيد رمز الهوية مع قيمة التحقق (nonce) */
object GoogleAuth {
    class Result(val idToken: String, val rawNonce: String)

    val enabled: Boolean get() = Config.GOOGLE_WEB_CLIENT_ID.isNotBlank()

    private fun sha256Hex(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    /** يعيد null إن ألغى المستخدم الاختيار */
    suspend fun pick(ctx: Context): Result? {
        val raw = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val opt = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(Config.GOOGLE_WEB_CLIENT_ID)
            .setNonce(sha256Hex(raw))
            .build()
        val req = GetCredentialRequest.Builder().addCredentialOption(opt).build()
        return try {
            val c = CredentialManager.create(ctx).getCredential(ctx, req).credential
            if (c is CustomCredential && c.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                Result(GoogleIdTokenCredential.createFrom(c.data).idToken, raw)
            } else throw AuthException("تعذر الدخول بحساب Google")
        } catch (e: GetCredentialCancellationException) {
            null
        } catch (e: GetCredentialException) {
            throw AuthException("تعذر الدخول بحساب Google، تأكد من وجود حساب على الهاتف ومن الاتصال بالإنترنت")
        }
    }
}
