package com.syido_ai.com.ui.pages.ticket.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.activity.compose.BackHandler
import androidx.compose.animation.SplineBasedFloatDecayAnimationSpec
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.FloatDecayAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.EaseOutQuart
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.zIndex
import com.syido_ai.com.ui.pages.ticket.data.TrainTicket
import com.syido_ai.com.ui.theme.Spacing
import java.time.ZoneId
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

private val StackInset = 20.dp
private val StackTop = 64.dp
private val CardGap = 18.dp
private val EstimatedPeek = 56.dp
private const val StackSize = 3
private const val RearCards = StackSize - 1
private const val RearScaleStep = 0.045f
private val BackOffset = 11.dp
private val PullLimit = 80.dp
private const val EdgeDragScale = 0.5f
private const val StartBounceSpeed = 0.65f
private const val EndOverlapLimitPages = RearCards - 0.5f
private val EndBounce = BackOffset * RearCards
private val StartBounce = 64.dp
private val ShadowRadius = 18.dp
private val ShadowOffset = 4.dp
private val ShadowColor = Color.Black.copy(alpha = 0.18f)
private val ShadowMargin = 2.dp
private val TicketBorder = 0.7.dp
private val BorderHighlight = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.9f), Color.White.copy(alpha = 0.38f)),
)
private val Slide = tween<Float>(durationMillis = 650, easing = EaseOutQuart)
private const val DetailDurationMillis = 260
private val DetailStackPeek = 16.dp
private val ToolbarSpace = 80.dp
private val MinDetailHeight = 144.dp
private val DetailMotion = tween<Float>(DetailDurationMillis, easing = EaseOutQuart)
internal val RailwayZone = ZoneId.of("Asia/Shanghai")

/** dragScale控制拖动倍率，hapticsEnabled控制票卡触觉反馈 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun Wallet(
    tickets: List<TrainTicket>,
    pager: PagerState,
    dragScale: Float,
    hapticsEnabled: Boolean,
    dashboardEnabled: Boolean,
    showToolbar: Boolean,
    onReboundChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reportRebound by rememberUpdatedState(onReboundChange)
    if (tickets.isEmpty()) {
        LaunchedEffect(Unit) { reportRebound(false) }
        return
    }

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    var expandedTicket by remember { mutableStateOf<TrainTicket?>(null) }
    var savedTicket by remember { mutableStateOf<TrainTicket?>(null) }
    BackHandler(enabled = expandedTicket != null) { expandedTicket = null }
    var clickScroll by remember { mutableStateOf<Job?>(null) }
    val scrolling = pager.isScrollInProgress
    val focused = tickets.getOrNull(pager.settledPage)
    LaunchedEffect(scrolling, focused) {
        // 翻页或当前票变更时收起旧详情
        if (scrolling || expandedTicket != focused) expandedTicket = null
    }
    LaunchedEffect(savedTicket, tickets) {
        // 编辑出发时间可能改变排序，跟随更新后的车票
        val saved = savedTicket ?: return@LaunchedEffect
        val index = tickets.indexOf(saved)
        if (index >= 0) {
            if (pager.settledPage != index) pager.scrollToPage(index)
            expandedTicket = saved
            savedTicket = null
        }
    }
    LaunchedEffect(pager, hapticsEnabled, haptics) {
        if (!hapticsEnabled) return@LaunchedEffect
        // 点按已触发反馈，仅为手势翻页补充短促的触感
        snapshotFlow { pager.currentPage }.drop(1).collect {
            if (pager.isScrollInProgress && clickScroll?.isActive != true) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
            }
        }
    }
    val decay = remember(density) { SplineBasedFloatDecayAnimationSpec(density) }
    val regularFling = PagerDefaults.flingBehavior(
        state = pager,
        pagerSnapDistance = remember(tickets.size) { PagerSnapDistance.atMost(tickets.size) },
    )
    val dashboardFeedback = remember { DashboardPressFeedback() }
    BoxWithConstraints(
        modifier.clipToBounds()
            .onGloballyPositioned { dashboardFeedback.walletCoordinates = it }
            .pointerInput(dashboardEnabled) {
                if (dashboardEnabled) dashboardFeedback.observe(this)
            },
    ) {
        // 展开票保留完整票高和间距
        val width = (maxWidth - StackInset * 2).coerceAtLeast(0.dp)
        val outline = ticketOutline(width)
        val travel = width / TicketAspectRatio + CardGap
        // 首次测量后锁定折叠步长，避免后续站名换行引起滑动位置跳变
        var measuredPeek by remember(width, density) { mutableFloatStateOf(0f) }
        val foldedStep = with(density) {
            if (measuredPeek > 0f) measuredPeek.toDp() else EstimatedPeek
        }
        val pageStep = foldedStep / dragScale
        val pageStepPx = with(density) { pageStep.roundToPx() }
        val stride = with(density) { travel.roundToPx().toFloat() }
        val endBounceSpeed = with(density) { (foldedStep.toPx() / stride).coerceIn(0.01f, 1f) }
        val fling = remember(pager, regularFling, decay, density, endBounceSpeed) {
            with(density) {
                WalletFling(pager, regularFling, decay, StartBounce.toPx(), EndBounce.toPx(), endBounceSpeed)
            }
        }
        val viewportHeight = maxHeight
        val top = minOf(StackTop, (viewportHeight - travel).coerceAtLeast(0.dp))
        val bottom = with(density) {
            // 先按实际像素对齐页高和内边距，末张票才能停在相同位置
            (viewportHeight.roundToPx() - top.roundToPx() - pageStepPx).coerceAtLeast(0).toDp()
        }
        val safeBottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
        val visibleDetailCards = (tickets.lastIndex - pager.settledPage).coerceIn(0, StackSize)
        val detailStackHeight = DetailStackPeek * visibleDetailCards
        // 矮屏时给可滚动的详情预留最小高度
        val bottomClearance = maxOf(safeBottom, detailStackHeight)
        val detailBottom = viewportHeight - bottomClearance - ToolbarSpace
        val detailTop = minOf(top + travel, (detailBottom - MinDetailHeight).coerceAtLeast(0.dp))
        val detailLimit = (detailBottom - detailTop).coerceAtLeast(1.dp)
        fun toggleDetails(ticket: TrainTicket) {
            if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            expandedTicket = ticket.takeIf { expandedTicket == null && detailLimit > 0.dp }
        }
        val detailStackTop = with(density) {
            (viewportHeight - top - detailStackHeight).toPx()
        }
        val detailPeekPx = with(density) { DetailStackPeek.toPx() }
        val offscreenStackTop = with(density) {
            (viewportHeight - top + ShadowRadius).toPx()
        }
        val detailProgress = animateFloatAsState(
            targetValue = if (expandedTicket != null && detailLimit > 0.dp) 1f else 0f,
            animationSpec = DetailMotion,
            label = "下方车票压叠",
        )
        val stackMoving by remember(detailProgress) {
            derivedStateOf { detailProgress.value > 0f }
        }
        val peek = with(density) { foldedStep.toPx() }
        val peeks = remember(width, density) { mutableStateMapOf<Int, Float>() }

        val bounce = remember(pager, stride, scope, density) {
            WalletBounce(
                topLimit = stride,
                bottomLimit = with(density) { PullLimit.toPx() },
                scope = scope,
                pager = pager,
            )
        }
        val back = with(density) { BackOffset.toPx() }
        LaunchedEffect(bounce, fling) {
            snapshotFlow { bounce.displacement != 0f || fling.isRebounding }
                .collect { reportRebound(it) }
        }
        val edgeStep = with(density) { PullLimit.toPx() / RearCards }
        // 阴影只随尺寸变化，滑动时复用同一组画刷和圆角轮廓
        val fullShadow = remember(width) { ticketShadow(width, stacked = false) }
        val stackedShadow = remember(width) { ticketShadow(width, stacked = true) }

        // 连续页距直接决定展开量，后一张跟随前一张的站名区移动
        fun stackY(index: Int, distance: Float, frontMotion: Float): Float {
            if (distance <= 0f) return distance.coerceAtLeast(-RearCards.toFloat()) * back
            // 惯性期间沿用折叠卡的位移比例，停稳后再恢复展开间距
            val entryPeek = peeks[index - 1] ?: peek
            val frontStep = stride + (entryPeek - stride) * frontMotion
            if (distance <= 1f) return distance * frontStep
            var y = frontStep
            var remaining = distance - 1f
            var previous = index - 1
            while (remaining > 0f && previous >= 0) {
                y += (peeks[previous] ?: peek) * minOf(remaining, 1f)
                previous--
                remaining -= 1f
            }
            return y + remaining.coerceAtLeast(0f) * peek
        }

        val stackedPages = ((viewportHeight - top - travel) / foldedStep).toInt()
        val pagerPages = (bottom / pageStep).toInt()
        VerticalPager(
            state = pager,
            userScrollEnabled = expandedTicket == null && !stackMoving,
            modifier = Modifier.fillMaxSize().nestedScroll(bounce).drawWithContent {
                // 等首张票的露出高度写入分页布局后再绘制
                val measuredPageSize = with(density) { (measuredPeek.toDp() / dragScale).roundToPx() }
                if (measuredPageSize > 0 && pager.layoutInfo.pageSize == measuredPageSize) {
                    drawContent()
                }
            },
            contentPadding = PaddingValues(top = top, bottom = bottom),
            pageSize = PageSize.Fixed(pageStep),
            // 分页器已测量底部留白区域内的页面，仅补齐堆叠后多露出的票
            beyondViewportPageCount = minOf(tickets.lastIndex, maxOf(StackSize, stackedPages - pagerPages + 3)),
            flingBehavior = fling,
            overscrollEffect = null,
        ) { index ->
            val ticket = tickets[index]
            val lastCard = index == tickets.lastIndex
            val firstCard = index == 0
            val adjustEdgeMotion = abs(fling.approachPages) > 1f && !fling.isRebounding &&
                if (fling.isForwardFling) lastCard else firstCard && fling.isBackwardFling
            val useFoldedMotion = when {
                adjustEdgeMotion -> true
                lastCard -> false
                else -> fling.isForwardFling && index == pager.currentPage
            }
            val frontMotion by animateFloatAsState(
                targetValue = if (useFoldedMotion) 1f else 0f,
                animationSpec = if (adjustEdgeMotion) snap() else tween(90),
                label = "前排票面惯性位移",
            )
            // 展开票和上方两张票使用居中投影，仅下方票逐渐转为上投影
            fun stackDistance(page: Float = pager.getOffsetDistanceInPages(index)): Float {
                // 将边缘回弹作用于卡片间的相对位置
                val pull = bounce.displacement
                val step = if (pull < 0f) edgeStep else stride
                val endFling = fling.overshoot.coerceAtLeast(0f) / back
                val rebound = (pull / step - endFling)
                    .coerceAtLeast(-EndOverlapLimitPages)
                // 固定最靠后的可见卡片，前排向它收拢
                if (rebound >= 0f) return page + rebound
                val rear = minOf(pager.currentPage, RearCards).toFloat()
                return page + (page + rear).coerceAtLeast(0f) * rebound / RearCards
            }
            val report = remember(index, width, density) {
                { value: Float ->
                    if (measuredPeek == 0f) measuredPeek = value
                    peeks[index] = value
                }
            }
            CompositionLocalProvider(LocalTicketPeek provides report) {
                TicketWidget(
                    from = ticket.origin,
                    to = ticket.destination,
                    code = ticket.code,
                    seat = ticket.seat,
                    type = ticket.type,
                    price = ticket.cents / 100f,
                    estimated = ticket.estimated,
                    startTime = ticket.start,
                    endTime = ticket.end ?: 0L,
                    modifier = Modifier
                        .zIndex(index.toFloat())
                        .padding(horizontal = StackInset)
                        .fillMaxWidth()
                        .wrapContentHeight(Alignment.Top, unbounded = true)
                        .graphicsLayer {
                            // 仅替换分页器的视觉位置，手势和页码仍由Pager管理
                            val page = pager.getOffsetDistanceInPages(index)
                            val distance = stackDistance(page)
                            // 首张单独回弹，其余票保持原位
                            val firstCardInertia = if (index == 0) {
                                (-fling.overshoot).coerceAtLeast(0f)
                            } else 0f
                            val towardStart = firstCard && page < 0f
                            val edgeDistance = if (towardStart) -page else page
                            val approach = abs(fling.approachPages)
                            val adjustsThisEdge = if (towardStart) {
                                fling.approachPages < 0f
                            } else {
                                lastCard && fling.approachPages > 0f
                            }
                            val stackedY = stackY(index, distance, if (lastCard) 0f else frontMotion)
                            // 平摊首尾卡的接近位移，保留原来的起点、落点和回弹轨迹
                            val edgeOffset = if (adjustsThisEdge && !fling.isRebounding &&
                                approach > 1f && edgeDistance > 0f && edgeDistance < approach
                            ) {
                                val extra = edgeDistance.coerceAtMost(1f) - edgeDistance / approach
                                val range = if (towardStart) back else (peeks[index - 1] ?: peek) - stride
                                range * extra * frontMotion
                            } else 0f
                            // 最靠近详情的三张票在底部逐层露边，其余退到屏幕外
                            val detailOffset = if (index > pager.settledPage) {
                                val layer = index - pager.settledPage - 1
                                val targetY = if (layer < visibleDetailCards) {
                                    detailStackTop + layer * detailPeekPx
                                } else {
                                    offscreenStackTop
                                }
                                (targetY - stackedY) * detailProgress.value
                            } else 0f
                            translationY = stackedY + edgeOffset + firstCardInertia + detailOffset - page * pageStepPx
                            transformOrigin = TransformOrigin(0.5f, 0f)
                            val depth = (-distance).coerceIn(0f, RearCards.toFloat())
                            scaleX = 1f - depth * RearScaleStep
                            scaleY = scaleX
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                            // 展开票和两张后排票共三张，退出时与最后一层重合
                            val visiblePage = if (bounce.displacement < 0f || fling.overshoot > 0f) page else distance
                            alpha = if (visiblePage <= -StackSize) 0f else 1f
                        }
                        .dropShadow(outline) {
                            radius = ShadowRadius.toPx()
                            brush = stackedShadow
                            val weight = stackDistance().coerceIn(0f, 1f)
                            offset = Offset(0f, -ShadowOffset.toPx() * weight)
                            alpha = weight
                        }
                        .dropShadow(outline) {
                            radius = ShadowRadius.toPx()
                            brush = fullShadow
                            val distance = stackDistance()
                            val weight = 1f - distance.coerceIn(0f, 1f)
                            offset = Offset(0f, -ShadowOffset.toPx() * (1f - weight))
                            // 末层重合期间线性淡出旧票投影，避免移除时阴影突然减半
                            alpha = weight * (StackSize + distance).coerceIn(0f, 1f)
                        }
                        .border(TicketBorder, BorderHighlight, outline)
                        .clickable(
                            enabled = index == pager.settledPage || (expandedTicket == null && !stackMoving),
                            interactionSource = null,
                            indication = null,
                        ) {
                            if (!pager.isScrollInProgress && index == pager.settledPage) {
                                toggleDetails(ticket)
                            } else {
                                if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                                expandedTicket = null
                                clickScroll = scope.launch { pager.focusTicket(index) }
                            }
                        },
                )
            }
        }

        val dashboardHeight = viewportHeight - (top + travel) - safeBottom
        AnimatedVisibility(
            visible = dashboardEnabled && dashboardHeight > 0.dp && pager.settledPage == tickets.lastIndex &&
                !pager.isScrollInProgress && !stackMoving && expandedTicket == null,
            modifier = Modifier.offset(y = top + travel)
                .padding(horizontal = StackInset)
                .fillMaxWidth(),
            enter = fadeIn(DetailMotion),
            exit = fadeOut(DetailMotion),
        ) {
            WalletDashboard(
                tickets,
                dashboardFeedback,
                // 看板不拦截手势，下面的分页器仍处理整块区域的拖动
                Modifier.fillMaxWidth().heightIn(max = dashboardHeight.coerceAtLeast(1.dp)).clipToBounds(),
            )
        }

        AnimatedContent(
            targetState = expandedTicket,
            modifier = Modifier.offset(y = detailTop)
                .padding(horizontal = StackInset)
                .fillMaxWidth(),
            transitionSpec = {
                // 详情从票面下方短距离滑入，收起时随淡出落回
                val enter = fadeIn(DetailMotion) + slideInVertically(tween(DetailDurationMillis, easing = EaseOutQuart)) { it / 8 }
                val exit = fadeOut(DetailMotion) + slideOutVertically(tween(DetailDurationMillis, easing = EaseOutQuart)) { it / 8 }
                (enter togetherWith exit).using(null)
            },
            label = "车票详情",
        ) { ticket ->
            if (ticket != null && detailLimit > 0.dp) {
                Surface(
                    modifier = Modifier.fillMaxWidth().heightIn(max = detailLimit),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    val content = Modifier.fillMaxWidth()
                        .verticalScroll(rememberScrollState(), overscrollEffect = null)
                        .padding(Spacing.Default)
                    Box(Modifier.animateContentSize()) { TicketInfo(ticket, content) }
                }
            }
        }
        AnimatedVisibility(
            visible = showToolbar && expandedTicket != null,
            modifier = Modifier.align(Alignment.BottomEnd)
                .padding(end = StackInset, bottom = bottomClearance + Spacing.Small),
            enter = fadeIn(DetailMotion),
            exit = fadeOut(DetailMotion),
        ) {
            if (focused != null) {
                TicketActions(
                    ticket = focused,
                    enabled = showToolbar && expandedTicket == focused,
                    onSaved = { savedTicket = it },
                    onTrashed = { expandedTicket = null },
                )
            }
        }
    }
}

private suspend fun PagerState.focusTicket(index: Int) {
    scroll {
        if (index !in 0 until pageCount) return@scroll
        updateTargetPage(index)
        // 票面视觉堆叠不影响实际页距，按固定页距滑动并精确落在目标页
        val distance = getOffsetDistanceInPages(index) * layoutInfo.pageSize
        var consumed = 0f
        animate(0f, distance, animationSpec = Slide) { value, _ ->
            consumed += scrollBy(value - consumed)
        }
        if (index < pageCount) updateCurrentPage(index, 0f)
    }
}

/** 按阴影位图的实际范围渐隐，避免模糊在外沿突然截止 */
private fun ticketOutline(width: Dp) = RoundedCornerShape(width * (12f / 300f))

/** 为独立预览票面应用首页展开票的边框和投影，width为票面宽度 */
@Composable
internal fun Modifier.ticketPreviewFrame(width: Dp): Modifier {
    if (width <= 0.dp) return this
    val outline = remember(width) { ticketOutline(width) }
    val shadow = remember(width) { ticketShadow(width, stacked = false) }
    // 使用展开票的居中投影和浅色描边
    return dropShadow(outline) {
        radius = ShadowRadius.toPx()
        brush = shadow
    }.border(TicketBorder, BorderHighlight, outline)
}

private fun ticketShadow(width: Dp, stacked: Boolean): Brush {
    val bitmapWidth = width + ShadowRadius * 2
    val bitmapHeight = width / TicketAspectRatio + ShadowRadius * 2
    // 让左右侧影在圆角外自然淡出，避免相邻票的侧影形成深色竖线
    val side = ShadowMargin / bitmapWidth
    val inner = ShadowRadius / bitmapWidth
    val horizontal = Brush.horizontalGradient(
        side to Color.Transparent,
        inner to Color.Black,
        1f - inner to Color.Black,
        1f - side to Color.Transparent,
    )
    val start = ShadowMargin / bitmapHeight
    val peak = ShadowRadius / bitmapHeight
    val fade = if (stacked) minOf(1f - peak, (ShadowRadius + ShadowOffset) / bitmapHeight) else 1f - peak
    val end = if (stacked) minOf(1f - start, fade + EstimatedPeek / bitmapHeight) else 1f - start
    val vertical = Brush.verticalGradient(
        start to Color.Transparent,
        peak to ShadowColor,
        fade to ShadowColor,
        end to Color.Transparent,
    )
    return Brush.composite(vertical, horizontal, BlendMode.DstIn)
}

/** 末张的惯性由卡片堆叠消化，Pager停在实际边界 */
private class WalletFling(
    private val pager: PagerState,
    private val regular: TargetedFlingBehavior,
    private val decay: FloatDecayAnimationSpec,
    private val startBounceLimit: Float,
    private val endBounceLimit: Float,
    private val endBounceSpeed: Float,
) : TargetedFlingBehavior {
    var overshoot by mutableFloatStateOf(0f)
        private set
    var isRebounding by mutableStateOf(false)
        private set
    var isForwardFling by mutableStateOf(false)
        private set
    var isBackwardFling by mutableStateOf(false)
        private set
    var approachPages by mutableFloatStateOf(0f)
        private set

    override suspend fun ScrollScope.performFling(
        initialVelocity: Float,
        onRemainingDistanceUpdated: (Float) -> Unit,
    ): Float {
        val step = pager.layoutInfo.pageSize.toFloat()
        val forward = initialVelocity > 0f
        val direction = if (forward) 1f else -1f
        val page = pager.currentPage + pager.currentPageOffsetFraction
        val lastPage = pager.pageCount - 1
        val remaining = (if (forward) lastPage - page else page) * step
        val predicted = abs(decay.getTargetValue(0f, initialVelocity))
        approachPages = 0f
        if (remaining <= 0f || predicted < remaining || initialVelocity == 0f) {
            isForwardFling = forward && remaining > 0f
            isBackwardFling = initialVelocity < 0f && remaining > 0f
            return try {
                with(regular) {
                    this@performFling.performFling(initialVelocity) { distance ->
                        // 确认Pager吸附到首尾时记录接近距离
                        val edgeOffset = pager.getOffsetDistanceInPages(if (forward) lastPage else 0)
                        if (initialVelocity != 0f && approachPages == 0f && abs(edgeOffset) > 1f &&
                            abs(distance - edgeOffset * step) < step / 2f
                        ) {
                            approachPages = edgeOffset.coerceIn(-2f, 2f)
                        }
                        onRemainingDistanceUpdated(distance)
                    }
                }
            } finally {
                isForwardFling = false
                isBackwardFling = false
            }
        }

        fun timeAt(distance: Float): Long {
            if (distance <= 0f) return 0L
            var low = 0L
            var high = decay.getDurationNanos(0f, initialVelocity)
            while (high - low > 1L) {
                val middle = low + (high - low) / 2L
                if (abs(decay.getValueFromNanos(middle, 0f, initialVelocity)) < distance) {
                    low = middle
                } else {
                    high = middle
                }
            }
            return high
        }

        // Pager沿原惯性运行，首尾变速只发生在卡面位置计算中
        val hitTime = timeAt(remaining)
        val millis = (hitTime / 1_000_000L).toInt().coerceAtLeast(1)
        var moved = 0f
        approachPages = direction * (remaining / step).coerceAtMost(2f)
        isForwardFling = forward
        isBackwardFling = !forward
        try {
            animate(0f, 1f, animationSpec = tween(millis, easing = LinearEasing)) { progress, _ ->
                val time = (hitTime * progress.toDouble()).toLong()
                val target = if (progress >= 1f) remaining else {
                    abs(decay.getValueFromNanos(time, 0f, initialVelocity)).coerceAtMost(remaining)
                }
                moved += scrollBy((target - moved) * direction) * direction
                onRemainingDistanceUpdated(remaining - target)
            }
            val edgeVelocity = abs(decay.getVelocityFromNanos(hitTime, 0f, initialVelocity)) *
                if (forward) endBounceSpeed else StartBounceSpeed
            val limit = if (forward) endBounceLimit else startBounceLimit
            isRebounding = true
            animate(
                initialValue = 0f,
                targetValue = 0f,
                initialVelocity = edgeVelocity.coerceAtMost(limit * 20f),
                animationSpec = spring(),
            ) { value, _ ->
                overshoot = direction * value.coerceIn(0f, limit)
            }
        } finally {
            // 手指打断动画时清除额外位移
            overshoot = 0f
            isRebounding = false
            isForwardFling = false
            isBackwardFling = false
        }
        return 0f
    }
}

/** 将边界拖动转为卡片之间的相对位移 */
private class WalletBounce(
    private val topLimit: Float,
    private val bottomLimit: Float,
    private val scope: CoroutineScope,
    private val pager: PagerState,
) : NestedScrollConnection {
    private var pull = 0f
    private var release: Job? = null
    var displacement by mutableFloatStateOf(0f)
        private set

    private fun drag(delta: Float) {
        release?.cancel()
        // 首尾共用固定倍率和边界限位
        pull = (pull + delta).coerceIn(-bottomLimit / EdgeDragScale, topLimit / EdgeDragScale)
        displacement = pull * EdgeDragScale
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        if (pull * available.y < 0f) {
            // 反向拖动先抵消拉伸，剩余距离交给分页器
            val consumed = available.y.coerceIn(minOf(-pull, 0f), maxOf(-pull, 0f))
            drag(consumed)
            return Offset(0f, consumed)
        }
        return Offset.Zero
    }

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (source != NestedScrollSource.UserInput || available.y == 0f) return Offset.Zero
        // 只接收分页器在边界无法滚动的距离
        if (available.y > 0f && pager.canScrollBackward) return Offset.Zero
        if (available.y < 0f && pager.canScrollForward) return Offset.Zero
        drag(available.y)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (pull == 0f) return Velocity.Zero
        // 保留松手速度并限制惯性，避免回弹越过下一张票
        val fromTop = pull > 0f
        val limit = if (fromTop) topLimit else bottomLimit
        val speed = available.y * EdgeDragScale
        pull = 0f
        release = scope.launch {
            animate(
                initialValue = displacement,
                targetValue = 0f,
                initialVelocity = speed.coerceIn(-limit * 5f, limit * 5f),
                animationSpec = spring(),
            ) { value, _ ->
                // 禁止越过零点，避免第二张票被当作下一页提前上移
                displacement = if (fromTop) value.coerceIn(0f, topLimit) else value.coerceIn(-bottomLimit, 0f)
            }
        }
        return Velocity(0f, available.y)
    }
}
