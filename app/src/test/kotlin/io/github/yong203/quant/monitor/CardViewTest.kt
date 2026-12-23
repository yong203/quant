package io.github.yong203.quant.monitor

import org.junit.Assert.assertEquals
import org.junit.Test

class CardViewTest {
    @Test
    fun `저장한 값이 없으면 60일까지와 모든 항목이 보인다`() {
        assertEquals(CardView(listOf(20, 40, 60), Measure.entries), CardView.decode(null))
    }

    @Test
    fun `저장한 값을 그대로 되살린다`() {
        val views = listOf(
            CardView(),
            CardView(listOf(20, 240), listOf(Measure.FOREIGNER, Measure.INSTITUTION)),
            CardView(PERIODS),
            CardView(periods = emptyList()),
            CardView(measures = emptyList()),
            CardView(emptyList(), emptyList()),
        )
        for (view in views) assertEquals(view, CardView.decode(view.encode()))
    }

    @Test
    fun `모두 끌 수 있고 기간이나 항목이 비면 계기판이 없다`() {
        val view = CardView(listOf(40), listOf(Measure.VOLUME))
        assertEquals(CardView(emptyList(), emptyList()), view.toggle(40).toggle(Measure.VOLUME))
        assertEquals(true, view.hasGauges)
        assertEquals(false, view.toggle(40).hasGauges)
        assertEquals(false, view.toggle(Measure.VOLUME).hasGauges)
        assertEquals(view, view.toggle(40).toggle(40))
    }

    @Test
    fun `켠 순서와 상관없이 정해진 순서로 보인다`() {
        val view = CardView(listOf(60), listOf(Measure.INSTITUTION))
            .toggle(240).toggle(20).toggle(40).toggle(Measure.VOLUME).toggle(Measure.PRICE)
        assertEquals(listOf(20, 40, 60, 240), view.periods)
        assertEquals(listOf(Measure.PRICE, Measure.VOLUME, Measure.INSTITUTION), view.measures)
        assertEquals(listOf(20, 60, 240), view.toggle(40).periods)
    }
}
