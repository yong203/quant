package io.github.yong203.quant.monitor

import io.github.yong203.quant.toss.Country
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardViewTest {
    @Test
    fun `저장한 값이 없으면 60일까지와 처음의 네 항목이 보인다`() {
        val four = listOf(Measure.PRICE, Measure.VOLUME, Measure.FOREIGNER, Measure.INSTITUTION)
        assertEquals(CardView(listOf(20, 40, 60), four), CardView.decode(null))
    }

    @Test
    fun `항목이 늘기 전에 저장한 선택은 그대로다`() {
        // 네 항목을 모두 켠 저장값에는 항목이 적혀 있지 않다.
        assertEquals(CardView(PERIODS, DEFAULT_MEASURES), CardView.decode("""{"periods":[20,40,60,120,240]}"""))
        assertEquals(
            CardView(listOf(20), listOf(Measure.PRICE, Measure.FOREIGNER)),
            CardView.decode("""{"periods":[20],"measures":["PRICE","FOREIGNER"]}"""),
        )
        assertEquals(CardView(measures = emptyList()), CardView.decode("""{"measures":[]}"""))
    }

    @Test
    fun `항목이 많아지면 한 줄의 카드를 줄인다`() {
        val expected = listOf(3, 3, 3, 3, 3, 2, 2, 1, 1, 1, 1, 1, 1)
        assertEquals(expected, (0..12).map { CardView(measures = Measure.entries.take(it)).cardsPerRow })
        assertEquals(3, CardView(periods = emptyList(), measures = Measure.entries).cardsPerRow) // 계기판이 없다.
    }

    @Test
    fun `미국 종목에는 일봉으로 구하는 항목만 있다`() {
        val common = listOf(Measure.PRICE, Measure.CHANGE, Measure.RANGE, Measure.VOLUME)
        assertEquals(common, Measure.entries.filter { it.covers(Country.US) })
        assertEquals(common, Measure.entries.filterNot { it.domestic })
        assertEquals(Measure.entries.toList(), Measure.entries.filter { it.covers(Country.KR) })
    }

    @Test
    fun `저장한 값을 그대로 되살린다`() {
        val views = listOf(
            CardView(),
            CardView(listOf(20, 240), listOf(Measure.FOREIGNER, Measure.INSTITUTION)),
            CardView(PERIODS),
            CardView(measures = Measure.entries),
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

    @Test
    fun `국내 종목이 하나라도 있으면 모든 카드가 같은 열을 쓰고, 모두 미국이면 있는 항목만 쓴다`() {
        val view = CardView(measures = listOf(Measure.PRICE, Measure.VOLUME, Measure.FOREIGNER, Measure.CREDIT))
        assertEquals(view.measures, view.columns(setOf(Country.KR, Country.US)))
        assertEquals(view.measures, view.columns(setOf(Country.KR)))
        assertEquals(listOf(Measure.PRICE, Measure.VOLUME), view.columns(setOf(Country.US)))
    }

    @Test
    fun `기간 합계는 처음에 꺼져 있고, 합계가 생기기 전에 저장한 선택은 그대로다`() {
        assertFalse(CardView.decode(null).sums)
        val saved = """{"periods":[20,240],"measures":["PENSION"]}"""
        assertEquals(CardView(listOf(20, 240), listOf(Measure.PENSION), sums = false), CardView.decode(saved))
        val on = CardView(sums = true)
        assertEquals(on, CardView.decode(on.encode()))
        assertTrue(on.toggle(20).toggle(Measure.FOREIGNER).sums)
    }

    @Test
    fun `합계를 켜면 순매수 항목에만 일봉도 쓴다`() {
        assertEquals(setOf(Source.INVESTORS), CardView().sources(Measure.PENSION))
        val on = CardView(sums = true)
        assertEquals(setOf(Source.INVESTORS, Source.BARS), on.sources(Measure.PENSION))
        assertEquals(setOf(Source.CREDIT), on.sources(Measure.CREDIT))
        assertEquals(5, Measure.entries.count { it.summable })
    }
}
