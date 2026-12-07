package com.kontur.market

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as BitmapCanvas
import android.graphics.Color as BitmapColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.core.content.res.ResourcesCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

private data class PortfolioAllocation(val title: String, val value: Double, val route: String?, val color: Color)

private val allocationColors = listOf(
    Color(0x807048E0), Color(0x6BCD1D74), Color(0x521DB9CD), Color(0x57CD961D),
    Color(0x4D1ECC72), Color(0x261C1726),
)

@Composable
internal fun PortfolioWhere(rows: List<JSONObject>?, account: JSONObject, open: (String) -> Unit) {
    val cash = account.optDouble("cash", 0.0)
    val parts: List<PortfolioAllocation>? = remember(rows, cash) {
        if (rows == null) null else {
            val ranked = rows.filter { it.optDouble("value", 0.0) > .005 }.sortedByDescending { it.getDouble("value") }
            buildList<PortfolioAllocation> {
                ranked.take(5).forEachIndexed { i, row ->
                    val slug = row.optString("event_slug")
                    add(PortfolioAllocation(row.optString("title"), row.getDouble("value"), marketRoute(slug), allocationColors[i]))
                }
                val tail = ranked.drop(5)
                val other = tail.sumOf { it.getDouble("value") }
                if (other > .005) add(PortfolioAllocation("Ещё ${tail.size}", other, null, allocationColors.last()))
                if (cash > .005) add(PortfolioAllocation("Свободно", cash, null, Color(0x141C1726)))
            }
        }
    }
    NbCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Где деньги", color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text("по стоимости сейчас", color = Nb.muted, fontSize = 12.sp)
        }
        Gap(10)
        when {
            parts == null -> Unit
            parts.isEmpty() -> Text("Денег на счёте нет.", Modifier.fillMaxWidth().padding(vertical = 29.dp),
                color = Nb.muted, fontSize = 13.sp, textAlign = TextAlign.Center)
            else -> {
                val sum = parts.sumOf { it.value }
                BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 120.dp)) {
                    val width = maxWidth.value
                    val perRow = ((width + 4f) / 94f).toInt().coerceAtLeast(1)
                    val lines = parts.chunked(perRow)
                    Column(Modifier.fillMaxWidth().heightIn(min = 120.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        lines.forEach { line ->
                            val sizes = allocationWidths(line, width - 4f * (line.size - 1))
                            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                line.forEachIndexed { index, part ->
                                    val minHeight = if (lines.size == 1) 120.dp else 58.dp
                                    AllocationTile(part, sum, Modifier.width(sizes[index].dp).heightIn(min = minHeight).fillMaxHeight(), open)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun allocationWidths(parts: List<PortfolioAllocation>, available: Float): FloatArray {
    val widths = FloatArray(parts.size)
    val flexible = parts.indices.toMutableList()
    var remainingWidth = available
    var remainingValue = parts.sumOf { it.value }
    while (flexible.isNotEmpty()) {
        val smallest = flexible.minBy { parts[it].value }
        if (remainingWidth * parts[smallest].value / remainingValue >= 90.0 || flexible.size == 1) {
            flexible.forEach { index -> widths[index] = (remainingWidth * parts[index].value / remainingValue).toFloat() }
            break
        }
        widths[smallest] = 90f
        remainingWidth -= 90f
        remainingValue -= parts[smallest].value
        flexible.remove(smallest)
    }
    return widths
}

@Composable
private fun AllocationTile(part: PortfolioAllocation, total: Double, modifier: Modifier, open: (String) -> Unit) {
    val percentage = (part.value / total * 100).roundToInt()
    val amount = "${portfolioDollars(part.value)} · $percentage%"
    val summary = "${part.title} · $amount"
    var showTip by remember { mutableStateOf(false) }
    LaunchedEffect(showTip) {
        if (showTip) {
            delay(3500)
            showTip = false
        }
    }
    val shape = RoundedCornerShape(10.dp)
    Box(modifier.clip(shape).background(part.color).eventLinkPreview(part.route)
        .semantics { contentDescription = summary }
        .clickable(role = if (part.route != null) Role.Button else null) {
            if (part.route != null) open(part.route) else showTip = !showTip
        }) {
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
            val title = if (part.title.length > 34) part.title.take(33) + "…" else part.title
            Text(title, color = Nb.text, fontSize = 12.5.sp, lineHeight = 15.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp)
            Text(amount, color = Nb.text2, fontSize = 11.5.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Clip, letterSpacing = 0.sp)
        }
        if (showTip) Popup(Alignment.TopStart, IntOffset(0, -12), onDismissRequest = { showTip = false }) {
            Text(summary, Modifier.background(Nb.cardTop, RoundedCornerShape(10.dp)).border(1.dp, Nb.line, RoundedCornerShape(10.dp))
                .padding(horizontal = 9.dp, vertical = 6.dp), color = Nb.text, fontSize = 12.sp)
        }
    }
}

@Composable
internal fun PortfolioGoal(account: JSONObject, server: String) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("portfolio_goals", Context.MODE_PRIVATE) }
    val id = account.optInt("id")
    val storageKey = "$server/$id"
    var goal by remember(storageKey) { mutableStateOf(prefs.getString(storageKey, null)?.toDoubleOrNull()) }
    key(storageKey) {
        PortfolioGoalBody(account.optDouble("total").takeIf { it.isFinite() }, goal) { value ->
            goal = value
            val change = prefs.edit()
            if (value == null) change.remove(storageKey) else change.putString(storageKey, value.toString())
            change.apply()
        }
    }
}

@Composable
internal fun PortfolioGoalBody(total: Double?, goal: Double?, update: (Double?) -> Unit) {
    val current = total ?: 0.0
    val focus = LocalFocusManager.current
    var input by rememberSaveable(goal) { mutableStateOf("") }
    var wrong by remember(goal) { mutableStateOf(false) }
    fun enterGoal() {
        val amount = input.replace(" ", "").replace(",", ".").removePrefix("$").toDoubleOrNull()
        if (amount != null && amount.isFinite() && amount >= 1 && amount % 1 == 0.0) {
            wrong = false
            focus.clearFocus()
            update(amount)
        } else wrong = true
    }
    NbCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Цель капитала", color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp)
            if (goal != null) Text("Изменить", Modifier.clickable(role = Role.Button) { update(null) }.padding(vertical = 4.dp),
                color = Color(0xFF1C1726), fontSize = 14.sp, letterSpacing = 0.sp)
        }
        Gap(10)
        if (goal == null) {
            Text("Поставьте цель — покажем, сколько осталось.", color = Nb.muted, fontSize = 13.sp, letterSpacing = 0.sp)
            Gap(10)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val shape = RoundedCornerShape(14.dp)
                val example = Math.round((if (current == 0.0) 100.0 else current) * 2.0)
                BasicTextField(input, { input = it; wrong = false }, Modifier.weight(1f).height(44.dp).clip(shape)
                    .background(Nb.well).border(1.dp, Nb.wellLine, shape).semantics { contentDescription = "Цель в долларах" },
                    singleLine = true, textStyle = MaterialTheme.typography.bodyMedium.copy(color = Nb.text, fontSize = 15.sp, letterSpacing = 0.sp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { enterGoal() }), cursorBrush = SolidColor(Nb.brand),
                    decorationBox = { inner ->
                        Box(Modifier.fillMaxSize().padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                            if (input.isEmpty()) Text("$ $example", color = Nb.muted.copy(alpha = .75f), fontSize = 15.sp)
                            inner()
                        }
                    },
                )
                val pill = RoundedCornerShape(50)
                Box(Modifier.height(44.dp).clip(pill).background(Color(0x0F1C1726)).border(1.dp, Color(0x2E7048E0), pill)
                    .clickable(role = Role.Button) { enterGoal() }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                    Text("Поставить", color = Nb.text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
                }
            }
            if (wrong) Text("Введите цель целым числом долларов, например ${'$'}${Math.round((if (current == 0.0) 100.0 else current) * 2.0)}.", Modifier.padding(top = 6.dp),
                color = Nb.red, fontSize = 12.5.sp, letterSpacing = 0.sp)
        } else {
            val progress = (current / goal).coerceIn(0.0, 1.0)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${portfolioDollars(total)} из ${portfolioDollars(goal)}", color = Nb.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp)
                Text("${(progress * 100).roundToInt()}%", color = Nb.muted, fontSize = 13.sp, letterSpacing = 0.sp)
            }
            Gap(11)
            GoalMeter(progress.toFloat())
            Gap(11)
            Text(if (progress >= 1) "Цель достигнута 🎯" else "Осталось ${portfolioDollars(goal - current)}",
                color = Nb.muted, fontSize = 13.sp, letterSpacing = 0.sp)
        }
    }
}

@Composable
private fun GoalMeter(progress: Float) {
    val filling by animateFloatAsState(progress, tween(if (LocalStill.current) 0 else 340, easing = siteEnter), label = "capital goal")
    BoxWithConstraints(Modifier.fillMaxWidth().height(10.dp)) {
        val shape = RoundedCornerShape(9.dp)
        Box(Modifier.matchParentSize().background(Color(0x121C1726), shape))
        Box(Modifier.fillMaxWidth(filling).fillMaxHeight().background(Nb.grad, shape))
        listOf(.25f, .5f, .75f).forEach { milestone ->
            Box(Modifier.offset(x = maxWidth * milestone, y = (-3).dp).requiredSize(1.dp, 16.dp).background(Color(0x2E7048E0)))
        }
    }
}

private data class PortfolioShare(val title: String, val profit: Double?, val total: Double?)

@Composable
internal fun rememberPortfolioShare(label: String, profit: Double?, total: Double?): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val current = PortfolioShare(label, profit, total)
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    fun export(card: PortfolioShare, destination: Uri?) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val bitmap = drawPortfolioShare(context, card.title, card.profit, card.total)
                    try {
                        if (destination != null) writeSharePng(context, destination, bitmap)
                        else if (Build.VERSION.SDK_INT >= 29) saveShareToDownloads(context, bitmap)
                    } finally {
                        bitmap.recycle()
                    }
                }
                Toast.makeText(context, "Карточка сохранена", Toast.LENGTH_SHORT).show()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Toast.makeText(context, "Не удалось сохранить карточку", Toast.LENGTH_SHORT).show()
            } finally {
                saving = false
            }
        }
    }
    val launcher = if (Build.VERSION.SDK_INT < 29) {
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
            val payload = pending
            pending = null
            if (payload != null && uri != null) {
                val details = JSONObject(payload)
                val value = details.optDouble("profit").takeIf { it.isFinite() }
                val capital = details.optDouble("total").takeIf { it.isFinite() }
                export(PortfolioShare(details.getString("title"), value, capital), uri)
            }
        }
    } else null
    return {
        if (!saving && pending == null) {
            if (Build.VERSION.SDK_INT >= 29) export(current, null) else {
                pending = JSONObject().put("title", label).put("profit", profit).put("total", total).toString()
                launcher?.launch("nebula-result.png")
            }
        }
    }
}

@RequiresApi(29)
private fun saveShareToDownloads(context: Context, bitmap: Bitmap) {
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "nebula-result.png")
        put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("Downloads")
    try {
        writeSharePng(context, uri, bitmap)
        check(resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) > 0)
    } catch (failure: Exception) {
        resolver.delete(uri, null, null)
        throw failure
    }
}

private fun writeSharePng(context: Context, uri: Uri, bitmap: Bitmap) {
    val stream = context.contentResolver.openOutputStream(uri) ?: error("PNG stream")
    stream.use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
}

internal fun drawPortfolioShare(context: Context, title: String, profit: Double?, total: Double?): Bitmap {
    val bitmap = Bitmap.createBitmap(1200, 630, Bitmap.Config.ARGB_8888)
    val canvas = BitmapCanvas(bitmap)
    canvas.drawColor(0xFF0B0712.toInt())
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.shader = LinearGradient(0f, 0f, 1200f, 630f,
        intArrayOf(0xFF9F7AEA.toInt(), 0xFFEC4899.toInt(), 0xFF67E8F9.toInt()), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
    paint.alpha = 230
    canvas.drawRoundRect(RectF(60f, 60f, 1140f, 570f), 48f, 48f, paint)
    paint.shader = null
    paint.color = BitmapColor.WHITE
    val base = ResourcesCompat.getFont(context, R.font.onest) ?: Typeface.DEFAULT
    fun caption(value: String, x: Float, y: Float, size: Float, weight: Int, alpha: Int = 255) {
        paint.textSize = size
        paint.typeface = if (Build.VERSION.SDK_INT >= 28) Typeface.create(base, weight, false)
            else Typeface.create(base, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
        paint.alpha = alpha
        canvas.drawText(value, x, y, paint)
    }
    caption("Nebula · $title", 120f, 170f, 40f, 600)
    caption(portfolioDollars(profit, signed = true), 115f, 360f, 150f, 800)
    caption("капитал ${portfolioDollars(total)} · виртуальный счёт", 120f, 450f, 40f, 500, 230)
    caption("Виртуальные ставки по ценам Polymarket", 120f, 520f, 28f, 500, 191)
    return bitmap
}

private fun portfolioDollars(value: Double?, signed: Boolean = false): String {
    if (value == null || !value.isFinite()) return "—"
    val magnitude = NumberFormat.getNumberInstance(Locale.forLanguageTag("ru-RU")).apply {
        minimumFractionDigits = 2
        maximumFractionDigits = 2
    }.format(kotlin.math.abs(value))
    val prefix = when {
        value < 0 -> "-"
        signed -> "+"
        else -> ""
    }
    return "$prefix$$magnitude"
}
