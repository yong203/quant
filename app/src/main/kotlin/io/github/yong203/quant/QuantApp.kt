package io.github.yong203.quant

import android.app.Application
import android.os.SystemClock
import io.github.yong203.quant.toss.CredentialStore
import io.github.yong203.quant.toss.EncryptedCredentialStore
import io.github.yong203.quant.toss.KeystoreKeys
import io.github.yong203.quant.toss.TokenManager
import io.github.yong203.quant.toss.TossApi
import io.github.yong203.quant.toss.TossClient
import java.io.File
import java.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

class QuantApp : Application() {
    lateinit var settings: Settings
        private set
    lateinit var credentials: CredentialStore
        private set
    lateinit var tokens: TokenManager
        private set
    lateinit var toss: TossClient
        private set

    override fun onCreate() {
        super.onCreate()
        val http = OkHttpClient.Builder()
            .callTimeout(Duration.ofSeconds(15))
            .followRedirects(false)
            .build()
        val api = TossApi("https://openapi.tossinvest.com".toHttpUrl(), http)
        settings = Settings(this)
        credentials = EncryptedCredentialStore(File(noBackupFilesDir, "credentials"), KeystoreKeys())
        tokens = TokenManager(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            store = credentials,
            issue = api::issueToken,
            now = { SystemClock.elapsedRealtime().milliseconds },
        )
        toss = TossClient(api, tokens)
    }
}
