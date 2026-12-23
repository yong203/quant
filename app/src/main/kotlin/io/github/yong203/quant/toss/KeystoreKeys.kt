package io.github.yong203.quant.toss

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** 기기 밖으로 꺼낼 수 없는 Android Keystore의 AES 키. */
class KeystoreKeys : SecretKeys {
    override fun names(): List<String> =
        keyStore().aliases().toList().filter { it.startsWith(PREFIX) }.map { it.removePrefix(PREFIX) }

    override fun get(name: String): SecretKey? = keyStore().getKey(PREFIX + name, null) as SecretKey?

    override fun create(name: String): SecretKey {
        val spec = KeyGenParameterSpec.Builder(
            PREFIX + name,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
            .apply { init(spec) }
            .generateKey()
    }

    override fun delete(name: String) = keyStore().deleteEntry(PREFIX + name)

    private fun keyStore() = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val PREFIX = "toss-credentials-"
    }
}
