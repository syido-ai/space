package com.syido_ai.com.ui.pages.ticket.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import com.syido_ai.com.ui.component.AppTextField
import com.syido_ai.com.ui.component.Symbol
import com.syido_ai.com.ui.pages.ticket.data.TrainTicket
import com.syido_ai.com.ui.theme.Spacing
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

private val ArrivalOptions = listOf("当日到达", "次日到达", "后日到达")

/** 草稿与数据库隔离，重置只需从原票重新构造 */
internal class TicketDraft(private val original: TrainTicket, missingArrival: Boolean = false) {
    var arrivalRequired by mutableStateOf(missingArrival || original.end == null)
    private val departure = Instant.ofEpochMilli(original.start).atZone(RailwayZone)
    var origin by mutableStateOf(original.origin)
    var destination by mutableStateOf(original.destination)
    var date by mutableStateOf(departure.toLocalDate())
    var start by mutableStateOf(departure.toLocalTime())
    private val end = original.end?.let { Instant.ofEpochMilli(it).atZone(RailwayZone) }
    var arrival by mutableStateOf(end?.toLocalTime() ?: LocalTime.MIDNIGHT)
    var day by mutableIntStateOf(
        end?.let { ChronoUnit.DAYS.between(departure.toLocalDate(), it.toLocalDate()).toInt() } ?: 0
    )
    var seat by mutableStateOf(original.seat)
    var price by mutableStateOf(
        if (original.cents < 0) "" else BigDecimal.valueOf(original.cents.toLong(), 2).toPlainString()
    )

    private val cents: Int?
        get() = price.toBigDecimalOrNull()?.movePointRight(2)?.let {
            runCatching { it.intValueExact() }.getOrNull()
        }
    val priceValid get() = (original.cents < 0 && price.isBlank()) || (cents ?: -1) >= 0
    val valid get() = !arrivalRequired && origin.isNotBlank() && destination.isNotBlank() && priceValid &&
        (day > 0 || arrival >= start)

    fun ticket(): TrainTicket {
        // 保留订单号、车次及未在详情中展示的购票信息
        return original.copy(
            origin = origin.trim(),
            destination = destination.trim(),
            start = date.atTime(start).atZone(RailwayZone).toInstant().toEpochMilli(),
            end = date.plusDays(day.toLong()).atTime(arrival).atZone(RailwayZone).toInstant().toEpochMilli(),
            seat = seat,
            cents = cents ?: original.cents,
            estimated = original.estimated && cents == original.cents,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TicketEditor(draft: TicketDraft, modifier: Modifier = Modifier) {
    var dateOpen by remember { mutableStateOf(false) }
    var editingDeparture by remember { mutableStateOf<Boolean?>(null) }
    val gap = Arrangement.spacedBy(Spacing.Small)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.Default)) {
        Row(horizontalArrangement = gap) {
            AppTextField(
                value = draft.origin,
                onValueChange = { draft.origin = it },
                modifier = Modifier.weight(1f),
                label = "出发站",
                isError = draft.origin.isBlank(),
            )
            AppTextField(
                value = draft.destination,
                onValueChange = { draft.destination = it },
                modifier = Modifier.weight(1f),
                label = "到达站",
                isError = draft.destination.isBlank(),
            )
        }
        Row(horizontalArrangement = gap) {
            PickerField("出发时间", draft.start.format(DetailTime), Modifier.weight(1f)) {
                editingDeparture = true
            }
            PickerField(
                label = "到达时间",
                value = if (draft.arrivalRequired) "请选择" else draft.arrival.format(DetailTime),
                modifier = Modifier.weight(1f),
            ) { editingDeparture = false }
        }
        PickerField("出发日期", draft.date.format(DetailDate), Modifier.fillMaxWidth(), trailing = { ArrivalMenu(draft) },) {
            dateOpen = true
        }
        if (draft.arrivalRequired) {
            Text("未查到到达时间，请手动选择时刻和到达日", color = MaterialTheme.colorScheme.error)
        } else if (draft.day == 0 && draft.arrival < draft.start) {
            Text("到达时间早于出发时间，请调整到达日或时刻", color = MaterialTheme.colorScheme.error)
        }
        Row(horizontalArrangement = gap) {
            AppTextField(
                value = draft.seat,
                onValueChange = { draft.seat = it },
                label = "座位号",
                modifier = Modifier.weight(1f),
            )
            AppTextField(
                value = draft.price,
                onValueChange = { draft.price = it },
                label = "购票金额",
                modifier = Modifier.weight(1f),
                suffix = { Text("元") },
                isError = !draft.priceValid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        }
    }

    // 日期选择器按UTC午夜编码日期，写入车票时再应用铁路时区
    if (dateOpen) {
        val state = rememberDatePickerState(draft.date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            shape = MaterialTheme.shapes.extraExtraLarge,
            onDismissRequest = { dateOpen = false },
            dismissButton = { TextButton(onClick = { dateOpen = false }) { Text("取消") } },
            confirmButton = {
                TextButton(enabled = state.selectedDateMillis != null, onClick = {
                    state.selectedDateMillis?.let { draft.date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    dateOpen = false
                }) { Text("确定") }
            },
        ) { DatePicker(state) }
    }
    editingDeparture?.let { departure ->
        val time = if (departure) draft.start else draft.arrival
        val hour = rememberScrollFieldState(24, time.hour)
        val minute = rememberScrollFieldState(60, time.minute)
        // 使用Material默认的大号数字项，确认时直接读取滚动列的选中值
        AlertDialog(
            shape = MaterialTheme.shapes.extraExtraLarge,
            onDismissRequest = { editingDeparture = null },
            icon = { Symbol("\ue8b5") },
            title = { Text(if (departure) "出发时间" else "到达时间") },
            dismissButton = { TextButton(onClick = { editingDeparture = null }) { Text("取消") } },
            confirmButton = {
                TextButton(
                    onClick = {
                        val selected = LocalTime.of(hour.selectedOption, minute.selectedOption)
                        if (departure) draft.start = selected else {
                            draft.arrival = selected
                            draft.arrivalRequired = false
                        }
                        editingDeparture = null
                    },
                ) { Text("确定") }
            },
            text = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.Small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ScrollField(
                        state = hour,
                        contentDescription = "小时",
                        modifier = Modifier.weight(1f).height(ScrollFieldDefaults.ScrollFieldHeight),
                    )
                    Text(":", style = MaterialTheme.typography.displayMedium)
                    ScrollField(
                        state = minute,
                        contentDescription = "分钟",
                        modifier = Modifier.weight(1f).height(ScrollFieldDefaults.ScrollFieldHeight),
                    )
                }
            },
        )
    }
}

@Composable
internal fun PickerField(
    label: String,
    value: String,
    modifier: Modifier,
    trailing: (@Composable () -> Unit)? = null,
    hint: String = label,
    open: (() -> Unit)? = null,
) {
    val focus = LocalFocusManager.current
    val density = LocalDensity.current
    var trailingWidth by remember { mutableIntStateOf(0) }
    // 右侧菜单独立处理点击，字段其余区域打开选择器
    Box(modifier) {
        AppTextField(
            label = label,
            hint = hint,
            value = value,
            onValueChange = {},
            readOnly = true,
            modifier = Modifier.fillMaxWidth().focusProperties { canFocus = false },
            trailingIcon = if (trailing == null) null else {
                { Box(Modifier.onSizeChanged { trailingWidth = it.width }) { trailing() } }
            },
        )
        if (open != null) {
            Box(
                Modifier.matchParentSize()
                    .padding(end = with(density) { trailingWidth.toDp() })
                    .clickable(onClickLabel = label) {
                        focus.clearFocus()
                        open()
                    },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ArrivalMenu(draft: TicketDraft) {
    var expanded by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val itemColors = MenuDefaults.selectableItemColors(
        selectedContainerColor = scheme.primaryContainer,
        selectedTextColor = scheme.onPrimaryContainer,
        selectedLeadingIconColor = scheme.onPrimaryContainer,
    )
    Box {
        TextButton( { expanded = true } ) {
            Text(ArrivalOptions.getOrNull(draft.day) ?: "+${draft.day}", maxLines = 1, fontSize = MaterialTheme.typography.bodySmall.fontSize, fontWeight = FontWeight(400))
        }
        // 使用可选菜单项展示当前到达日
        DropdownMenuPopup(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuGroup(shapes = MenuDefaults.groupShapes()) {
                ArrivalOptions.forEachIndexed { index, label ->
                    SelectableDropdownMenuItem(
                        selected = index == draft.day,
                        shapes = MenuDefaults.itemShape(index, ArrivalOptions.size),
                        colors = itemColors,
                        text = { Text(label) },
                        selectedLeadingIcon = { Symbol("\ue876") },
                        onClick = {
                            draft.day = index
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}
