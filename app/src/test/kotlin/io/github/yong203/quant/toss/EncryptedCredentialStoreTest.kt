package io.github.yong203.quant.toss

import java.io.File
import java.io.IOException
import java.security.ProviderException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EncryptedCredentialStoreTest {
    private class MemoryKeys : SecretKeys {
        val entries = mutableMapOf<String, SecretKey>()
        var failDelete = false
        var failCreate = false

        override fun names() = entries.keys.toList()
        override fun get(name: String) = entries[name]
        override fun create(name: String): SecretKey {
            if (failCreate) throw ProviderException("create failed")
            return KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { entries[name] = it }
        }

        override fun delete(name: String) {
            if (failDelete) throw ProviderException("delete failed")
            entries.remove(name)
        }
    }

    @get:Rule
    val folder = TemporaryFolder()

    private val keys = MemoryKeys()
    private lateinit var file: File
    private lateinit var store: EncryptedCredentialStore

    @Before
    fun setUp() {
        file = File(folder.root, "credentials")
        store = EncryptedCredentialStore(file, keys)
    }

    @Test
    fun `암호화해 저장하고 다시 읽는다`() = runBlocking {
        assertNull(store.load())
        store.save(Credentials("아이디\"", "my-secret"))
        assertFalse(file.readText().contains("my-secret"))
        assertLoaded("아이디\"", "my-secret")
    }

    @Test
    fun `새 값을 저장하면 옛 암호 키를 지운다`() = runBlocking {
        store.save(Credentials("old", "a"))
        store.save(Credentials("new", "b"))
        assertLoaded("new", "b")
        assertEquals(1, keys.entries.size)
    }

    @Test
    fun `파일을 쓰지 못하면 이전 값이 그대로 남는다`() = runBlocking {
        store.save(Credentials("old", "a"))
        blockWriting()
        assertTrue(runCatching { store.save(Credentials("new", "b")) }.exceptionOrNull() is IOException)
        assertLoaded("old", "a")
        assertEquals(1, keys.entries.size)
    }

    @Test
    fun `옛 암호 키를 지우지 못해도 저장은 성공하고 다음에 지운다`() = runBlocking {
        store.save(Credentials("old", "a"))
        keys.failDelete = true
        store.save(Credentials("new", "b"))
        assertLoaded("new", "b")
        keys.failDelete = false
        store.save(Credentials("newer", "c"))
        assertEquals(1, keys.entries.size)
    }

    @Test
    fun `삭제하면 파일과 암호 키가 모두 없어진다`() = runBlocking {
        store.save(Credentials("id", "a"))
        store.delete()
        assertNull(store.load())
        assertFalse(file.exists())
        assertTrue(keys.entries.isEmpty())
    }

    @Test
    fun `암호 키를 지우지 못해도 삭제는 성공하고 다음 저장 때 지운다`() = runBlocking {
        store.save(Credentials("old", "a"))
        keys.failDelete = true
        store.delete()
        assertNull(store.load())
        keys.failDelete = false
        store.save(Credentials("new", "b"))
        assertEquals(1, keys.entries.size)
    }

    @Test
    fun `암호 키를 만들지 못하면 이전 값이 그대로 남는다`() = runBlocking {
        store.save(Credentials("old", "a"))
        keys.failCreate = true
        assertTrue(runCatching { store.save(Credentials("new", "b")) }.exceptionOrNull() is ProviderException)
        assertLoaded("old", "a")
        assertEquals(1, keys.entries.size)
    }

    @Test
    fun `파일을 교체하지 못하면 이전 값이 그대로 남는다`() = runBlocking {
        store.save(Credentials("old", "a"))
        val failing = EncryptedCredentialStore(file, keys) { _, _ -> throw IOException("move failed") }
        assertTrue(runCatching { failing.save(Credentials("new", "b")) }.exceptionOrNull() is IOException)
        assertLoaded("old", "a")
        assertEquals(1, keys.entries.size)
        assertEquals(listOf("credentials"), folder.root.list()?.toList())
    }

    @Test
    fun `암호 키가 없거나 다르거나 파일이 깨지면 읽을 수 없다고 알린다`() = runBlocking {
        store.save(Credentials("id", "a"))
        val name = keys.entries.keys.single()
        keys.create(name)
        assertUnreadable()
        keys.entries.clear()
        assertUnreadable()
        file.writeText("broken")
        assertUnreadable()
    }

    /** 임시 파일 자리에 비어 있지 않은 폴더를 두어 쓰기를 실패하게 한다. */
    private fun blockWriting() = assertTrue(File(folder.root, "credentials.tmp/x").mkdirs())

    private suspend fun assertLoaded(clientId: String, clientSecret: String) {
        val loaded = store.load()
        assertEquals(clientId to clientSecret, loaded?.clientId to loaded?.clientSecret)
    }

    private suspend fun assertUnreadable() =
        assertTrue(runCatching { store.load() }.exceptionOrNull() is TossException.UnreadableCredentials)
}
