package dev.skiff.ssh

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/** Everything the app persists lives in one AES-GCM file whose key never leaves Android Keystore. */
object Store {
    private const val ALIAS = "skiff_master"
    private lateinit var file: File
    private val io = Executors.newSingleThreadExecutor()
    private val flow = MutableStateFlow(AppData())
    val data: StateFlow<AppData> = flow
    val now get() = flow.value

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "data.bin")
        if (file.exists()) {
            try {
                flow.value = upgrade(json.decodeFromString(String(decrypt(masterKey(), file.readBytes()))))
            } catch (e: Exception) {
                // Keep the unreadable file instead of overwriting it with empty data.
                Log.e("Skiff", "cannot read data", e)
                file.renameTo(File(ctx.filesDir, "data.bad-${System.currentTimeMillis()}"))
            }
        }
        applyLang()
    }

    /** Brings data written by older versions up to date. */
    fun upgrade(d: AppData): AppData {
        val k = Keys.migrate(d)
        var s = k.settings
        // 1.2 introduced the house colours; whoever prefers the wallpaper can choose it again
        if (k.version < 2 && s.palette == "dynamic") s = s.copy(palette = SEEDS[0])
        // and 1.3 went to sea: the red of 1.2 was the default, blue is the new one
        if (k.version < 3 && s.palette == "FF9C4032") s = s.copy(palette = SEEDS[0])
        return k.copy(version = maxOf(k.version, 3), settings = s)
    }

    @Synchronized
    fun update(f: (AppData) -> AppData) {
        val next = f(flow.value)
        if (next == flow.value) return
        flow.value = next
        applyLang()
        io.execute {
            try {
                val tmp = File(file.path + ".tmp")
                tmp.writeBytes(encrypt(masterKey(), json.encodeToString(next).toByteArray()))
                if (!tmp.renameTo(file)) Log.e("Skiff", "rename failed")
            } catch (e: Exception) {
                Log.e("Skiff", "save failed", e)
            }
        }
    }

    fun settings(f: (Settings) -> Settings) = update { it.copy(settings = f(it.settings)) }

    fun applyLang() {
        useChinese = when (flow.value.settings.lang) {
            "zh" -> true
            "en" -> false
            else -> Locale.getDefault().language == "zh"
        }
    }

    private fun masterKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).build()
            )
            generateKey()
        }
    }
}

fun encrypt(key: SecretKey, plain: ByteArray): ByteArray {
    val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
    return c.iv + c.doFinal(plain)
}

fun decrypt(key: SecretKey, blob: ByteArray): ByteArray {
    require(blob.size > 28) { "truncated" }
    val c = Cipher.getInstance("AES/GCM/NoPadding")
    c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob, 0, 12))
    return c.doFinal(blob, 12, blob.size - 12)
}

/** Portable, password-encrypted export: magic | salt(16) | iv(12) | ciphertext. */
object Backup {
    private val MAGIC = "SKIFF1".toByteArray()

    private fun key(password: String, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(password.toCharArray(), salt, 210_000, 256)
        return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
    }

    fun seal(data: AppData, password: String): ByteArray {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return MAGIC + salt + encrypt(key(password, salt), json.encodeToString(data).toByteArray())
    }

    fun open(blob: ByteArray, password: String): AppData {
        require(blob.size > MAGIC.size + 16 && blob.copyOf(MAGIC.size).contentEquals(MAGIC)) { tr("不是 Skiff 备份文件", "Not a Skiff backup") }
        val salt = blob.copyOfRange(MAGIC.size, MAGIC.size + 16)
        return json.decodeFromString(String(decrypt(key(password, salt), blob.copyOfRange(MAGIC.size + 16, blob.size))))
    }
}
