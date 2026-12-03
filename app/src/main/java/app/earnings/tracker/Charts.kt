package app.earnings.tracker

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

private fun niceCeil(v: Long): Long {
    if (v <= 0L) return 1L
    val mag = 10.0.pow(floor(log10(v.toDouble())))
    val n = v / mag
    val step = when {
        n <= 1.0 -> 1.0
        n <= 2.0 -> 2.0
        n <= 5.0 -> 5.0
        else -> 10.0
    }
    return ceil(step * mag).toLong()
}

private fun tagNum(v: Long): String {
    if (v < 1000) return v.toString()
    return ("%.1f".format(v / 1000.0)).replace('.', ',').removeSuffix(",0") + "к"
}

/**
 * Биржевой график накопленного заработка.
 * [cum] — накопленная сумма по дням, [totalDays] — сколько дней в периоде целиком (ось растянута на весь период),
 * [bars] — заработок по дням (столбики «объёма» внизу), [separators] — номера дней, где рисуем границу недели.
 */
@Composable
fun AnimatedChart(
    cum: List<Long>,
    totalDays: Int,
    xLabels: List<Pair<Int, String>>,
    modifier: Modifier = Modifier,
    bars: List<Long>? = null,
    separators: List<Int> = emptyList(),
    animKey: Any? = null,
    cash: List<CashPt> = emptyList(),
    tickLabel: ((Int) -> String)? = null,
) {
    val measurer = rememberTextMeasurer()
    val progress = remember { Animatable(0f) }
    LaunchedEffect(animKey, cum, cash) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(1300, easing = FastOutSlowInEasing))
    }
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1700, easing = LinearEasing), RepeatMode.Restart),
        label = "pulse"
    )
    val labelStyle = TextStyle(color = C.muted, fontSize = 11.sp, fontFamily = Mono)
    val redTagStyle = TextStyle(color = Color.White, fontSize = 11.sp, fontFamily = Mono, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
    val tagStyle = TextStyle(color = C.onGreen, fontSize = 11.sp, fontFamily = Mono, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)

    // Масштаб по оси X: видимое окно [viewStart, viewStart + viewLen] в номерах дней. viewLen = 0 — виден весь период.
    var viewStart by remember { mutableFloatStateOf(0f) }
    var viewLen by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(animKey) { viewStart = 0f; viewLen = 0f }
    val fullLen = (max(totalDays, cum.size) - 1).coerceAtLeast(1).toFloat()

    val gestures = Modifier
        .pointerInput(fullLen, cum.size) {
            val rightPadPx = 52.dp.toPx()
            // последний день, по которому есть данные: правый край приближенного окна всегда прилеплен к нему
            val dataEnd = min(cum.size - 1, fullLen.toInt()).coerceAtLeast(1).toFloat()
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                var acc = Offset.Zero
                var panning = false
                do {
                    val ev = awaitPointerEvent()
                    val plotW = (size.width - rightPadPx).coerceAtLeast(1f)
                    val curLen = if (viewLen <= 0f) fullLen else viewLen.coerceAtMost(fullLen)
                    val curStart = if (viewLen <= 0f) 0f else viewStart
                    if (ev.changes.size >= 2) {
                        // два пальца — масштаб (конец графика остаётся у правого края) и сдвиг
                        val zoom = ev.calculateZoom()
                        val pan = ev.calculatePan()
                        val minLen = min(1.5f, fullLen)
                        val newLen = (curLen / zoom).coerceIn(minLen, fullLen)
                        val endRef = if (viewLen <= 0f) dataEnd else min(curStart + curLen, dataEnd)
                        val maxStart = max(0f, dataEnd - newLen)
                        val newStart = (endRef - newLen - pan.x / plotW * newLen).coerceIn(0f, maxStart)
                        if (newLen >= fullLen - 0.01f) { viewLen = 0f; viewStart = 0f } else { viewLen = newLen; viewStart = newStart }
                        ev.changes.forEach { it.consume() }
                        panning = true
                    } else if (ev.changes.size == 1) {
                        // один палец: если график приближен и палец ведёт вбок — двигаем график, иначе экран листается как обычно
                        val ch = ev.changes[0]
                        val d = ch.positionChange()
                        if (!panning) {
                            acc += d
                            if (viewLen > 0f && kotlin.math.abs(acc.x) > viewConfiguration.touchSlop && kotlin.math.abs(acc.x) > kotlin.math.abs(acc.y)) panning = true
                        }
                        if (panning && viewLen > 0f) {
                            viewStart = (curStart - d.x / plotW * curLen).coerceIn(0f, max(0f, dataEnd - curLen))
                            ch.consume()
                        }
                    }
                } while (ev.changes.any { it.pressed })
            }
        }
        .pointerInput(Unit) { detectTapGestures(onDoubleTap = { viewLen = 0f; viewStart = 0f }) }

    Canvas(modifier.then(gestures)) {
        if (cum.isEmpty()) return@Canvas
        val dp = 1.dp.toPx()
        val rightPad = 52 * dp
        val labelsH = 22 * dp
        val barsH = if (bars != null) 44 * dp else 0f
        val barsGap = if (bars != null) 10 * dp else 0f
        val plotW = size.width - rightPad
        val top = 10 * dp
        val lineBottom = size.height - labelsH - barsH - barsGap
        val n = cum.size
        val len = if (viewLen <= 0f) fullLen else viewLen.coerceAtMost(fullLen)
        val vs = if (viewLen <= 0f) 0f else viewStart
        val zoomed = viewLen > 0f

        // шкала по высоте — по тому, что сейчас видно
        val lastVis = min(n - 1, ceil(vs + len).toInt()).coerceAtLeast(0)
        val cashVis = cash.filter { it.day >= floor(vs) && it.day <= vs + len + 1 }.maxOfOrNull { it.v } ?: 0L
        val niceMax = niceCeil(max(max(cum[lastVis], cashVis), 1L))

        fun xAt(i: Int) = plotW * (i - vs) / len
        fun yAt(v: Long) = lineBottom - (v.toFloat() / niceMax) * (lineBottom - top)

        // сетка и подписи справа
        val dash = PathEffect.dashPathEffect(floatArrayOf(3 * dp, 4 * dp))
        listOf(0L, niceMax / 2, niceMax).forEachIndexed { k, v ->
            val y = yAt(v)
            drawLine(C.line, Offset(0f, y), Offset(plotW, y), strokeWidth = dp, pathEffect = if (k == 0) null else dash)
            val r = measurer.measure(shortNum(v), labelStyle)
            drawText(r, topLeft = Offset(plotW + 8 * dp, y - r.size.height / 2f))
        }

        clipRect(left = 0f, top = 0f, right = plotW + 1f, bottom = size.height) {
            // границы недель
            separators.forEach { idx ->
                val x = xAt(idx)
                if (x in 0f..plotW) drawLine(
                    Color(0xFF2A323C), Offset(x, top), Offset(x, lineBottom + barsGap + barsH),
                    strokeWidth = dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2 * dp, 4 * dp))
                )
            }

            // линия и заливка выезжают слева направо
            val xl = xAt(n - 1)
            val line = Path()
            cum.forEachIndexed { i, v -> if (i == 0) line.moveTo(xAt(i), yAt(v)) else line.lineTo(xAt(i), yAt(v)) }
            val fill = Path().apply {
                addPath(line)
                lineTo(xl, lineBottom); lineTo(xAt(0), lineBottom); close()
            }
            val clipRight = (if (zoomed) max(xl, 0f) * progress.value else xl * progress.value) + 1f
            clipRect(left = 0f, top = 0f, right = min(clipRight, plotW + 1f), bottom = size.height) {
                drawPath(fill, Brush.verticalGradient(listOf(C.green.copy(alpha = 0.22f), C.green.copy(alpha = 0f)), startY = top, endY = lineBottom))
                drawPath(line, C.green, style = Stroke(2 * dp, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }

            // красная линия: сколько денег было на руках (по вписанным суммам), на той же шкале
            val pts = cash.filter { it.day in 0 until n }.sortedBy { it.day }
            if (pts.isNotEmpty()) {
                val rl = Path()
                pts.forEachIndexed { i, p -> if (i == 0) rl.moveTo(xAt(p.day), yAt(p.v)) else rl.lineTo(xAt(p.day), yAt(p.v)) }
                val rEnd = xAt(pts.last().day)
                clipRect(left = -6f * dp, top = 0f, right = min(rEnd * progress.value + 7 * dp, plotW + 1f), bottom = size.height) {
                    drawPath(rl, C.red, style = Stroke(2 * dp, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    pts.filter { it.real }.forEach { drawCircle(C.red, 3 * dp, Offset(xAt(it.day), yAt(it.v))) }
                }
            }

            // столбики по дням растут вслед за линией
            if (bars != null) {
                val maxBar = max(bars.filterIndexed { i, _ -> i >= floor(vs) - 1 && i <= vs + len + 1 }.maxOrNull() ?: 1L, 1L)
                val base = lineBottom + barsGap + barsH
                val bw = min(8 * dp, plotW / len * 0.6f).coerceAtLeast(2 * dp)
                drawLine(C.line, Offset(0f, base), Offset(plotW, base), strokeWidth = dp)
                bars.forEachIndexed { i, v ->
                    if (v > 0 && i >= floor(vs) - 1 && i <= vs + len + 1) {
                        val p = (progress.value * (n + 3) - i).coerceIn(0f, 1f)
                        val h = v.toFloat() / maxBar * barsH * p
                        drawRoundRect(
                            C.green.copy(alpha = 0.55f), Offset(xAt(i) - bw / 2, base - h), Size(bw, h), CornerRadius(2 * dp)
                        )
                    }
                }
            }
        }

        // подписи по оси X: в обычном виде — как задано, при масштабе — пять дат по видимому окну
        val ticks: List<Pair<Int, String>> =
            if (zoomed && tickLabel != null) {
                val step = max(1, ceil(len / 4f).toInt())
                generateSequence(ceil(vs).toInt()) { it + step }.takeWhile { it <= vs + len + 0.001f && it <= fullLen }.map { it to tickLabel(it) }.toList()
            }
            else xLabels
        ticks.forEach { (idx, text) ->
            val x0 = xAt(idx)
            if (x0 < -4 * dp || x0 > plotW + 4 * dp) return@forEach
            val r = measurer.measure(text, labelStyle)
            val x = (x0 - r.size.width / 2f).coerceIn(0f, plotW - r.size.width / 2f)
            drawText(r, topLeft = Offset(x, size.height - r.size.height - 2 * dp))
        }

        // точка на конце с пульсацией и меткой суммы
        val xl = xAt(n - 1)
        val ma = ((progress.value - 0.88f) / 0.12f).coerceIn(0f, 1f)
        if (ma > 0f && xl in 0f..plotW) {
            val c = Offset(xl, yAt(cum.last()))
            drawCircle(C.green.copy(alpha = 0.35f * (1f - pulse) * ma), (6 + 12 * pulse) * dp, c)
            drawCircle(C.green.copy(alpha = ma), 4 * dp * ma, c)
            val r = measurer.measure(tagNum(cum.last()), tagStyle)
            val w = r.size.width + 12 * dp
            val h = 18 * dp
            val tx = min(xl + 10 * dp, size.width - w)
            drawRoundRect(C.green.copy(alpha = ma), Offset(tx, c.y - h / 2), Size(w, h), CornerRadius(4 * dp))
            drawText(r, topLeft = Offset(tx + 6 * dp, c.y - r.size.height / 2f), alpha = ma)
            val pts = cash.filter { it.day in 0 until n }.sortedBy { it.day }
            if (pts.isNotEmpty()) {
                val lp = pts.last()
                val rc = Offset(xAt(lp.day), yAt(lp.v))
                if (rc.x in 0f..plotW) {
                    val rr = measurer.measure(tagNum(lp.v), redTagStyle)
                    val rw = rr.size.width + 12 * dp
                    var ty = rc.y
                    if (kotlin.math.abs(ty - c.y) < h + 2 * dp) ty = if (rc.y >= c.y) c.y + h + 2 * dp else c.y - h - 2 * dp
                    val rx = min(rc.x + 10 * dp, size.width - rw)
                    drawRoundRect(C.red.copy(alpha = ma), Offset(rx, ty - h / 2), Size(rw, h), CornerRadius(4 * dp))
                    drawText(rr, topLeft = Offset(rx + 6 * dp, ty - rr.size.height / 2f), alpha = ma)
                }
            }
        }
    }
}

/** Мини-график для строк списка: рисуется слева направо с задержкой. */
@Composable
fun Sparkline(values: List<Long>, color: Color, delayMs: Int = 0, modifier: Modifier = Modifier.size(64.dp, 28.dp)) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(values) {
        progress.snapTo(0f)
        kotlinx.coroutines.delay(delayMs.toLong())
        progress.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
    }
    Canvas(modifier) {
        val dp = 1.dp.toPx()
        val pad = 2 * dp
        val w = size.width
        val h = size.height - 2 * pad
        val path = Path()
        if (values.size < 2) {
            path.moveTo(0f, size.height / 2); path.lineTo(w, size.height / 2)
        } else {
            val lo = values.min().toFloat()
            val hi = values.max().toFloat()
            val span = if (hi - lo < 1f) 1f else hi - lo
            values.forEachIndexed { i, v ->
                val x = w * i / (values.size - 1)
                val y = pad + h - (v - lo) / span * h
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
        }
        clipRect(left = 0f, top = 0f, right = w * progress.value + 1f, bottom = size.height) {
            drawPath(path, color, style = Stroke(2 * dp, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
