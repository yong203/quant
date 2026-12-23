package io.github.yong203.quant

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _keepScreenOn = MutableStateFlow(prefs.getBoolean(KEEP_SCREEN_ON, true))
    private val _listOpen = MutableStateFlow(prefs.getBoolean(LIST_OPEN, true))

    val keepScreenOn: StateFlow<Boolean> = _keepScreenOn.asStateFlow()

    /** 왼쪽 종목 목록을 펼쳤는지. */
    val listOpen: StateFlow<Boolean> = _listOpen.asStateFlow()

    fun setKeepScreenOn(on: Boolean) {
        prefs.edit { putBoolean(KEEP_SCREEN_ON, on) }
        _keepScreenOn.value = on
    }

    fun setListOpen(open: Boolean) {
        prefs.edit { putBoolean(LIST_OPEN, open) }
        _listOpen.value = open
    }

    private companion object {
        const val KEEP_SCREEN_ON = "keepScreenOn"
        const val LIST_OPEN = "listOpen"
    }
}
