package com.syido_ai.com.ui.pages.ticket.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.syido_ai.com.ui.pages.ticket.data.TrainTicket
import com.syido_ai.com.ui.theme.Spacing
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

internal val DetailDate = DateTimeFormatter.ofPattern("yyyy年M月d日")
internal val DetailTime = DateTimeFormatter.ofPattern("HH:mm")

/** 使用同一张票的出发、到达和购票数据渲染展开详情 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TicketInfo(ticket: TrainTicket, modifier: Modifier = Modifier) {
    val departure = Instant.ofEpochMilli(ticket.start).atZone(RailwayZone)
    val arrival = ticket.end?.let { Instant.ofEpochMilli(it).atZone(RailwayZone) }
    val days = arrival?.let { ChronoUnit.DAYS.between(departure.toLocalDate(), it.toLocalDate()) } ?: 0L
    val price = if (ticket.cents < 0) "" else
        BigDecimal.valueOf(ticket.cents.toLong(), 2).toPlainString().removeSuffix("0")

    @Composable
    fun InfoWidget(title: String, value: String, modifier: Modifier = Modifier, extras: String? = null) {
        // 附加标记用于显示跨日或金额单位
        Column(modifier) {
            Text(title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            Row {
                Text(value, style = MaterialTheme.typography.bodyLarge)
                if (extras != null) Text(extras, style = MaterialTheme.typography.bodySmallEmphasized)
            }
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(Spacing.Default),
    ) {
        Row {
            InfoWidget("出发站", ticket.origin, Modifier.weight(1f))
            InfoWidget("到达站", ticket.destination, Modifier.weight(1f))
        }
        Row {
            InfoWidget("出发时间", departure.format(DetailTime), Modifier.weight(1f))
            InfoWidget(
                "到达时间",
                arrival?.format(DetailTime) ?: "--:--",
                Modifier.weight(1f),
                extras = if (days > 0) "+$days" else null,
            )
        }

        InfoWidget("出发日期", departure.format(DetailDate))

        Row {
            InfoWidget("座位号", ticket.seat + ticket.type, Modifier.weight(1f))
            InfoWidget(if (ticket.estimated) "估算票价" else "购票金额", price, Modifier.weight(1f))
        }
    }
}

@Preview
@Composable
fun TicketInfoPreview() {
    // 保留独立预览所需的示例车票
    Surface {
        TicketInfo(
            TrainTicket(
                orderId = "",
                start = LocalDateTime.of(2026, 10, 1, 10, 0).atZone(RailwayZone).toInstant().toEpochMilli(),
                code = "G1234",
                origin = "广州南",
                destination = "深圳北",
                end = LocalDateTime.of(2026, 10, 1, 11, 0).atZone(RailwayZone).toInstant().toEpochMilli(),
                status = "",
                type = "硬卧",
                seat = "11车16下铺",
                cents = 10_000,
            ),
        )
    }
}
