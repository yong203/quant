package io.github.yong203.quant.toss

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.READ
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** 암호 키를 이름별로 보관하는 곳. */
interface SecretKeys {
    fun names(): List<String>
    fun get(name: String): SecretKey?
    fun create(name: String): SecretKey
    fun delete(name: String)
}

/**
 * 토스 키를 암호화해 [file]에 둔다. 저장할 때마다 새 암호 키를 만들고 그 이름을 암호문과 한 파일에 적는다.
 * 파일은 한 번에 바뀌고 옛 암호 키는 그 뒤에 지우므로, 저장이 중간에 끊겨도 이전 값을 읽을 수 있다.
 */
class EncryptedCredentialStore(
    private val file: File,
    private val keys: SecretKeys,
    private val replace: (from: File, to: File) -> Unit = { from, to ->
        Files.move(from.toPath(), to.toPath(), ATOMIC_MOVE)
    },
) : CredentialStore {
    private val temp = File(file.path + ".tmp")

    override suspend fun load(): Credentials? = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext null
        try {
            val (name, encrypted) = file.readText().split('\n').also { require(it.size == 2) }
            decrypt(keys.get(name) ?: throw GeneralSecurityException("encryption key is missing"), encrypted)
        } catch (e: GeneralSecurityException) {
            throw TossException.UnreadableCredentials(e)
        } catch (e: IllegalArgumentException) {
            throw TossException.UnreadableCredentials(e)
        } catch (e: ProviderException) {
            throw TossException.UnreadableCredentials(e)
        } catch (e: IOException) {
            throw TossException.UnreadableCredentials(e)
        }
    }

    override suspend fun save(credentials: Credentials) = withContext(Dispatchers.IO) {
        val name = UUID.randomUUID().toString()
        var saved = false
        try {
            val content = name + "\n" + encrypt(keys.create(name), credentials)
            FileOutputStream(temp).use {
                it.write(content.toByteArray())
                it.fd.sync()
            }
            replace(temp, file)
            saved = true
        } finally {
            if (!saved) {
                temp.delete()
                cleanUp { keys.delete(name) }
            }
        }
        cleanUp {
            syncDirectory()
            keys.names().filter { it != name }.forEach(keys::delete)
        }
    }

    override suspend fun delete() = withContext(Dispatchers.IO) {
        Files.deleteIfExists(file.toPath())
        cleanUp {
            syncDirectory()
            keys.names().forEach(keys::delete)
        }
    }

    /** 파일 교체나 삭제가 디스크에 남은 것을 보장한다. */
    private fun syncDirectory() = FileChannel.open(file.absoluteFile.parentFile!!.toPath(), READ).use { it.force(true) }

    /** 남은 암호 키는 해가 없고 다음 저장이나 삭제 때 다시 지우므로 실패해도 결과를 바꾸지 않는다. */
    private fun cleanUp(action: () -> Unit) {
        try {
            action()
        } catch (_: IOException) {
        } catch (_: GeneralSecurityException) {
        } catch (_: ProviderException) {
        }
    }

    private fun encrypt(key: SecretKey, credentials: Credentials): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key) }
        val plain = Json.encodeToString(listOf(credentials.clientId, credentials.clientSecret))
        return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(plain.toByteArray()))
    }

    private fun decrypt(key: SecretKey, encrypted: String): Credentials {
        val bytes = Base64.getDecoder().decode(encrypted)
        require(bytes.size > IV_BYTES)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
        val plain = cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString()
        val (clientId, clientSecret) = Json.decodeFromString<List<String>>(plain)
        return Credentials(clientId, clientSecret)
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
