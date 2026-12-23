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
    private val _selectedStock = MutableStateFlow(prefs.getString(SELECTED_STOCK, null))

    val keepScreenOn: StateFlow<Boolean> = _keepScreenOn.asStateFlow()

    /** 왼쪽 종목 목록을 펼쳤는지. */
    val listOpen: StateFlow<Boolean> = _listOpen.asStateFlow()

    /** 마지막에 고른 종목의 코드. 목록에서 빠진 종목일 수도 있다. */
    val selectedStock: StateFlow<String?> = _selectedStock.asStateFlow()

    fun setKeepScreenOn(on: Boolean) {
        prefs.edit { putBoolean(KEEP_SCREEN_ON, on) }
        _keepScreenOn.value = on
    }

    fun setListOpen(open: Boolean) {
        prefs.edit { putBoolean(LIST_OPEN, open) }
        _listOpen.value = open
    }

    fun setSelectedStock(symbol: String) {
        prefs.edit { putString(SELECTED_STOCK, symbol) }
        _selectedStock.value = symbol
    }

    private companion object {
        const val KEEP_SCREEN_ON = "keepScreenOn"
        const val LIST_OPEN = "listOpen"
        const val SELECTED_STOCK = "selectedStock"
    }
}
