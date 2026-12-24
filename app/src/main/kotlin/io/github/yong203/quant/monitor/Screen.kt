package io.github.yong203.quant.monitor

/** 상단에서 오가는 화면. 이름으로 저장한다. */
enum class Screen(val title: String) {
    QUOTES("시세"),
    CARDS("카드"),
    DETAIL("상세");

    companion object {
        fun decode(saved: String?) = entries.find { it.name == saved } ?: DETAIL
    }
}

/**
 * 지금 화면과 돌아갈 화면.
 *
 * @property from 종목을 눌러 상세 화면에 들어왔으면 그 종목이 있던 화면. 뒤로 가면 이 화면으로 돌아간다.
 */
data class Route(val screen: Screen, val from: Screen? = null) {
    fun openStock() = Route(Screen.DETAIL, from = screen)
    fun back() = from?.let { Route(it) }
}

/**
 * [screen]에 보이는 것만 조회한다.
 *
 * @param cards 카드에 보이는 종목.
 */
fun Monitor.show(screen: Screen, cardView: CardView, cards: List<Stock>, target: ChartTarget?) {
    chart.select(target.takeIf { screen == Screen.DETAIL })
    dayCharts.show(screen == Screen.QUOTES)
    histories.show(
        stocks = cards.associate { it.symbol to it.country },
        sources = if (screen == Screen.CARDS && cardView.hasGauges) cardView.measures.flatMap(cardView::sources) else emptyList(),
    )
}
