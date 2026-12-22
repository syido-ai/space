package com.syido_ai.com.ui.pages.ticket.component

import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import com.syido_ai.com.ui.component.ListField
import com.syido_ai.com.ui.component.ListFieldScope
import com.syido_ai.com.ui.component.Symbol
import com.syido_ai.com.ui.pages.ticket.data.TrainTicket
import com.syido_ai.com.ui.pages.ticket.data.PointsTicket
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val SameYearDate = DateTimeFormatter.ofPattern("M月d日")

@Composable
fun TicketItem(ticket: TrainTicket, isShort: Boolean, onClick: (() -> Unit) = {}) {
    TicketItem(ticket, null, isShort, onClick)
}

/** 导入时先显示已有的积分信息，时刻表返回后补齐时间 */
@Composable
internal fun TicketItem(
    ticket: TrainTicket?,
    pending: PointsTicket?,
    isShort: Boolean = false,
    onClick: (() -> Unit)? = null,
    titleSuffix: String = "",
    trailingContent: (@Composable () -> Unit)? = null,
) {
    // 无数据时保留两行占位，避免导入面板高度跳动
    val departure = ticket?.let { Instant.ofEpochMilli(it.start).atZone(RailwayZone) }
    val arrival = ticket?.end?.let { Instant.ofEpochMilli(it).atZone(RailwayZone) }
    val day = departure?.toLocalDate() ?: pending?.date
    val format = if (day?.year == LocalDate.now(RailwayZone).year) SameYearDate else DetailDate
    val date = day?.format(format) ?: "—"
    val origin = ticket?.origin ?: pending?.origin ?: "—"
    val destination = ticket?.destination ?: pending?.destination ?: "—"
    val code = ticket?.code ?: pending?.code ?: "—"
    val time = if (departure != null) {
        "${departure.format(DetailTime)}–${arrival?.format(DetailTime) ?: "--:--"}"
    } else "--:-- – --:--"
    ListFieldScope.TitledListItem(
        title = "$date $origin-$destination$titleSuffix",
        subtitle = "$code · $time",
        leadingContent = if (!isShort) { { Symbol("\uf3f1") } } else null,
        trailingContent = trailingContent,
        onClick = onClick ?: {}
    )
}

private val ExampleTicket = TrainTicket(
    orderId = "",
    start = LocalDateTime.of(2026, 1, 1, 10, 0).atZone(RailwayZone).toInstant().toEpochMilli(),
    code = "G000",
    origin = "上海",
    destination = "北京",
    end = LocalDateTime.of(2026, 1, 1, 11, 10).atZone(RailwayZone).toInstant().toEpochMilli(),
    status = "",
    type = "二等座",
    seat = "13车14F号",
    cents = 10_000,
)

@Preview
@Composable
private fun TicketItemPreview() {
    ListField {
        TicketItem(ExampleTicket, false)
    }
}
