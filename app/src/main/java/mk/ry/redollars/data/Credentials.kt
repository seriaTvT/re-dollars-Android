package mk.ry.redollars.data

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Separate aliases and authenticated labels prevent mixing backend and push credentials. */
internal class CredentialCipher(private val key: (String) -> SecretKey = ::deviceKey) {
    fun seal(label: String, value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(label))
        cipher.updateAAD(label.toByteArray())
        val iv = cipher.iv
        require(iv.size == 12)
        return Base64.getEncoder().encodeToString(iv + cipher.doFinal(value.toByteArray()))
    }

    fun open(label: String, encoded: String): String {
        val bytes = Base64.getDecoder().decode(encoded)
        require(bytes.size >= 28)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(label), GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD(label.toByteArray())
        return cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
    }
}

@Synchronized
private fun deviceKey(label: String): SecretKey {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (store.getKey(label, null) as? SecretKey)?.let { return it }
    val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
    generator.init(KeyGenParameterSpec.Builder(label, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256).build())
    return generator.generateKey()
}

/** Never expose a stale read or allow an outstanding migration to undo a logout. */
internal class CredentialSlot(
    private val label: String,
    private val cipher: CredentialCipher,
    private val readStored: () -> Pair<String?, String?>,
    private val replace: (String?) -> Unit,
) {
    constructor(prefs: SharedPreferences, legacy: String) : this(
        "redollars.v1.$legacy", CredentialCipher(),
        { prefs.getString("sealed_v1_$legacy", null) to prefs.getString(legacy, null) },
        { value -> prefs.edit().remove(legacy).putString("sealed_v1_$legacy", value).apply() },
    )

    private var revision = 0L

    @Synchronized fun clear() {
        revision++
        replace(null)
    }

    suspend fun read(): String? {
        val (stamp, stored) = synchronized(this) { revision to readStored() }
        val (sealed, legacy) = stored
        if (sealed == null && legacy == null) return null
        val (plain, migrated) = withContext(Dispatchers.IO) {
            if (sealed != null) {
                val value = try {
                    cipher.open(label, sealed)
                } catch (_: javax.crypto.BadPaddingException) {
                    return@withContext null to sealed
                } catch (_: IllegalArgumentException) {
                    return@withContext null to sealed
                }
                value to sealed
            } else requireNotNull(legacy) to cipher.seal(label, legacy)
        }
        return synchronized(this) {
            if (revision != stamp) return null
            if (legacy != null && readStored().second != null) replace(migrated)
            plain
        }
    }

    suspend fun write(value: String): Boolean {
        val stamp = synchronized(this) { revision }
        val encoded = withContext(Dispatchers.IO) { cipher.seal(label, value) }
        return synchronized(this) {
            if (revision != stamp) return false
            revision++
            replace(encoded)
            true
        }
    }
}
