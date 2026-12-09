package com.kontur.market

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.Zoom
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberAxisLabelComponent
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModel
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.LineCartesianLayerModel
import com.patrykandpatrick.vico.compose.cartesian.data.lineModel
import com.patrykandpatrick.vico.compose.cartesian.layer.CartesianLayerPadding
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarkerController
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarkerVisibilityListener
import com.patrykandpatrick.vico.compose.cartesian.marker.DefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.Interaction
import com.patrykandpatrick.vico.compose.cartesian.marker.rememberDefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.compose.common.DashedShape
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.Insets
import com.patrykandpatrick.vico.compose.common.LayeredComponent
import com.patrykandpatrick.vico.compose.common.component.ShapeComponent
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import com.patrykandpatrick.vico.compose.common.component.rememberShapeComponent
import com.patrykandpatrick.vico.compose.common.component.rememberTextComponent
import com.patrykandpatrick.vico.compose.common.data.ExtraStore
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

private val plotText = Color(0xFF5F5676)
private val plotGrid = Color(0x541C1726)
private val plotGuide = Color(0xFFAE9CC7)

/**
 * 3.21: how a finger works on a money chart (Vico decides where the marker stands, this decides when).
 * A tap shows the date and amount at that point and hides them on a second tap at the same point;
 * a sideways drag or a long press then a drag move the marker along the line. A press alone shows nothing,
 * so scrolling the page across the chart does not flash a marker; two fingers zoom and keep the marker.
 */
internal class MoneyMarkerController : CartesianMarkerController {
    /** The current gesture moves the marker (set by the chart's own touch filter or by a long press). */
    var scrubbing = false
    /** The x the marker stands at now, null when it is hidden. */
    var shownX: Double? = null

    override val acceptsLongPress: Boolean get() = true

    override fun shouldAcceptInteraction(interaction: Interaction, targets: List<CartesianMarker.Target>): Boolean =
        when (interaction) {
            is Interaction.Tap, is Interaction.LongPress -> true
            is Interaction.Move -> scrubbing
            else -> false
        }

    override fun shouldShowMarker(interaction: Interaction, targets: List<CartesianMarker.Target>): Boolean {
        val x = targets.firstOrNull()?.x
        val show = when (interaction) {
            is Interaction.Tap -> x != null && x != shownX
            is Interaction.LongPress -> { scrubbing = true; x != null }
            else -> x != null
        }
        shownX = if (show) x else null
        return show
    }
}

/** 3.21: the round dot at the end of the line — only the last point gets one. */
private class LastPoint(private val point: LineCartesianLayer.Point, private val lastX: Double) : LineCartesianLayer.PointProvider {
    override fun getPoint(entry: LineCartesianLayerModel.Entry, extraStore: ExtraStore): LineCartesianLayer.Point? =
        point.takeIf { entry.x == lastX }

    override fun getLargestPoint(extraStore: ExtraStore): LineCartesianLayer.Point = point
}

/** 3.21: the step between the money labels on the right — 1, 2 or 5 times a power of ten. */
internal fun moneyTickStep(base: Double): Double {
    val unit = Math.pow(10.0, floor(kotlin.math.log10(base)))
    val multiple = base / unit
    return unit * when {
        multiple <= 1 -> 1.0
        multiple <= 2 -> 2.0
        multiple <= 5 -> 5.0
        else -> 10.0
    }
}

/** 3.21: the money axis and its limits: about three steps, a little air above and below the line. */
internal data class MoneyScale(val bottom: Double, val top: Double, val step: Double)

internal fun moneyScale(values: List<Double>): MoneyScale {
    val low = values.min()
    val high = values.max()
    val span = (high - low).coerceAtLeast(.04)
    val step = moneyTickStep(span / 3)
    return MoneyScale(floor((low - span * .09) / step) * step, ceil((high + span * .08) / step) * step, step)
}

/** 3.21: date labels under the chart — about four of them, whatever the number of points. */
internal fun moneyLabelSpacing(count: Int): Int = max(1, (count - 1) / 3)

/**
 * The value of an account or a trader's result over time (2.0; 3.21 — on Vico). Points stand evenly by index,
 * as before; two fingers zoom a long history (up to three times the comfortable spacing) and one finger then
 * moves it; the marker shows the date and the amount. [initialPoint] opens with the marker on that point
 * (screenshots and links); the first touch drops it. The system «back» hides the marker first.
 */
@Composable
internal fun MoneyHistoryPlot(
    raw: List<Pair<Long, Double>>?, period: String, initialPoint: Int? = null,
    label: String = "Стоимость", empty: String = "История появится после первых сделок",
    height: Dp = 200.dp, tint: Color = Nb.brand,
    description: String = "График стоимости счёта",
) {
    val points = remember(raw) { raw.orEmpty().filter { it.second.isFinite() }.associate { it }.toSortedMap().toList() }
    if (points.isEmpty()) {
        Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
            Text(if (raw == null) "Загрузка графика…" else empty, color = Nb.muted, fontSize = 12.sp)
        }
        return
    }
    val still = calmMotion
    val scale = remember(points) { moneyScale(points.map { it.second }) }
    val lastX = points.lastIndex.toDouble()
    val controller = remember { MoneyMarkerController() }
    var pinned by remember(period, initialPoint) { mutableStateOf(initialPoint?.coerceIn(points.indices)) }
    var shown by remember { mutableStateOf(false) }
    var reset by remember { mutableIntStateOf(0) }
    rememberSiteRevealLayer(pinned != null || shown) {
        pinned = null
        shown = false
        controller.shownX = null
        reset++
    }

    val axisLabel = rememberAxisLabelComponent(style = TextStyle(color = plotText, fontSize = 11.sp))
    val grid = rememberLineComponent(fill = Fill(plotGrid), thickness = 1.dp)
    val endAxis = VerticalAxis.rememberEnd(
        line = null, tick = null, label = axisLabel, guideline = grid,
        valueFormatter = remember { CartesianValueFormatter { _, value, _ -> axisMoney(value) } },
        itemPlacer = remember(scale) { VerticalAxis.ItemPlacer.step({ scale.step }, shiftTopLines = false) },
    )
    val datePattern = when (period) { "1d" -> "HH:mm"; else -> "d MMM" }
    val bottomAxis = HorizontalAxis.rememberBottom(
        line = null, tick = null, label = axisLabel, guideline = null,
        valueFormatter = remember(points, datePattern) {
            CartesianValueFormatter { _, x, _ -> points.getOrNull(x.roundToInt())?.let { pilotDate(it.first, datePattern) } ?: " " }
        },
        itemPlacer = remember(points.size) { HorizontalAxis.ItemPlacer.aligned(spacing = { moneyLabelSpacing(points.size) }) },
    )
    val dot = remember(tint) { LineCartesianLayer.Point(ShapeComponent(Fill(tint), CircleShape), 12.dp) }
    val line = LineCartesianLayer.rememberLine(
        fill = remember(tint) { LineCartesianLayer.LineFill.single(Fill(tint)) },
        stroke = remember { LineCartesianLayer.LineStroke.Continuous(2.dp, StrokeCap.Round) },
        areaFill = remember(tint) {
            LineCartesianLayer.AreaFill.single(Fill(Brush.verticalGradient(listOf(tint.copy(alpha = .25f), tint.copy(alpha = .02f)))))
        },
        pointProvider = remember(dot, lastX) { LastPoint(dot, lastX) },
    )
    val layer = rememberLineCartesianLayer(
        lineProvider = LineCartesianLayer.LineProvider.series(line),
        pointSpacing = 12.dp,
        rangeProvider = remember(scale) { CartesianLayerRangeProvider.fixed(minY = scale.bottom, maxY = scale.top) },
    )
    val markerBox = rememberShapeComponent(
        fill = Fill(Nb.bg2), shape = RoundedCornerShape(10.dp), strokeFill = Fill(Nb.line), strokeThickness = 1.dp,
    )
    val markerLabel = rememberTextComponent(
        style = TextStyle(color = Nb.text2, fontSize = 11.sp, lineHeight = 16.sp),
        lineCount = 2, padding = Insets(9.dp, 6.dp), background = markerBox,
    )
    val marker = rememberDefaultCartesianMarker(
        label = markerLabel,
        valueFormatter = remember(points, label) {
            DefaultCartesianMarker.ValueFormatter { _, targets ->
                val item = points.getOrNull(targets.firstOrNull()?.x?.roundToInt() ?: -1) ?: return@ValueFormatter ""
                buildAnnotatedString {
                    withStyle(SpanStyle(color = Nb.muted)) { append(pilotDate(item.first, "d MMM yyyy 'г.', HH:mm")) }
                    append("\n●  $label   ${axisMoney(item.second)}")
                }
            }
        },
        labelPosition = DefaultCartesianMarker.LabelPosition.AroundPoint,
        indicator = remember(tint) {
            { _: Color ->
                LayeredComponent(ShapeComponent(Fill(Nb.bg2), CircleShape), ShapeComponent(Fill(tint), CircleShape), Insets(2.dp))
            }
        },
        indicatorSize = 12.dp,
        guideline = rememberLineComponent(fill = Fill(plotGuide), thickness = 1.dp, shape = remember { DashedShape(dashLength = 6.dp, gapLength = 6.dp) }),
    )
    val listener = remember {
        object : CartesianMarkerVisibilityListener {
            override fun onShown(marker: CartesianMarker, targets: List<CartesianMarker.Target>) { shown = true }
            override fun onHidden(marker: CartesianMarker) { shown = false }
        }
    }
    val chart = rememberCartesianChart(
        layer,
        endAxis = endAxis,
        bottomAxis = bottomAxis,
        marker = marker,
        markerVisibilityListener = listener,
        layerPadding = remember { { _: ExtraStore -> CartesianLayerPadding(scalableStart = 10.dp, scalableEnd = 10.dp) } },
        persistentMarkers = remember(pinned, marker) { pinned?.let { at -> { _: ExtraStore -> marker at at } } },
        markerController = controller,
    )
    val scroll = rememberVicoScrollState()
    val zoom = rememberVicoZoomState(
        initialZoom = remember { Zoom.Content },
        maxZoom = remember { Zoom.max(Zoom.fixed(3f), Zoom.Content) },
    )
    val frame = Modifier.fillMaxWidth().height(height).handlesOwnPull()
        .semantics { contentDescription = description }
        .pointerInput(controller) {
            // Decides, before the chart sees the move, whether this finger scrubs the marker or scrolls something
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                controller.scrubbing = false
                pinned = null
                var travel = Offset.Zero
                var decided = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.size > 1) break
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    if (controller.scrubbing) { change.consume(); continue }
                    if (decided) continue
                    travel += change.positionChange()
                    if (travel.getDistance() > viewConfiguration.touchSlop) {
                        decided = true
                        // A sideways drag scrubs while the whole history fits; once zoomed in, it moves the history
                        if (abs(travel.x) > abs(travel.y) && scroll.maxValue <= 0f) {
                            controller.scrubbing = true
                            change.consume()
                        }
                    }
                }
            }
        }
    if (still) {
        // Screenshots and «убрать анимации»: the finished picture at once, no data animation
        val model = remember(points) {
            CartesianChartModel(LineCartesianLayerModel.build { series(points.indices.toList(), points.map { it.second }) })
        }
        key(reset) { CartesianChartHost(chart, model, frame, scrollState = scroll, zoomState = zoom) }
    } else {
        // A new period or fresh points: the line flows from the old shape into the new one
        val producer = remember { CartesianChartModelProducer() }
        LaunchedEffect(points) {
            producer.runTransaction { lineModel { series(points.indices.toList(), points.map { it.second }) } }
        }
        key(reset) { CartesianChartHost(chart, producer, frame, scrollState = scroll, zoomState = zoom) }
    }
}
