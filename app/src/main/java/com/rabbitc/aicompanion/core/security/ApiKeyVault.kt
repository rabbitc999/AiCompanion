package com.rabbitc.aicompanion.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * API Key 安全存储。
 *
 * 使用 AndroidKeyStore 中按配置生成的不导出 AES 密钥做 AES-GCM 加密，
 * 密文与 IV 以 `ks:<alias>:<ivB64>:<ctB64>` 引用形式落库，
 * 密钥材料本身不可导出、不出 Keystore。Key 明文不写日志、不进普通字段。
 */
interface ApiKeyVault {
    fun encrypt(plain: String): String
    fun decrypt(ref: String): String?
    fun remove(ref: String)
}

class AndroidApiKeyVault : ApiKeyVault {

    private val keyStore: KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    override fun encrypt(plain: String): String {
        val alias = "aic_key_${System.currentTimeMillis()}_${SecureRandom().nextInt(Int.MAX_VALUE)}"
        val secretKey = getOrCreateKey(alias)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return "ks:$alias:${android.util.Base64.encodeToString(iv, android.util.Base64.NO_WRAP)}:" +
            android.util.Base64.encodeToString(ct, android.util.Base64.NO_WRAP)
    }

    override fun decrypt(ref: String): String? {
        if (!ref.startsWith("ks:")) return null
        val parts = ref.split(":")
        if (parts.size != 4) return null
        val alias = parts[1]
        return runCatching {
            val secretKey = getOrCreateKey(alias)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                secretKey,
                GCMParameterSpec(GCM_TAG_BITS, android.util.Base64.decode(parts[2], android.util.Base64.NO_WRAP)),
            )
            String(cipher.doFinal(android.util.Base64.decode(parts[3], android.util.Base64.NO_WRAP)), Charsets.UTF_8)
        }.getOrNull()
    }

    override fun remove(ref: String) {
        if (!ref.startsWith("ks:")) return
        val alias = ref.split(":").getOrNull(1) ?: return
        runCatching { keyStore.deleteEntry(alias) }
    }

    private fun getOrCreateKey(alias: String): SecretKey {
        (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
    }
}
