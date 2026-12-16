package com.newapi.ops.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.newapi.ops.data.model.Site
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** 每个站点单独认证和加密。密钥由系统托管，偏好文件中只存随机 IV 和带认证标签的密文。 */
internal class SiteSessionCipher(private val json: Json) {
    private val key: SecretKey by lazy {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        store.getKey(ALIAS, null) as? SecretKey ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            generateKey()
        }
    }

    fun encrypt(site: Site): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        require(iv.size == IV_BYTES)
        val encrypted = cipher.doFinal(json.encodeToString(site).toByteArray())
        return Base64.getEncoder().encodeToString(iv + encrypted)
    }

    fun decrypt(metadata: Site, encoded: String): Site {
        val data = Base64.getDecoder().decode(encoded)
        require(data.size > IV_BYTES)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, data, 0, IV_BYTES))
        val bytes = cipher.doFinal(data, IV_BYTES, data.size - IV_BYTES)
        val site = json.decodeFromString<Site>(bytes.decodeToString())
        // 绝不把旧代次或其他地址的凭证装到当前站点。
        require(site.id == metadata.id && site.baseUrl == metadata.baseUrl && site.sessionVersion == metadata.sessionVersion)
        return site.copy(name = metadata.name, version = metadata.version)
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "com.newapi.ops.sessions.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
