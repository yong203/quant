package io.github.yong203.quant.ui

import android.app.Application
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.yong203.quant.QuantApp
import io.github.yong203.quant.toss.Credentials
import io.github.yong203.quant.toss.TossException
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException
import kotlinx.coroutines.launch

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    class Notice(val text: String, val isError: Boolean)

    private val app = application as QuantApp

    /** 등록된 client_id. secret은 화면으로 가져오지 않는다. */
    var registeredClientId by mutableStateOf<String?>(null)
        private set
    var editing by mutableStateOf(false)
        private set
    var clientId by mutableStateOf("")
    var clientSecret by mutableStateOf(TextFieldState())
        private set
    var busy by mutableStateOf(true)
        private set
    var notice by mutableStateOf<Notice?>(null)
        private set

    init {
        run {
            editing = true
            registeredClientId = app.credentials.load()?.clientId
            editing = registeredClientId == null
            null
        }
    }

    fun startEditing() {
        notice = null
        editing = true
    }

    fun cancelEditing() {
        clearInput()
        notice = null
        editing = false
    }

    fun register() = run {
        val credentials = Credentials(clientId.trim(), clientSecret.text.trim().toString())
        app.toss.register(credentials)
        app.monitor.restart()
        registeredClientId = credentials.clientId
        clearInput()
        editing = false
        "연결을 확인하고 저장했습니다."
    }

    fun checkConnection() = run {
        app.toss.accounts()
        "연결됐습니다."
    }

    fun delete() = run {
        app.tokens.deleteCredentials()
        app.monitor.restart()
        registeredClientId = null
        clearInput()
        editing = true
        "키를 삭제했습니다."
    }

    private fun clearInput() {
        clientId = ""
        clientSecret = TextFieldState()
    }

    /** [action]이 돌려준 문구나 실패 이유를 알린다. */
    private fun run(action: suspend () -> String?) {
        busy = true
        notice = null
        viewModelScope.launch {
            try {
                notice = action()?.let { Notice(it, isError = false) }
            } catch (e: TossException) {
                notice = Notice(errorMessage(e), isError = true)
            } catch (_: IOException) {
                notice = storageFailure()
            } catch (_: GeneralSecurityException) {
                notice = storageFailure()
            } catch (_: ProviderException) {
                notice = storageFailure()
            } finally {
                busy = false
            }
        }
    }

    private fun storageFailure() = Notice("기기의 키 저장소를 쓰지 못했습니다. 다시 시도해 주세요.", isError = true)
}
