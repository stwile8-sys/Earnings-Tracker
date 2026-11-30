package app.earnings.tracker

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.LocalDate
import kotlin.math.abs

private val ALL_TIME_START: LocalDate = LocalDate.of(2000, 1, 1)

/** Карточка «На руках» на главном экране: последняя вписанная сумма, сравнение с заработком и история. */
@Composable
fun BalanceCard(store: Store, onBalance: () -> Unit) {
    val last = store.balances.maxWithOrNull(compareBy<Balance>({ it.day }, { it.id }))
    var showHistory by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.surface).padding(16.dp)) {
        if (last == null) {
            Label("На руках")
            Spacer(Modifier.height(8.dp))
            Text(
                "Впишите, сколько денег у вас сейчас, и приложение покажет, сколько из заработка ушло.",
                color = C.muted, fontSize = 14.sp, lineHeight = 20.sp
            )
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier.pressable(onClick = onBalance).height(48.dp).clip(RoundedCornerShape(12.dp)).background(C.green)
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center
            ) { Text("Вписать сумму", color = C.onGreen, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        } else {
            val date = LocalDate.ofEpochDay(last.day)
            val earned = store.entries.total(ALL_TIME_START, date)
            val diff = last.amount - earned
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Label("На руках", Modifier.weight(1f))
                Text(
                    "Обновить", color = C.green, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.pressable(onClick = onBalance).padding(vertical = 8.dp)
                )
            }
            Spacer(Modifier.height(4.dp))
            CountUpMoney(last.amount, 28.sp, tracking = (-0.6).sp, durationMs = 800)
            Text("на " + dayMonth(date), color = C.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.height(10.dp))
            SumLine("Заработано к этой дате", money(earned), C.text)
            SumLine(
                if (diff < 0) "Ушло или не выплачено" else "Больше, чем заработано",
                (if (diff < 0) "−" else "+") + money(abs(diff)),
                if (diff < 0) C.red else C.green
            )
            Text(
                "История", color = C.muted, fontSize = 13.sp, textDecoration = TextDecoration.Underline,
                modifier = Modifier.pressable { showHistory = !showHistory }.padding(vertical = 10.dp)
            )
            AnimatedVisibility(visible = showHistory) {
                Column {
                    store.balances.sortedWith(compareByDescending<Balance> { it.day }.thenByDescending { it.id })
                        .take(6).forEach { b -> BalanceRow(b) { store.removeBalance(b.id) } }
                }
            }
        }
    }
}

@Composable
private fun BalanceRow(b: Balance, onDelete: () -> Unit) {
    var gone by remember { mutableStateOf(false) }
    LaunchedEffect(gone) {
        if (gone) {
            delay(320)
            onDelete()
        }
    }
    AnimatedVisibility(visible = !gone, exit = shrinkVertically() + fadeOut()) {
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(10.dp)).background(C.surface2)
                .padding(start = 14.dp).height(48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(dayMonth(LocalDate.ofEpochDay(b.day)), color = C.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(money(b.amount), color = C.text, fontFamily = Mono, fontSize = 14.sp, maxLines = 1, softWrap = false)
            Box(Modifier.pressable { gone = true }.size(48.dp), contentAlignment = Alignment.Center) { IconClose(C.muted) }
        }
    }
}

/** Экран «Сколько на руках»: дата и сумма, сразу видно разницу с заработком. */
@Composable
fun BalanceScreen(store: Store, onBack: () -> Unit) {
    val focus = LocalFocusManager.current
    val t = today()
    var dayEpoch by rememberSaveable { mutableStateOf(t.toEpochDay()) }
    var sumText by rememberSaveable { mutableStateOf("") }
    var showPicker by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }

    val date = LocalDate.ofEpochDay(dayEpoch)
    val has = sumText.isNotEmpty()
    val amount = sumText.toLongOrNull() ?: 0L
    val earned = store.entries.total(ALL_TIME_START, date)
    val diff = amount - earned
    val custom = dayEpoch != t.toEpochDay() && dayEpoch != t.minusDays(1).toEpochDay() && dayEpoch != t.minusDays(2).toEpochDay()

    LaunchedEffect(saved) {
        if (saved) {
            store.addBalance(date, amount)
            delay(500)
            onBack()
        }
    }

    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val borderCol by animateColorAsState(if (focused || has) C.green else C.line, label = "border")
    val btnAlpha by animateFloatAsState(if (has && !saved) 1f else 0.4f, label = "btn")
    val btnColor by animateColorAsState(if (saved) C.text else C.green, label = "btnColor")

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 100.dp)
        ) {
            Appear(0) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        Modifier.pressable(onClick = onBack).size(44.dp).clip(RoundedCornerShape(12.dp)).background(C.surface),
                        contentAlignment = Alignment.Center
                    ) { IconBack(C.text) }
                    Column {
                        Text("Сколько на руках", color = C.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                        Text("Сумма на выбранный день", color = C.muted, fontSize = 13.sp)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))

            Appear(1) {
                Column {
                    Label("Дата")
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DateChip("Сегодня", dayEpoch == t.toEpochDay()) { dayEpoch = t.toEpochDay() }
                        DateChip("Вчера", dayEpoch == t.minusDays(1).toEpochDay()) { dayEpoch = t.minusDays(1).toEpochDay() }
                        DateChip("Позавчера", dayEpoch == t.minusDays(2).toEpochDay()) { dayEpoch = t.minusDays(2).toEpochDay() }
                        val calBg by animateColorAsState(if (custom) C.text else C.surface, label = "calBg")
                        Box(
                            Modifier.pressable { focus.clearFocus(); showPicker = true }.size(44.dp)
                                .clip(RoundedCornerShape(12.dp)).background(calBg),
                            contentAlignment = Alignment.Center
                        ) { IconCalendar(if (custom) C.bg else C.text, 20.dp) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        weekdayFull(date).replaceFirstChar { it.uppercase() } + ", " + fullDate(date),
                        color = C.muted, fontSize = 14.sp
                    )
                }
            }
            Spacer(Modifier.height(24.dp))

            Appear(2) {
                Column {
                    Label("Сейчас на руках")
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(16.dp)).background(C.surface)
                            .border(if (focused) 2.dp else 1.dp, borderCol, RoundedCornerShape(16.dp))
                            .padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BasicTextField(
                            value = sumText,
                            onValueChange = { v ->
                                val d = v.filter { it.isDigit() }.take(9)
                                sumText = if (d.isEmpty()) "" else d.trimStart('0').ifEmpty { "0" }
                            },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            textStyle = TextStyle(color = C.text, fontSize = 44.sp, fontWeight = FontWeight.SemiBold, fontFamily = Mono),
                            cursorBrush = SolidColor(C.green),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            visualTransformation = ThousandsTransform,
                            interactionSource = interaction,
                            decorationBox = { inner ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (sumText.isEmpty()) {
                                        Text("0", color = C.muted, fontSize = 44.sp, fontWeight = FontWeight.SemiBold, fontFamily = Mono)
                                    }
                                    inner()
                                }
                            }
                        )
                        Text("₽", color = C.muted, fontSize = 30.sp, fontFamily = Mono)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))

            Appear(3) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.surface).padding(16.dp)) {
                    SumLine("Заработано к этой дате", money(earned), C.text)
                    SumLine("На руках", money(amount), C.text)
                    Spacer(Modifier.height(10.dp))
                    Divider()
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (!has || diff < 0) "Ушло или не выплачено" else "Больше, чем заработано",
                            color = C.muted, fontSize = 14.sp, modifier = Modifier.weight(1f)
                        )
                        Text(
                            if (has) (if (diff < 0) "−" else "+") + money(abs(diff)) else "—",
                            color = if (!has) C.muted else if (diff < 0) C.red else C.green,
                            fontFamily = Mono, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false
                        )
                    }
                }
            }
        }

        Box(
            Modifier.align(Alignment.BottomCenter).padding(20.dp).fillMaxWidth()
                .graphicsLayer { alpha = btnAlpha }
                .pressable(enabled = has && !saved) { focus.clearFocus(); saved = true }
                .height(56.dp).clip(RoundedCornerShape(16.dp)).background(btnColor),
            contentAlignment = Alignment.Center
        ) {
            Text(if (saved) "Сохранено" else "Сохранить", color = C.onGreen, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
    }

    if (showPicker) {
        PickerDialog(date, onPick = { dayEpoch = it.toEpochDay() }, onDismiss = { showPicker = false })
    }
}
