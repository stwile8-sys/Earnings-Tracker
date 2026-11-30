package app.earnings.tracker

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private val CELL = 24.dp
private val GAP = 4.dp

/** Цвет дня: чем больше заработано относительно лучшего дня, тем ярче. */
private fun levelColor(amount: Long, max: Long): Color {
    if (amount <= 0L || max <= 0L) return C.surface2
    val r = amount.toFloat() / max
    val a = when {
        r > 0.75f -> 1f
        r > 0.5f -> 0.75f
        r > 0.25f -> 0.5f
        else -> 0.3f
    }
    return C.green.copy(alpha = a)
}

private fun entriesWord(n: Int): String = when {
    n % 10 == 1 && n % 100 != 11 -> "$n запись"
    n % 10 in 2..4 && n % 100 !in 12..14 -> "$n записи"
    else -> "$n записей"
}

/**
 * Карта дней: неделя — колонка, день — клетка. Зелёная — заработал (ярче = больше), серая — нет.
 * Тап — подробности дня. Три тапа подряд по одному дню — удаление (с подтверждением; если записей несколько — с выбором).
 */
@Composable
fun DayMapCard(store: Store) {
    val entries = store.entries
    val t = today()
    val byDay = entries.groupBy { it.day }
    val sums = byDay.mapValues { (_, v) -> v.sumOf { it.amount } }
    val max = sums.values.maxOrNull() ?: 0L

    val firstDay = entries.minOfOrNull { it.day }?.let { LocalDate.ofEpochDay(it) } ?: t
    val thisMonday = t.with(DayOfWeek.MONDAY)
    val minMonday = thisMonday.minusWeeks(19)
    val startMonday = firstDay.with(DayOfWeek.MONDAY).let { if (it.isBefore(minMonday)) it else minMonday }
        .let { if (it.isBefore(thisMonday.minusWeeks(103))) thisMonday.minusWeeks(103) else it }
    val weeks = (ChronoUnit.WEEKS.between(startMonday, thisMonday) + 1).toInt()

    var selected by remember { mutableStateOf<Long?>(null) }
    var lastDay by remember { mutableStateOf(-1L) }
    var lastTime by remember { mutableStateOf(0L) }
    var taps by remember { mutableStateOf(0) }
    var deleteDay by remember { mutableStateOf<Long?>(null) }
    var chosen by remember { mutableStateOf<Entry?>(null) }

    fun onTapDay(day: Long) {
        val now = System.currentTimeMillis()
        taps = if (day == lastDay && now - lastTime < 700) taps + 1 else 1
        lastDay = day
        lastTime = now
        selected = day
        if (taps >= 3) {
            taps = 0
            val list = byDay[day].orEmpty()
            if (list.isNotEmpty()) {
                deleteDay = day
                chosen = if (list.size == 1) list[0] else null
            }
        }
    }

    val scroll = rememberScrollState()
    LaunchedEffect(weeks) {
        delay(200)
        scroll.animateScrollTo(scroll.maxValue, tween(900, easing = FastOutSlowInEasing))
    }
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(1100, easing = FastOutSlowInEasing)) }

    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.surface).padding(16.dp)) {
        Label("Карта дней")
        Spacer(Modifier.height(12.dp))
        Row {
            // подписи дней недели слева (не прокручиваются)
            Column(verticalArrangement = Arrangement.spacedBy(GAP), modifier = Modifier.padding(top = 20.dp, end = 8.dp)) {
                listOf("Пн", "", "Ср", "", "Пт", "", "").forEach {
                    Box(Modifier.height(CELL), contentAlignment = Alignment.CenterStart) {
                        Text(it, color = C.muted, fontSize = 10.sp)
                    }
                }
            }
            Row(Modifier.horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(GAP)) {
                for (w in 0 until weeks) {
                    val monday = startMonday.plusWeeks(w.toLong())
                    // подпись месяца — над неделей, в которую попало 1-е число
                    val labelMonth: Int? = (0..6).map { monday.plusDays(it.toLong()) }.firstOrNull { it.dayOfMonth == 1 }?.monthValue
                        ?: if (w == 0) monday.monthValue else null
                    Column(
                        verticalArrangement = Arrangement.spacedBy(GAP),
                        modifier = Modifier.graphicsLayer { alpha = ((p.value * (weeks + 4) - w) / 4f).coerceIn(0f, 1f) }
                    ) {
                        Box(Modifier.height(16.dp).width(CELL), contentAlignment = Alignment.CenterStart) {
                            if (labelMonth != null) Text(monthShort(labelMonth), color = C.muted, fontSize = 10.sp, maxLines = 1, softWrap = false)
                        }
                        for (d in 0 until 7) {
                            val date = monday.plusDays(d.toLong())
                            val day = date.toEpochDay()
                            if (date.isAfter(t)) {
                                Box(Modifier.size(CELL))
                            } else {
                                val amount = sums[day] ?: 0L
                                val isSel = selected == day
                                Box(
                                    Modifier.size(CELL).clip(RoundedCornerShape(6.dp)).background(levelColor(amount, max))
                                        .border(
                                            if (isSel) 2.dp else if (date == t) 1.dp else 0.dp,
                                            if (isSel) C.text else C.muted,
                                            RoundedCornerShape(6.dp)
                                        )
                                        .pointerInput(day) { detectTapGestures(onTap = { onTapDay(day) }) }
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        // легенда
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("мало", color = C.muted, fontSize = 11.sp)
            listOf(0L, 20L, 40L, 70L, 100L).forEach { Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(levelColor(it, 100))) }
            Text("много", color = C.muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(12.dp))
        val sel = selected
        if (sel == null) {
            Text("Нажмите на день, чтобы увидеть сумму. Три раза подряд — удалить запись.", color = C.muted, fontSize = 13.sp, lineHeight = 18.sp)
        } else {
            val d = LocalDate.ofEpochDay(sel)
            val list = byDay[sel].orEmpty()
            Text(
                weekdayFull(d).replaceFirstChar { it.uppercase() } + ", " + fullDate(d),
                color = C.text, fontSize = 14.sp, fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(2.dp))
            Text(
                if (list.isEmpty()) "Заработка нет" else money(sums[sel] ?: 0L) + " · " + entriesWord(list.size),
                color = if (list.isEmpty()) C.muted else C.green, fontSize = 13.sp
            )
            if (list.isNotEmpty()) {
                Text("Три нажатия подряд — удалить", color = C.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }

    val dd = deleteDay
    if (dd != null) {
        val list = byDay[dd].orEmpty()
        val d = LocalDate.ofEpochDay(dd)
        val c = chosen
        if (list.isEmpty()) {
            deleteDay = null
        } else if (c == null) {
            AlertDialog(
                onDismissRequest = { deleteDay = null },
                containerColor = C.surface,
                title = { Text("Что удалить?", color = C.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(fullDate(d) + " — несколько записей. Выберите, какую удалить.", color = C.muted, fontSize = 13.sp)
                        list.forEach { e ->
                            Row(
                                Modifier.fillMaxWidth().pressable { chosen = e }.clip(RoundedCornerShape(10.dp))
                                    .background(C.surface2).padding(horizontal = 12.dp).height(52.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(catOf(e.cat).color))
                                Text(
                                    catOf(e.cat).name + if (e.note.isNotEmpty()) " · " + e.note else "",
                                    color = C.text, fontSize = 13.sp, maxLines = 1, modifier = Modifier.weight(1f)
                                )
                                Text(money(e.amount), color = C.text, fontFamily = Mono, fontSize = 13.sp, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = { TextButton(onClick = { deleteDay = null }) { Text("Отмена", color = C.muted) } }
            )
        } else {
            AlertDialog(
                onDismissRequest = { deleteDay = null; chosen = null },
                containerColor = C.surface,
                title = { Text("Удалить запись?", color = C.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
                text = {
                    Column {
                        Text(
                            fullDate(d) + "\n" + money(c.amount) + " · " + catOf(c.cat).name + if (c.note.isNotEmpty()) " · " + c.note else "",
                            color = C.text, fontSize = 14.sp, lineHeight = 20.sp
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("Это действие нельзя отменить.", color = C.red, fontSize = 13.sp)
                    }
                },
                confirmButton = {
                    TextButton(onClick = { store.remove(c.id); deleteDay = null; chosen = null }) {
                        Text("Удалить", color = C.red, fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = { TextButton(onClick = { deleteDay = null; chosen = null }) { Text("Отмена", color = C.muted) } }
            )
        }
    }
}
