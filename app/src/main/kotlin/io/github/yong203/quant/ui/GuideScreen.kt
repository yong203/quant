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
import io.github.yong203.quant.monitor.DEFAULT_MEASURES
import io.github.yong203.quant.monitor.DEFAULT_PERIODS
import io.github.yong203.quant.monitor.Feed
import io.github.yong203.quant.monitor.Gauge
import io.github.yong203.quant.monitor.Gauges
import io.github.yong203.quant.monitor.MarketPhase
import io.github.yong203.quant.monitor.MarketStatus
import io.github.yong203.quant.monitor.Measure
import io.github.yong203.quant.monitor.Quote
import io.github.yong203.quant.monitor.Score
import io.github.yong203.quant.monitor.Stock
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
    val high = BigDecimal(185_700)
    val low = BigDecimal(178_400)

    val stock = Stock("005930", "삼성전자", Country.KR)
    val quote = Quote(price, previousClose, realtime = true, time = day.atTime(20, 0).atZone(Country.KR.zone).toInstant(), day)

    /** 신용잔고는 다음 거래일 새벽에 나오므로 이날 보이던 마지막 값이다. */
    val creditDay: LocalDate = day.minusDays(1)
    private val all = mapOf(
        Measure.PRICE to Gauge(scores(Triple(10, 9, -0.0242), Triple(12, 27, -0.6254), Triple(12, 47, -0.8794))),
        Measure.CHANGE to Gauge(
            scores(Triple(14, 6, 0.7), Triple(29, 11, 0.7), Triple(45, 15, 0.8)),
            value = quote.changeRate!!.toDouble(),
        ),
        Measure.RANGE to Gauge(
            scores(Triple(7, 13, -0.5), Triple(12, 28, -0.7), Triple(17, 43, -0.7)),
            value = (high - low).toDouble() / previousClose.toDouble(),
        ),
        Measure.VOLUME to Gauge(scores(Triple(10, 10, -0.1323), Triple(18, 22, -0.2915), Triple(27, 33, -0.2533))),
        Measure.INDIVIDUAL to Gauge(scores(Triple(3, 17, -1.0), Triple(8, 32, -1.0), Triple(11, 49, -1.1)), value = share(-2_600_375)),
        Measure.FOREIGNER to Gauge(
            scores(Triple(16, 4, 0.7830), Triple(32, 8, 0.7731), Triple(48, 12, 0.8653)),
            value = foreignerNet.toDouble() / volume.toDouble(),
            sums = listOf(-14_400_932L, -35_072_915L, -56_223_298L).map(::BigDecimal),
        ),
        Measure.INSTITUTION to Gauge(
            scores(Triple(15, 5, 0.6123), Triple(31, 9, 0.7613), Triple(49, 11, 0.8669)),
            value = share(1_371_681),
        ),
        Measure.PENSION to Gauge(scores(Triple(0, 20, -2.9), Triple(0, 40, -2.4), Triple(0, 60, -2.5)), value = share(-638_778)),
        Measure.FOREIGN_HOLDING to Gauge(scores(Triple(1, 19, -1.6), Triple(1, 39, -2.2), Triple(1, 59, -2.1)), value = 0.4556),
        Measure.PROGRAM to Gauge(scores(Triple(17, 3, 0.8), Triple(35, 5, 1.1), Triple(55, 5, 1.3)), value = share(2_009_574)),
        Measure.SHORT_SELLING to Gauge(scores(Triple(14, 6, 0.3), Triple(21, 19, -0.1), Triple(28, 32, -0.3)), value = 0.02087),
        Measure.CREDIT to Gauge(
            scores(Triple(16, 0, 1.6), Triple(25, 10, 0.3), Triple(25, 30, -0.4)),
            asOf = creditDay,
            value = 0.003,
        ),
    )
    val gauges = Gauges(all.filterKeys { it in DEFAULT_MEASURES }, volumeRate = null)

    fun levels(measure: Measure) = all.getValue(measure).scores.filterNotNull().map { it.level }

    fun value(measure: Measure) = formatValue(measure, all.getValue(measure).value!!)

    /** [DEFAULT_PERIODS] 순서의 기간 합계. */
    fun sums(measure: Measure) = all.getValue(measure).sums.map(::formatSum)

    /** 값과 가장 짧은 기간의 숫자. */
    fun reading(measure: Measure) = "${value(measure)}(20일 숫자 ${levels(measure)[0]})"

    private fun share(net: Long) = net / volume.toDouble()

    /** [DEFAULT_PERIODS]마다 더 낮은 날 수, 더 높은 날 수, z. */
    private fun scores(vararg counts: Triple<Int, Int, Double>): List<Score> =
        DEFAULT_PERIODS.zip(counts) { period, (lower, higher, z) -> score(lower, higher, period, z) }
}

/** 카드와 상세 화면의 수치를 설명하는 안내서. */
@Composable
fun GuideScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val example = GuideExample
    val price = example.levels(Measure.PRICE)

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
                isFresh = { true },
                hasFailed = { false },
                view = CardView(),
                columns = DEFAULT_MEASURES,
                status = {},
                modifier = Modifier.width(CARD_WIDTH).height(CARD_HEIGHT),
            )
            Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Reading("가격 20일  ${price[0]}", "최근 한 달과 비교하면 중간쯤입니다.")
                Reading("가격 60일  ${price[2]}", "석 달로 넓혀 보면 낮은 편입니다.")
                Reading("거래량 20일  ${example.levels(Measure.VOLUME)[0]}", "평소만큼 거래됐습니다.")
                Reading("외국인  ${example.value(Measure.FOREIGNER)}", "판 것보다 산 것이 많습니다. 20일 숫자가 ${example.levels(Measure.FOREIGNER)[0]}이라 평소보다 많이 산 편입니다.")
                Reading("기관 60일  ${example.levels(Measure.INSTITUTION)[2]}", "석 달 가운데 많이 산 편이라 빨강 구간입니다.")
            }
        }

        Section("1. 카드 읽는 법") {
            Term("바늘", "지금 값이 최근 거래일들 가운데 어디쯤인지 가리킵니다. 왼쪽 끝은 최저, 가운데는 중간, 오른쪽 끝은 최고입니다.")
            Term("색", "가운데 회색은 평소 범위, 파랑은 낮은 쪽, 빨강은 높은 쪽입니다. 바깥으로 갈수록 진하고, 바늘이 있는 구간만 밝습니다. 빨강은 좋다는 뜻이 아니라 평소보다 높다는 뜻입니다. 구간은 아래처럼 큰 숫자로 나눕니다.")
            Zones()
            Term("큰 숫자", "바늘의 위치입니다. 0은 지난 어느 날보다도 낮고, 50은 중간, 100은 어느 날보다도 높습니다. 80이면 지난 거래일의 약 80%보다 높다는 뜻입니다.")
            Term("작은 숫자", "z라고 합니다. 평균에서 얼마나 크게 벗어났는지이며 6번에서 설명합니다.")
            Term("20·40·60일", "비교하는 거래일 수입니다. 장이 열린 날만 세므로 약 한 달, 두 달, 석 달입니다. 비교하는 날에 오늘은 넣지 않습니다.")
            Term("기간마다 다름", "같은 가격도 20일로는 ${price[0]}, 60일로는 ${price[2]}입니다. 한 달 사이에는 중간이지만 석 달 사이에는 낮다는 뜻입니다.")
            Term("고르기", "카드 화면 위쪽의 “표시”에서 보일 기간과 항목을 고릅니다. 120일(약 반년)과 240일(약 1년)도 있으며 처음에는 꺼져 있습니다. 항목이 5개부터는 한 줄에 카드 2장, 7개부터는 1장을 놓습니다. 기간이나 항목을 모두 끄면 계기판 없이 가격과 손익만 보입니다.")
            Term("관심 종목", "화면 위쪽의 “종목”에서 찾아 “추가”를 누릅니다. 이미 추가한 종목은 바탕이 어둡고 “✓ 추가됨”으로 보이며 눌러도 빠지지 않습니다. 삭제는 검색어를 지운 목록에서 “삭제”를 누르고 한 번 더 확인합니다. 보유 중인 종목은 관심에서 삭제해도 목록에 남습니다.")
            Term("카드 종목", "카드 화면에는 “종목”에서 “카드”를 켠 종목만 나옵니다. 보유 종목도 마찬가지이고, 새로 사거나 추가한 종목은 꺼져 있습니다. 시세와 상세 화면에는 켜고 끄는 것과 상관없이 모두 나옵니다. 껐다가 다시 켜면 원래 자리로 돌아옵니다.")
            Term("순서 바꾸기", "카드를 길게 누른 뒤 끌거나, “종목”에서 줄 왼쪽의 손잡이를 끕니다. 시세 화면만 이 순서 대신 등락률이 높은 것부터 놓습니다.")
        }
        Section("2. 가격·등락률·변동폭") {
            Term("가격", "지금 가격을 지난 거래일들의 종가와 비교합니다. 체결될 때마다 바늘이 움직입니다. 최근 가격보다 낮다는 것이지, 회사의 가치에 비해 싸다는 뜻이 아닙니다.")
            Term(
                "등락률",
                "바로 전 거래일의 종가보다 얼마나 오르내렸는지입니다. 0은 가장 많이 내린 쪽, 100은 가장 많이 오른 쪽입니다. " +
                    "이날은 ${formatPrice(example.previousClose, Country.KR)}에서 ${formatPrice(example.quote.price, Country.KR)}이 되어 " +
                    "${example.reading(Measure.CHANGE)}입니다.",
            )
            Term(
                "변동폭",
                "하루 중 가장 높은 가격과 낮은 가격의 차이를 전 거래일 종가로 나눈 값입니다. 높으면 가격이 평소보다 크게 출렁였고, 낮으면 잔잔했습니다. 방향은 알 수 없습니다. " +
                    "이날은 (${formatVolume(example.high)} - ${formatVolume(example.low)}) ÷ ${formatVolume(example.previousClose)} = " +
                    "${example.reading(Measure.RANGE)}입니다. 장중에는 커지기만 하므로 제목 아래에 “장중”이 붙습니다.",
            )
        }
        Section("3. 거래량") {
            Term("누구의 것", "개인, 외국인, 기관 등 모든 투자자를 합친 수량입니다. 10주를 한 사람이 팔고 다른 사람이 사면 거래량은 20주가 아니라 10주입니다.")
            Term("방향", "없습니다. 거래가 많았는지만 알 수 있고, 오르는지 내리는지는 알 수 없습니다.")
            Term("장중", "거래량은 하루 동안 계속 쌓입니다. 덜 쌓인 값을 하루치와 비교하면 늘 낮게 나오므로, 바늘은 마지막으로 끝난 거래일을 가리키고 제목 아래에 그 날짜가 붙습니다.")
            Term("오늘 거래량", "장중에는 “오늘 거래량 20일 평균의 n%”를 따로 보입니다. 지금까지 쌓인 양이 평소 하루치의 몇\u00A0%인지입니다.")
        }
        Section("4. 투자자") {
            Term("개인", "개인 투자자입니다. 이날은 ${example.reading(Measure.INDIVIDUAL)}로, 산 것보다 판 것이 많고 평소보다도 많이 판 편입니다.")
            Term("외국인", "금융당국에 등록하고 투자하는 외국인입니다.")
            Term("기관", "증권사, 보험사, 자산운용사, 사모펀드, 은행, 연기금 등입니다.")
            Term(
                "연기금",
                "국민연금처럼 연금이나 기금을 맡아 굴리는 곳이며, 기관에 들어 있습니다. 높으면 평소보다 많이 샀거나 덜 팔았고, 낮으면 그 반대입니다. " +
                    "이날은 ${example.reading(Measure.PENSION)}로, 최근 20거래일의 어느 날보다도 판 쪽으로 기울었습니다.",
            )
            Term("순매수", "산 수량에서 판 수량을 뺀 것입니다. 산 수량이 많으면 +, 판 수량이 많으면 -입니다.")
            Term("순매수 비율", "순매수를 그날 거래량으로 나눈 값입니다. 제목 바로 아래에 있습니다.")
            Calculation()
            Term("비율과 계기판", "비율의 부호는 실제로 샀는지 팔았는지를, 계기판은 그 비율이 평소보다 높은지 낮은지를 보여 줍니다.")
            Term("샀지만 파랑", "예를 들어 평소 +5%씩 사던 외국인이 오늘 +1%만 샀다면, 산 것은 맞지만 평소보다 적으므로 바늘은 파랑 쪽에 있습니다.")
            Term(
                "기간 합계",
                "“표시”에서 “기간 합계”를 켜면 개인, 외국인, 기관, 연기금, 프로그램의 z 아래에 붙습니다. 20일 줄은 최근 20거래일, 60일 줄은 60거래일의 순매수를 모두 더한 주식 수입니다. +면 그동안 산 것이, -면 판 것이 더 많습니다.",
            )
            Term(
                "세 숫자의 차이",
                "하루 값은 “그날 샀나, 팔았나”, 0~100은 “평소보다 많이 샀나”, 기간 합계는 “그동안 모두 합쳐 샀나, 팔았나”에 답합니다. " +
                    "이날 외국인은 하루에 ${formatVolume(example.foreignerNet)}주를 더 샀고 20일 숫자도 ${example.levels(Measure.FOREIGNER)[0]}이라 평소보다 많이 산 편입니다. " +
                    "하지만 20일 줄은 “${example.sums(Measure.FOREIGNER)[0]}”, 60일 줄은 “${example.sums(Measure.FOREIGNER)[2]}”입니다. 이날은 샀어도 그동안은 판 것이 훨씬 많았습니다.",
            )
            Term("합계는 양", "산 날이 며칠인지가 아니라 주식 수를 더한 것입니다. 19일 동안 조금씩 샀어도 하루에 크게 팔면 -가 될 수 있습니다.")
            Term("합계의 기간", "거래일마다 새 날이 들어오고 가장 오래된 날이 빠지며 하루씩 밀립니다. 그래서 새로 사거나 팔지 않아도 합계가 달라질 수 있습니다. 장중에는 오늘을 넣지 않고 전 거래일까지 더하며, 오늘 값은 확정된 뒤에 들어갑니다.")
            Term("합계가 –", "기간 안에 값이 없는 날이 있거나 날짜가 모자랄 때입니다. 액면분할이나 병합이 있던 기간도 앞뒤 한 주의 크기가 달라 더하지 않습니다.")
            Term(
                "외국인 보유율",
                "회사가 발행한 주식 가운데 외국인이 가진 비율입니다. 순매수가 하루의 움직임이라면 보유율은 쌓인 결과입니다. 높으면 평소보다 많이, 낮으면 적게 들고 있습니다. " +
                    "이날은 ${example.reading(Measure.FOREIGN_HOLDING)}로, 최근 한 달 가운데 적은 편입니다.",
            )
            Term("나오는 때", "외국인과 기관은 장중에 잠정치가 나오고 그날 저녁에 확정됩니다. 개인, 연기금, 외국인 보유율은 저녁에 나오며, 그 전에는 마지막으로 나온 날의 값과 날짜를 보입니다.")
            Term("장중", "거래량은 늘기만 하지만, 순매수는 사고파는 데 따라 오르내리고 부호가 바뀌기도 합니다.")
            Term("미국 종목", "국내 종목에만 있는 자료라 가격, 등락률, 변동폭, 거래량만 보입니다. 5번의 항목도 마찬가지입니다.")
        }
        Section("5. 프로그램·공매도·신용잔고") {
            Term(
                "프로그램",
                "컴퓨터로 여러 종목을 한꺼번에 사고파는 주문입니다. 주로 외국인과 기관이 씁니다. 산 수량에서 판 수량을 빼고 그날 거래량으로 나눕니다. " +
                    "높으면 평소보다 많이 샀거나 덜 팔았고, 낮으면 그 반대입니다. 이날은 ${example.reading(Measure.PROGRAM)}입니다. " +
                    "장중에 바뀌며 장이 끝나기 전까지 “잠정”이 붙습니다.",
            )
            Term("프로그램 비율", "프로그램은 한국거래소(KRX) 거래만 세지만 거래량은 넥스트레이드(NXT)까지 합친 것이라, 비율이 실제보다 작게 나옵니다. 모든 날을 같은 방식으로 계산하므로 평소와 비교할 수는 있습니다.")
            Term(
                "공매도",
                "주식을 빌려서 먼저 팔고 나중에 사서 갚는 거래입니다. 가격이 내려야 이익이 납니다. 그날 거래량 가운데 공매도의 비율을 보입니다. " +
                    "빨강은 평소보다 많이 빌려 팔았다는 뜻이고, 파랑은 적게 빌려 팔았다는 뜻입니다. " +
                    "이날은 ${example.reading(Measure.SHORT_SELLING)}입니다. 그날 저녁에 나옵니다.",
            )
            Term(
                "신용잔고",
                "증권사에서 돈을 빌려 산 뒤 아직 갚지 않은 주식이, 회사가 발행한 주식 가운데 차지하는 비율입니다. " +
                    "높으면 평소보다 빚으로 산 주식이 많이 쌓였고, 낮으면 줄었습니다. 다음 거래일 새벽에 나오므로, 장중에는 전 거래일이나 그 이전의 값과 날짜를 보입니다. " +
                    "이날 볼 수 있던 마지막 값은 ${example.creditDay.monthValue}/${example.creditDay.dayOfMonth}의 " +
                    "${example.reading(Measure.CREDIT)}입니다.",
            )
        }
        Section("6. 0~100 숫자와 z의 차이") {
            Term("0~100 숫자", "지난 거래일 가운데 어디쯤인지만 알려 주고, 얼마나 차이 나는지는 알려 주지 않습니다.")
            Term("z", "평소의 들쭉날쭉한 정도에 비해 평균에서 몇 배 벗어났는지입니다. 0이면 평균과 같고, +면 평균보다 높고, -면 낮습니다.")
            Term("z의 범위", "정해진 끝은 없습니다. 대부분 -3과 +3 사이에 있고, 그보다 크면 드문 일입니다.")
            Term("함께 보기", "예를 들어 똑같이 100이라도 z가 +2.0이면 조금, +10.0이면 훨씬 크게 튄 것입니다.")
        }
        Section("7. 표시") {
            Term("시세 화면", "종목마다 장 상태, 현재가, 등락률, 그날의 가격 차트만 모아 보입니다. 카드 화면의 “표시”나 카드에 볼 종목의 선택과는 상관없습니다. 종목이 적을수록 크게 보입니다.")
            Term("시세의 순서", "등락률이 높은 종목이 왼쪽 위에 오고, 오른쪽으로 갈수록, 아래로 갈수록 낮아집니다. 국내와 미국을 함께 놓습니다. 숫자는 바로 바뀌지만 자리는 5초마다 바꾸고, 화면을 만지는 동안에는 바꾸지 않습니다.")
            Term("시세의 차트", "그 거래일의 첫 체결부터 지금까지의 가격입니다. 장전과 장후 거래도 들어 있습니다. 점선은 등락률의 기준인 전 거래일 종가이고, 오른쪽 끝의 점은 현재가입니다. 종가가 그날 움직임에서 멀면 점선을 위나 아래 가장자리에 붙이므로, 얼마나 올랐는지는 등락률로 보세요. 거의 움직이지 않은 날은 선도 작게 움직입니다. 장이 끝났거나 쉬는 날이면 마지막 거래일의 차트입니다.")
            Term("잠금", "화면 위쪽의 “잠금”을 누르면 시세는 계속 바뀌지만 터치와 뒤로 가기가 듣지 않고 시스템 단추도 숨습니다. “잠김”을 1초 동안 누르고 있으면 풀립니다. 가장자리를 쓸면 시스템 단추가 잠깐 나와 앱을 벗어날 수는 있습니다.")
            Term("장 상태의 점", "채운 초록은 정규장, 초록 테두리는 정규장 앞뒤의 거래 시간, 회색은 거래 시간 외나 휴장입니다.")
            Term("잠정", "장중에 임시로 집계한 값입니다. 그날 저녁에 확정되면서 달라질 수 있습니다.")
            Term("장중", "오늘 지금까지의 값이며 장이 끝날 때까지 더 커질 수 있습니다.")
            Term("12/22 같은 날짜", "오늘 값이 아니라 그 날짜의 값입니다.")
            Term("흐린 값", "갱신이 멈춰 지금 값이 아닐 수 있습니다.")
            Term("–", "비교할 날짜가 모자라거나 값이 없습니다.")
            Term("노랑 글자", "연결이 끊겼거나 값을 받지 못했다는 알림입니다. 일부 항목만 받지 못하면 그 제목이 노랑입니다.")
        }
        Section("8. 그 밖의 수치") {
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
            example.value(Measure.FOREIGNER) +
            "\n여기서 거래량은 모든 투자자가 산 수량을 더한 것이라 차트의 거래량과 조금 다를 수 있습니다.",
    )
}
