package com.syido_ai.com.ui.pages.ticket.component

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import com.syido_ai.com.ui.component.AppTextField
import com.syido_ai.com.ui.component.Symbol
import com.syido_ai.com.ui.theme.Spacing

private val TrainKinds = listOf("普速", "动车")
private val ExpressSeats = listOf("二等座", "一等座", "商务座", "特等座")
private val RegularSeats = listOf("硬座", "硬卧", "软卧")
private val Cars = (1..20).map { it.toString().padStart(2, '0') }
private val Rows = (1..30).map { it.toString().padStart(2, '0') }
private val SeatLetters = listOf("A", "B", "C", "E", "F")
private val Berths = listOf("上铺", "下铺")

/** 原生滚动选择列，支持文字选项和读屏描述 */
@Composable
private fun RowScope.SeatWheel(
    label: String,
    values: List<String>,
    value: String,
    onChange: (String) -> Unit,
) {
    key(values) {
        val state = rememberScrollFieldState(values.size, values.indexOf(value).coerceAtLeast(0))
        val change by rememberUpdatedState(onChange)
        LaunchedEffect(state) {
            // 滚动跨过中心行时同步联动列
            snapshotFlow { state.selectedOption }.collect { change(values[it]) }
        }
        ScrollField(
            state = state,
            contentDescription = label,
            fieldAccessibilityDescription = { values[it] },
            modifier = Modifier.weight(1f).height(ScrollFieldDefaults.ScrollFieldHeight),
        ) { index, selected, _ ->
            Text(
                text = values[index],
                style = if (selected) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 各列在对话框内独立编辑，确认后一次性回填 */
@Composable
internal fun SeatDialog(
    type: String,
    seat: String,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    val number = seat.substringAfter("车").takeWhile { it.isDigit() }
    var kind by rememberSaveable { mutableStateOf(if (type in RegularSeats) "普速" else "动车") }
    var express by rememberSaveable { mutableStateOf(type.takeIf { it in ExpressSeats } ?: ExpressSeats.first()) }
    var regular by rememberSaveable { mutableStateOf(type.takeIf { it in RegularSeats } ?: RegularSeats.first()) }
    var car by rememberSaveable { mutableStateOf(seat.substringBefore("车", "01").padStart(2, '0')) }
    var row by rememberSaveable { mutableStateOf(number.padStart(2, '0').takeIf { it in Rows } ?: Rows.first()) }
    var letter by rememberSaveable { mutableStateOf(SeatLetters.firstOrNull { it in seat } ?: "A") }
    val rawSleeper = type == "硬卧" && seat.endsWith("号")
    var hardSeat by rememberSaveable { mutableStateOf(if (type == "硬座" || rawSleeper) number else "") }
    var berth by rememberSaveable {
        mutableStateOf(listOf("上铺", "中铺", "下铺").firstOrNull { it in seat } ?: "上铺")
    }
    val fast = kind == "动车"
    val manual = !fast && (regular == "硬座" || regular == "硬卧" && rawSleeper)

    AlertDialog(
        shape = MaterialTheme.shapes.extraExtraLarge,
        onDismissRequest = onDismiss,
        icon = { Symbol("\ue637") },
        title = { Text("选择座位") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.Default)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Small)) {
                    SeatWheel("车型", TrainKinds, kind) { kind = it }
                    if (fast) SeatWheel("席别", ExpressSeats, express) { express = it }
                    else SeatWheel("席别", RegularSeats, regular) { regular = it }
                }
                // 未提供铺位的硬卧按原始数字编辑，避免自动补出铺位
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.Tiny),
                ) {
                    SeatWheel("车厢", Cars, car) { car = it }
                    Text("车")
                    when {
                        fast -> {
                            SeatWheel("排号", Rows, row) { row = it }
                            SeatWheel("座位", SeatLetters, letter) { letter = it }
                            Text("号")
                        }
                        manual -> AppTextField(
                            value = hardSeat,
                            onValueChange = { hardSeat = it.filter(Char::isDigit) },
                            modifier = Modifier.weight(2f),
                            label = "座位号",
                            suffix = { Text("号") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                        regular == "硬卧" -> {
                            SeatWheel("铺号", Rows, row) { row = it }
                            Text("号")
                            SeatWheel("铺位", listOf("上铺", "中铺", "下铺"), berth) { berth = it }
                        }
                        else -> SeatWheel("铺位", Berths, berth.takeIf { it in Berths } ?: "上铺") { berth = it }
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        confirmButton = {
            TextButton(
                enabled = !manual || hardSeat.isNotBlank(),
                onClick = {
                    val position = when {
                        fast -> row + letter + "号"
                        manual -> hardSeat + "号"
                        regular == "硬卧" -> row + "号" + berth
                        else -> berth.takeIf { it in Berths } ?: "上铺"
                    }
                    onConfirm(if (fast) express else regular, car + "车" + position)
                },
            ) { Text("确定") }
        },
    )
}
