package com.syido_ai.com.ui.pages.ticket.component

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.syido_ai.com.ui.pages.ticket.data.TrainTicket
import com.syido_ai.com.ui.theme.Spacing
import java.time.Duration

private val DashboardCorner = 32.dp
private val DashboardPressedCorner = 16.dp

/** 在票夹父容器观察按压，不接管分页器的触摸事件 */
internal class DashboardPressFeedback {
    var walletCoordinates: LayoutCoordinates? = null
    val cards = List(3) { Card() }

    class Card {
        var coordinates: LayoutCoordinates? = null
        val interaction = MutableInteractionSource()
    }

    suspend fun observe(scope: PointerInputScope) = with(scope) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val wallet = walletCoordinates?.takeIf { it.isAttached } ?: return@awaitEachGesture
            val position = wallet.localToRoot(down.position)
            val card = cards.firstOrNull {
                it.coordinates?.takeIf { coordinates -> coordinates.isAttached }
                    ?.boundsInRoot()?.contains(position) == true
            } ?: return@awaitEachGesture
            val coordinates = card.coordinates ?: return@awaitEachGesture
            val press = PressInteraction.Press(coordinates.localPositionOf(wallet, down.position))
            card.interaction.tryEmit(press)
            // 分页器接管拖动时取消按压，但不消费手势
            var released = false
            try {
                released = waitForUpOrCancellation() != null
            } finally {
                card.interaction.tryEmit(if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press))
            }
        }
    }
}

/** 从票夹车票统计行程、去重起终点和累计乘车时间 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun WalletDashboard(
    tickets: List<TrainTicket>,
    feedback: DashboardPressFeedback,
    modifier: Modifier = Modifier,
) {
    val completedTrips = remember(tickets) { tickets.filter { it.end != null } }
    val stations = remember(completedTrips) {
        completedTrips.flatMap { listOf(it.origin.trim(), it.destination.trim()) }
            .filter(String::isNotEmpty).toSet().size
    }
    val travelTime = remember(completedTrips) {
        val duration = Duration.ofMillis(completedTrips.sumOf { (requireNotNull(it.end) - it.start).coerceAtLeast(0) })
        val hours = duration.toHours()
        val minutes = duration.toMinutes() % 60
        if (hours > 0) "${hours}时${minutes}分" else "${minutes}分"
    }
    val colors = MaterialTheme.colorScheme
    MaterialExpressiveTheme(colorScheme = colors) {
        // 用整宽的行程指标和两个等宽指标突出数字层级
        Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.Small)) {
            DashboardMetric(
                "已记录行程", completedTrips.size.toString(), colors.primaryContainer, colors.onPrimaryContainer,
                feedback.cards[0],
                Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.Small)) {
                DashboardMetric(
                    "去过的车站", stations.toString(), colors.tertiaryContainer, colors.onTertiaryContainer,
                    feedback.cards[1],
                    Modifier.weight(1f),
                )
                DashboardMetric(
                    "在路上的时间", travelTime, colors.secondaryContainer, colors.onSecondaryContainer,
                    feedback.cards[2],
                    Modifier.weight(1.5f),
                )
            }
        }
    }
}

@Composable
private fun DashboardMetric(
    label: String,
    value: String,
    color: Color,
    contentColor: Color,
    feedback: DashboardPressFeedback.Card,
    modifier: Modifier,
) {
    val pressed by feedback.interaction.collectIsPressedAsState()
    val corner by animateDpAsState(if (pressed) DashboardPressedCorner else DashboardCorner, label = "看板圆角")
    // 只绘制按压反馈，触摸仍由票夹分页器处理
    Column(
        modifier.onGloballyPositioned { feedback.coordinates = it }
            .clip(RoundedCornerShape(corner))
            .background(color)
            .indication(feedback.interaction, ripple(color = contentColor))
            .padding(Spacing.MediumLarge),
    ) {
        Text(
            value,
            color = contentColor,
            style = if (value.length > 4) MaterialTheme.typography.headlineMedium
                else MaterialTheme.typography.displayMedium,
        )
        Text(label, color = contentColor, style = MaterialTheme.typography.titleSmall)
    }
}
