package io.github.yong203.quant

import android.app.Application
import android.os.SystemClock
import io.github.yong203.quant.monitor.Monitor
import io.github.yong203.quant.monitor.StockCatalog
import io.github.yong203.quant.monitor.Watchlist
import io.github.yong203.quant.toss.CredentialStore
import io.github.yong203.quant.toss.EncryptedCredentialStore
import io.github.yong203.quant.toss.KeystoreKeys
import io.github.yong203.quant.toss.TokenManager
import io.github.yong203.quant.toss.TossApi
import io.github.yong203.quant.toss.TossClient
import io.github.yong203.quant.toss.TradeStream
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
    lateinit var watchlist: Watchlist
        private set
    lateinit var catalog: StockCatalog
        private set
    lateinit var monitor: Monitor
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
        watchlist = Watchlist(this)
        catalog = StockCatalog(File(filesDir, "stocks"), toss::listedStocks)
        monitor = Monitor(
            toss = toss,
            stream = TradeStream("https://openapi-ws.tossinvest.com/ws/v1", http, tokens),
            catalog = catalog,
            watched = watchlist.stocks,
        )
    }
}
