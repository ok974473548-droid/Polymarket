package com.kontur.market

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.tradingview.lightweightcharts.api.chart.models.color.surface.SolidColor
import com.tradingview.lightweightcharts.api.chart.models.color.toIntColor
import com.tradingview.lightweightcharts.api.interfaces.SeriesApi
import com.tradingview.lightweightcharts.api.options.models.CandlestickSeriesOptions
import com.tradingview.lightweightcharts.api.options.models.ChartOptions
import com.tradingview.lightweightcharts.api.options.models.CrosshairLineOptions
import com.tradingview.lightweightcharts.api.options.models.CrosshairOptions
import com.tradingview.lightweightcharts.api.options.models.GridLineOptions
import com.tradingview.lightweightcharts.api.options.models.GridOptions
import com.tradingview.lightweightcharts.api.options.models.HandleScrollOptions
import com.tradingview.lightweightcharts.api.options.models.LayoutOptions
import com.tradingview.lightweightcharts.api.options.models.LocalizationOptions
import com.tradingview.lightweightcharts.api.options.models.PriceLineOptions
import com.tradingview.lightweightcharts.api.options.models.PriceScaleOptions
import com.tradingview.lightweightcharts.api.options.models.TimeScaleOptions
import com.tradingview.lightweightcharts.api.series.common.PriceLine
import com.tradingview.lightweightcharts.api.series.enums.CrosshairMode
import com.tradingview.lightweightcharts.api.series.enums.LineStyle
import com.tradingview.lightweightcharts.api.series.enums.LineWidth
import com.tradingview.lightweightcharts.api.series.models.CandlestickData
import com.tradingview.lightweightcharts.api.series.models.PriceFormat
import com.tradingview.lightweightcharts.api.series.models.Time
import com.tradingview.lightweightcharts.view.ChartsView
import java.time.Instant
import java.time.ZoneId
import kotlin.math.pow

/**
 * 3.21: the candles of a round on TradingView Lightweight Charts — two fingers zoom, one finger looks back along
 * the round, a press shows the crosshair with the bar's prices; the dashed «Цель» line is the start price.
 * The chart lives in a WebView: screenshots, and a phone whose WebView cannot run it, get [fallback] (our canvas).
 */
@Composable
internal fun RoundCandlesChart(
    points: List<Pair<Long, Double>>, target: Double?, start: Long, end: Long, now: Double, finished: Boolean,
    fallback: @Composable () -> Unit,
) {
    var failed by remember { mutableStateOf(false) }
    if (failed || LocalStill.current || LocalInspectionMode.current) {
        fallback()
        return
    }
    val from = (points.firstOrNull()?.first ?: start).coerceIn(start, maxOf(start, end))
    val to = if (finished) end else maxOf(from + 60, now.toLong() + 1)
    val bucket = roundCandleSize(from, to)
    val bars = remember(points, from, to, bucket) { roundCandles(points, from, to, bucket) }
    val holder = remember { RoundCandleHolder() }
    AndroidView(
        factory = { context ->
            ChartsView(context).also { view ->
                // An error inside the chart (old WebView, broken bridge) brings back our own chart instead of a crash
                view.setOnErrorListener { failed = true }
                view.subscribeOnChartStateChange { state -> if (state is ChartsView.State.Error) failed = true }
                holder.attach(view)
            }
        },
        modifier = Modifier.fillMaxWidth().height(300.dp).handlesOwnPull()
            .semantics { contentDescription = "Свечной график раунда" },
        update = { holder.show(bars, target, bucket) },
        onRelease = { holder.release() },
    )
}

/** Seconds to add so that the chart (which shows UTC) prints the phone's own clock. */
private fun zoneShift(seconds: Long): Long = ZoneId.systemDefault().rules.getOffset(Instant.ofEpochSecond(seconds)).totalSeconds.toLong()

private fun Color.lw() = toArgb().toIntColor()

/** The chart's state kept between recompositions: the series arrives asynchronously, bars are pushed when it does. */
private class RoundCandleHolder {
    private var view: ChartsView? = null
    private var series: SeriesApi? = null
    private var pending: Triple<List<RoundCandle>, Double?, Int>? = null
    private var shownFirst: Long? = null
    private var shownCount = 0
    private var shownBucket = 0
    private var digits = -1
    private var targetLine: PriceLine? = null
    private var shownTarget: Double? = null

    fun attach(chart: ChartsView) {
        view = chart
        chart.api.applyOptions(ChartOptions(
            layout = LayoutOptions(background = SolidColor(Nb.card.lw()), textColor = Nb.muted.lw(), fontSize = 11),
            grid = GridOptions(
                vertLines = GridLineOptions(color = Nb.line.lw(), visible = false),
                horzLines = GridLineOptions(color = Color(0x1F1C1726).lw(), style = LineStyle.SOLID),
            ),
            rightPriceScale = PriceScaleOptions(borderVisible = false),
            timeScale = TimeScaleOptions(timeVisible = true, secondsVisible = true, borderVisible = false, rightOffset = 2f),
            crosshair = CrosshairOptions(
                mode = CrosshairMode.MAGNET_OHLC,
                vertLine = CrosshairLineOptions(color = Nb.muted.lw(), labelBackgroundColor = Nb.text2.lw()),
                horzLine = CrosshairLineOptions(color = Nb.muted.lw(), labelBackgroundColor = Nb.text2.lw()),
            ),
            // a vertical drag scrolls the page, not the price axis
            handleScroll = HandleScrollOptions(vertTouchDrag = false),
            localization = LocalizationOptions(locale = "ru-RU"),
        ))
        chart.api.addCandlestickSeries(CandlestickSeriesOptions(
            upColor = roundUp.lw(), downColor = roundDown.lw(),
            borderVisible = false, wickUpColor = roundUp.lw(), wickDownColor = roundDown.lw(),
            priceLineColor = roundOrange.lw(), priceLineStyle = LineStyle.DASHED,
        )) { created ->
            series = created
            pending?.let { (bars, target, bucket) -> show(bars, target, bucket) }
        }
    }

    fun show(bars: List<RoundCandle>, target: Double?, bucket: Int) {
        val s = series ?: run { pending = Triple(bars, target, bucket); return }
        pending = null
        val precision = coinDigits(bars.lastOrNull()?.close ?: target ?: 0.0)
        if (precision != digits) {
            digits = precision
            s.applyOptions(CandlestickSeriesOptions(priceFormat = PriceFormat(
                type = PriceFormat.Type.PRICE, precision = precision, minMove = 10.0.pow(-precision).toFloat())))
        }
        val data = bars.map {
            CandlestickData(Time.Utc(it.time + zoneShift(it.time)), it.open.toFloat(), it.high.toFloat(), it.low.toFloat(), it.close.toFloat())
        }
        val first = bars.firstOrNull()?.time
        // A live round grows by its last bar: only that bar (and the one before it, when a new bar has begun) is sent
        if (data.isNotEmpty() && shownCount > 0 && first == shownFirst && bucket == shownBucket && data.size in shownCount..shownCount + 1) {
            if (data.size == shownCount + 1 && data.size >= 2) s.update(data[data.size - 2])
            s.update(data.last())
        } else {
            s.setData(data)
            view?.api?.timeScale?.fitContent()
        }
        shownFirst = first
        shownCount = data.size
        shownBucket = bucket
        if (target != shownTarget) {
            targetLine?.let { s.removePriceLine(it) }
            targetLine = target?.let {
                s.createPriceLine(PriceLineOptions(
                    price = it.toFloat(), color = Nb.muted.lw(), lineWidth = LineWidth.ONE, lineStyle = LineStyle.DASHED,
                    axisLabelVisible = true, title = "Цель",
                ))
            }
            shownTarget = target
        }
    }

    fun release() {
        view?.setOnErrorListener(null)
        series = null
        view = null
    }
}
