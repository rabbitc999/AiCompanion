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
    /**
     * 加密一段明文 Key，返回可安全落库的引用串。
     * @param plain 待加密的明文 Key（仅内存传递，绝不写日志）
     * @return `ks:<alias>:<iv>:<密文>` 形式的引用；真正密钥留在 Keystore 不导出
     */
    fun encrypt(plain: String): String
    /**
     * 把落库引用还原成明文 Key。
     * @param ref 库中保存的 `ks:` 引用串
     * @return 解密出的明文 Key；引用非法或密钥已丢失时返回 null（如换机/卸载后）
     */
    fun decrypt(ref: String): String?
    /**
     * 删除引用对应的 Keystore 密钥条目，使该引用永久失效。
     * @param ref 库中保存的 `ks:` 引用串
     */
    fun remove(ref: String)
}

class AndroidApiKeyVault : ApiKeyVault {

    private val keyStore: KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    /**
     * 加密一段明文 Key，返回可落库的引用串。
     * @param plain 待加密的明文 Key（仅内存传递）
     * @return `ks:<alias>:<iv>:<密文>` 引用；密钥材料留在 Keystore
     */
    override fun encrypt(plain: String): String {
        // 每次加密都用全新 alias：GCM 要求同一密钥下 IV 不可复用，逐条换密钥比自己管 IV 计数更省心。
        val alias = "aic_key_${System.currentTimeMillis()}_${SecureRandom().nextInt(Int.MAX_VALUE)}"
        val secretKey = getOrCreateKey(alias)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        // 密文里只有 alias/IV/密文，没有密钥本身；即使数据库泄露也解不出 Key。
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return "ks:$alias:${android.util.Base64.encodeToString(iv, android.util.Base64.NO_WRAP)}:" +
            android.util.Base64.encodeToString(ct, android.util.Base64.NO_WRAP)
    }

    /**
     * 把落库引用还原成明文 Key。
     * @param ref 库中保存的 `ks:` 引用串
     * @return 明文 Key；引用非法或密钥丢失时为 null
     */
    override fun decrypt(ref: String): String? {
        // 兼容老数据：非 ks: 开头的旧值直接当解密失败，不抛异常打断调用方。
        if (!ref.startsWith("ks:")) return null
        val parts = ref.split(":")
        if (parts.size != 4) return null
        val alias = parts[1]
        // 换机 / 卸载重装后 Keystore 里没有该 alias，runCatching 兜底返回 null 让上层重新要 Key。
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

    /**
     * 删除引用对应的 Keystore 条目，使该引用永久失效。
     * @param ref 库中保存的 `ks:` 引用串
     */
    override fun remove(ref: String) {
        if (!ref.startsWith("ks:")) return
        val alias = ref.split(":").getOrNull(1) ?: return
        // 删密钥条目即可：库里的引用串留着也解不开，删除失败（条目本就不存在）无需处理。
        runCatching { keyStore.deleteEntry(alias) }
    }

    /**
     * 读取或新建指定 alias 的密钥。
     * @param alias 密钥别名（每个 Key 一条，加密时新生成、解密时按引用取回）
     * @return 不导出的 AES 密钥；解密时若 alias 已丢失会现场生成一把，随后解密失败返回 null
     */
    private fun getOrCreateKey(alias: String): SecretKey {
        // 已存在就直接复用：解密必须用加密时那把密钥，绝不重新生成覆盖。
        (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            // 256 位 AES-GCM + 系统随机数 IV：密钥不可导出，且禁止调用方自带 IV，
            // 从根上杜绝 IV 复用导致 GCM 认证失效。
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
