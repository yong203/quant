package io.github.yong203.quant

import android.content.Context
import androidx.core.content.edit
import io.github.yong203.quant.monitor.CardOrder
import io.github.yong203.quant.monitor.CardStocks
import io.github.yong203.quant.monitor.CardView
import io.github.yong203.quant.monitor.Screen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _keepScreenOn = MutableStateFlow(prefs.getBoolean(KEEP_SCREEN_ON, true))
    private val _listOpen = MutableStateFlow(prefs.getBoolean(LIST_OPEN, true))
    private val _screen = MutableStateFlow(Screen.decode(prefs.getString(SCREEN, null)))
    private val _cardView = MutableStateFlow(CardView.decode(prefs.getString(CARD_VIEW, null)))
    private val _cardOrder = MutableStateFlow(CardOrder.decode(prefs.getString(CARD_ORDER, null)))
    private val _cardStocks = MutableStateFlow(CardStocks.decode(prefs.getString(CARD_STOCKS, null)))
    private val _selectedStock = MutableStateFlow(prefs.getString(SELECTED_STOCK, null))

    val keepScreenOn: StateFlow<Boolean> = _keepScreenOn.asStateFlow()

    /** 왼쪽 종목 목록을 펼쳤는지. */
    val listOpen: StateFlow<Boolean> = _listOpen.asStateFlow()

    /** 마지막에 보던 화면. */
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    /** 카드에 보일 기간과 항목. */
    val cardView: StateFlow<CardView> = _cardView.asStateFlow()

    /** 카드와 모든 종목 목록의 순서. */
    val cardOrder: StateFlow<CardOrder> = _cardOrder.asStateFlow()

    /** 카드에 보일 종목. */
    val cardStocks: StateFlow<CardStocks> = _cardStocks.asStateFlow()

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

    fun setScreen(screen: Screen) {
        prefs.edit { putString(SCREEN, screen.name) }
        _screen.value = screen
    }

    fun setCardView(view: CardView) {
        prefs.edit { putString(CARD_VIEW, view.encode()) }
        _cardView.value = view
    }

    fun setCardOrder(order: CardOrder) {
        prefs.edit { putString(CARD_ORDER, order.encode()) }
        _cardOrder.value = order
    }

    fun setCardStocks(stocks: CardStocks) {
        prefs.edit { putString(CARD_STOCKS, stocks.encode()) }
        _cardStocks.value = stocks
    }

    fun setSelectedStock(symbol: String) {
        prefs.edit { putString(SELECTED_STOCK, symbol) }
        _selectedStock.value = symbol
    }

    private companion object {
        const val KEEP_SCREEN_ON = "keepScreenOn"
        const val LIST_OPEN = "listOpen"
        const val SCREEN = "screen"
        const val CARD_VIEW = "cardView"
        const val CARD_ORDER = "cardOrder"
        const val CARD_STOCKS = "cardStocks"
        const val SELECTED_STOCK = "selectedStock"
    }
}
