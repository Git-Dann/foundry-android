package uk.co.gitwork.foundry.session

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import uk.co.gitwork.foundry.core.credential.SecretStore
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Secrets encrypted with a key that never leaves the Android Keystore; only ciphertext is on disk.
 * The key's name is the authenticated data, so one secret's bytes can't be passed off as another's.
 */
class KeystoreSecretStore(context: Context) : SecretStore {
    private val prefs = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)

    override fun set(key: String, value: String) {
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()); updateAAD(key.toByteArray()) }
        val sealed = cipher.doFinal(value.toByteArray())
        // Written before returning: a token that isn't on disk yet is lost if the app is killed now.
        prefs.edit(commit = true) { putString(key, encode(cipher.iv) + ":" + encode(sealed)) }
    }

    override fun get(key: String): String? {
        val (iv, sealed) = prefs.getString(key, null)?.split(":")?.takeIf { it.size == 2 } ?: return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, decode(iv)))
            cipher.updateAAD(key.toByteArray())
            String(cipher.doFinal(decode(sealed)))
        } catch (_: GeneralSecurityException) {
            null // The phone's key was reset, so this can never be read again: signed out.
        }
    }

    override fun remove(key: String) = prefs.edit(commit = true) { remove(key) }

    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun decode(text: String) = Base64.decode(text, Base64.NO_WRAP)

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }

    private companion object {
        const val ALIAS = "foundry.secrets.v1"
        const val TRANSFORM = "AES/GCM/NoPadding"
    }
}
