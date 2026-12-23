package io.github.yong203.quant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.yong203.quant.monitor.CardView
import io.github.yong203.quant.monitor.DEFAULT_PERIODS
import io.github.yong203.quant.monitor.Feed
import io.github.yong203.quant.monitor.Gauge
import io.github.yong203.quant.monitor.Gauges
import io.github.yong203.quant.monitor.MarketPhase
import io.github.yong203.quant.monitor.MarketStatus
import io.github.yong203.quant.monitor.Quote
import io.github.yong203.quant.monitor.Score
import io.github.yong203.quant.monitor.Stock
import io.github.yong203.quant.monitor.changeRate
import io.github.yong203.quant.monitor.score
import io.github.yong203.quant.toss.Country
import java.math.BigDecimal
import java.time.LocalDate

/** 태블릿에서 카드 화면의 카드와 거의 같은 크기. */
private val CARD_WIDTH = 392.dp
private val CARD_HEIGHT = 308.dp
private val SUMMARY_GAP = 24.dp
private val TERM_WIDTH = 104.dp
private val TEXT_WIDTH = 560.dp

/** 2026년 12월 23일 장이 끝난 뒤 토스에서 받은 삼성전자의 실제 값. 글과 숫자가 어긋나지 않도록 글도 이 값으로 쓴다. */
internal object GuideExample {
    private val day = LocalDate.of(2026, 12, 23)
    private val price = BigDecimal(182_400)
    val previousClose = BigDecimal(177_600)

    val volume = BigDecimal(26_425_904)
    val foreignerBuy = BigDecimal(5_142_948)
    val foreignerSell = BigDecimal(3_857_044)
    val foreignerNet: BigDecimal = foreignerBuy - foreignerSell
    private val institutionNet = BigDecimal(1_371_681)

    val stock = Stock("005930", "삼성전자", Country.KR)
    val quote = Quote(price, changeRate(price, previousClose), realtime = true, day)
    val gauges = Gauges(
        price = Gauge(scores(Triple(10, 9, -0.0242), Triple(12, 27, -0.6254), Triple(12, 47, -0.8794))),
        volume = Gauge(scores(Triple(10, 10, -0.1323), Triple(18, 22, -0.2915), Triple(27, 33, -0.2533))),
        foreigner = Gauge(
            scores(Triple(16, 4, 0.7830), Triple(32, 8, 0.7731), Triple(48, 12, 0.8653)),
            netShare = foreignerNet.toDouble() / volume.toDouble(),
        ),
        institution = Gauge(
            scores(Triple(15, 5, 0.6123), Triple(31, 9, 0.7613), Triple(49, 11, 0.8669)),
            netShare = institutionNet.toDouble() / volume.toDouble(),
        ),
        volumeRate = null,
    )

    /** [DEFAULT_PERIODS]마다 더 낮은 날 수, 더 높은 날 수, z. */
    private fun scores(vararg counts: Triple<Int, Int, Double>): List<Score> =
        DEFAULT_PERIODS.zip(counts) { period, (lower, higher, z) -> score(lower, higher, period, z) }
}

/** 카드와 상세 화면의 수치를 설명하는 안내서. */
@Composable
fun GuideScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val example = GuideExample
    val price = example.gauges.price.scores.map { it!!.level }
    val foreigner = example.gauges.foreigner!!
    val foreignerShare = formatNetShare(foreigner.netShare!!)
    val institution = example.gauges.institution!!

    SubScreen("안내", onBack, modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("2026년 12월 23일 삼성전자", style = MaterialTheme.typography.titleMedium)
            Quiet("장이 끝난 뒤의 실제 값으로 고정한 예시입니다. 지금 시세가 아닙니다.")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(SUMMARY_GAP), verticalAlignment = Alignment.CenterVertically) {
            CardContent(
                stock = example.stock,
                item = null,
                itemFresh = false,
                quote = example.quote,
                live = true,
                market = Feed(MarketStatus("거래 시간 외", MarketPhase.CLOSED), fresh = true),
                gauges = example.gauges,
                fresh = true,
                view = CardView(),
                status = {},
                modifier = Modifier.width(CARD_WIDTH).height(CARD_HEIGHT),
            )
            Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Reading("가격 20일  ${price[0]}", "최근 한 달과 비교하면 중간쯤입니다.")
                Reading("가격 60일  ${price[2]}", "석 달로 넓혀 보면 낮은 편입니다.")
                Reading("거래량 20일  ${example.gauges.volume.scores[0]!!.level}", "평소만큼 거래됐습니다.")
                Reading("외국인  $foreignerShare", "판 것보다 산 것이 많습니다. 20일 숫자가 ${foreigner.scores[0]!!.level}이라 평소보다 많이 산 편입니다.")
                Reading("기관 60일  ${institution.scores[2]!!.level}", "석 달 가운데 많이 산 편이라 빨강 구간입니다.")
            }
        }

        Section("1. 카드 읽는 법") {
            Term("바늘", "지금 값이 최근 거래일들 가운데 어디쯤인지 가리킵니다. 왼쪽 끝은 최저, 가운데는 중간, 오른쪽 끝은 최고입니다.")
            Term("색", "가운데 회색은 평소 범위, 파랑은 낮은 쪽, 빨강은 높은 쪽입니다. 바깥으로 갈수록 진하고, 바늘이 있는 구간만 밝습니다. 구간은 아래처럼 큰 숫자로 나눕니다.")
            Zones()
            Term("큰 숫자", "바늘의 위치입니다. 0은 지난 어느 날보다도 낮고, 50은 중간, 100은 어느 날보다도 높습니다. 80이면 지난 거래일의 약 80%보다 높다는 뜻입니다.")
            Term("작은 숫자", "z라고 합니다. 평균에서 얼마나 크게 벗어났는지이며 5번에서 설명합니다.")
            Term("20·40·60일", "비교하는 거래일 수입니다. 장이 열린 날만 세므로 약 한 달, 두 달, 석 달입니다. 비교하는 날에 오늘은 넣지 않습니다.")
            Term("기간마다 다름", "같은 가격도 20일로는 ${price[0]}, 60일로는 ${price[2]}입니다. 한 달 사이에는 중간이지만 석 달 사이에는 낮다는 뜻입니다.")
            Term("고르기", "카드 화면 위쪽의 “표시”에서 보일 기간과 항목을 고릅니다. 120일(약 반년)과 240일(약 1년)도 있으며 처음에는 꺼져 있습니다. 기간이나 항목을 모두 끄면 계기판 없이 가격과 손익만 보입니다.")
            Term("종목 추가", "카드 화면 위쪽의 “추가”에서 찾아 관심 종목에 넣습니다. “추가됨”을 누르면 빠집니다.")
            Term("순서 바꾸기", "카드를 길게 누른 뒤 끌어서 옮깁니다. 상세 화면의 목록 순서는 바뀌지 않습니다.")
        }
        Section("2. 가격") {
            Term("비교 대상", "지금 가격을 지난 거래일들의 종가와 비교합니다. 체결될 때마다 바늘이 움직입니다.")
            Term("주의", "최근 가격보다 낮다는 것이지, 회사의 가치에 비해 싸다는 뜻이 아닙니다.")
        }
        Section("3. 거래량") {
            Term("누구의 것", "개인, 외국인, 기관 등 모든 투자자를 합친 수량입니다. 10주를 한 사람이 팔고 다른 사람이 사면 거래량은 20주가 아니라 10주입니다.")
            Term("방향", "없습니다. 거래가 많았는지만 알 수 있고, 오르는지 내리는지는 알 수 없습니다.")
            Term("장중", "거래량은 하루 동안 계속 쌓입니다. 덜 쌓인 값을 하루치와 비교하면 늘 낮게 나오므로, 바늘은 마지막으로 끝난 거래일을 가리키고 제목에 그 날짜가 붙습니다.")
            Term("오늘 거래량", "장중에는 “오늘 거래량 20일 평균의 n%”를 따로 보입니다. 지금까지 쌓인 양이 평소 하루치의 몇\u00A0%인지입니다.")
        }
        Section("4. 외국인·기관") {
            Term("외국인", "금융당국에 등록하고 투자하는 외국인입니다.")
            Term("기관", "증권사, 보험사, 자산운용사, 사모펀드, 은행, 연기금 등입니다.")
            Term("순매수", "산 수량에서 판 수량을 뺀 것입니다. 산 수량이 많으면 +, 판 수량이 많으면 -입니다.")
            Term("순매수 비율", "순매수를 그날 거래량으로 나눈 값입니다. 제목 바로 아래에 있습니다.")
            Calculation()
            Term("비율과 계기판", "비율의 부호는 실제로 샀는지 팔았는지를, 계기판은 그 비율이 평소보다 높은지 낮은지를 보여 줍니다.")
            Term("샀지만 파랑", "예를 들어 평소 +5%씩 사던 외국인이 오늘 +1%만 샀다면, 산 것은 맞지만 평소보다 적으므로 바늘은 파랑 쪽에 있습니다.")
            Term("장중", "거래량은 늘기만 하지만, 순매수는 사고파는 데 따라 오르내리고 부호가 바뀌기도 합니다.")
            Term("미국 종목", "투자자별 자료가 없어 가격과 거래량만 보입니다.")
        }
        Section("5. 0~100 숫자와 z의 차이") {
            Term("0~100 숫자", "지난 거래일 가운데 어디쯤인지만 알려 주고, 얼마나 차이 나는지는 알려 주지 않습니다.")
            Term("z", "평소의 들쭉날쭉한 정도에 비해 평균에서 몇 배 벗어났는지입니다. 0이면 평균과 같고, +면 평균보다 높고, -면 낮습니다.")
            Term("z의 범위", "정해진 끝은 없습니다. 대부분 -3과 +3 사이에 있고, 그보다 크면 드문 일입니다.")
            Term("함께 보기", "예를 들어 똑같이 100이라도 z가 +2.0이면 조금, +10.0이면 훨씬 크게 튄 것입니다.")
        }
        Section("6. 표시") {
            Term("장 상태의 점", "채운 초록은 정규장, 초록 테두리는 정규장 앞뒤의 거래 시간, 회색은 거래 시간 외나 휴장입니다.")
            Term("잠정", "장중에 임시로 집계한 값입니다. 그날 저녁에 확정되면서 달라질 수 있습니다.")
            Term("12/22 같은 날짜", "오늘 값이 아니라 그 날짜의 값입니다.")
            Term("흐린 값", "갱신이 멈춰 지금 값이 아닐 수 있습니다.")
            Term("–", "비교할 날짜가 모자라거나 값이 없습니다.")
            Term("노랑 글자", "연결이 끊겼거나 값을 받지 못했다는 알림입니다.")
        }
        Section("7. 그 밖의 수치") {
            Term(
                "등락률",
                "바로 전 거래일의 종가와 비교합니다. 이날은 ${formatPrice(example.previousClose, Country.KR)}에서 " +
                    "${formatPrice(example.quote.price, Country.KR)}이 되어 ${formatRate(example.quote.changeRate!!)}입니다.",
            )
            Term("손익·총손익", "수수료와 세금을 뺀 값입니다.")
            Term("평가금액·오늘 손익", "수수료와 세금을 빼기 전 값입니다.")
            Term("시·고·저·종", "차트의 봉 하나 동안 처음 가격, 가장 높은 가격, 가장 낮은 가격, 마지막 가격입니다.")
        }
        HorizontalDivider()
        Text("모든 계기판은 과거와 비교한 위치일 뿐, 앞으로 오르거나 내린다는 신호가 아닙니다.")
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    HorizontalDivider()
    Column(Modifier.widthIn(max = TERM_WIDTH + TEXT_WIDTH), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@Composable
private fun Term(term: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Quiet(term, Modifier.width(TERM_WIDTH))
        Text(text, Modifier.weight(1f))
    }
}

@Composable
private fun Reading(value: String, meaning: String) {
    Column {
        Text(value)
        Quiet(meaning)
    }
}

@Composable
private fun Quiet(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** 구간마다 바늘이 그 가운데를 가리키는 계기판. */
@Composable
private fun Zones() {
    Row(Modifier.fillMaxWidth()) {
        for (zone in GAUGE_ZONES) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                val levels = (0..100).filter { gaugeZone(it) == zone }
                Dial((zone.from + zone.to) / 200.0, zone, Modifier.fillMaxWidth().height(40.dp))
                Label("${levels.first()}~${levels.last()}")
            }
        }
    }
}

/** 외국인 순매수 비율이 나오는 과정. */
@Composable
private fun Calculation() {
    val example = GuideExample
    val shares = { value: BigDecimal -> formatVolume(value) + "주" }
    Term(
        "계산 예시",
        "이날 외국인은 ${shares(example.foreignerBuy)}를 사고 ${shares(example.foreignerSell)}를 팔았습니다.\n" +
            "순매수: ${formatVolume(example.foreignerBuy)} - ${formatVolume(example.foreignerSell)} = " +
            "${signed(example.foreignerNet, ::formatVolume)}주\n" +
            "비율: ${formatVolume(example.foreignerNet)} ÷ 그날 거래량 ${formatVolume(example.volume)} = " +
            formatNetShare(example.gauges.foreigner!!.netShare!!) +
            "\n여기서 거래량은 모든 투자자가 산 수량을 더한 것이라 차트의 거래량과 조금 다를 수 있습니다.",
    )
}
