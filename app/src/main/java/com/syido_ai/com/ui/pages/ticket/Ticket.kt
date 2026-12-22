package com.syido_ai.com.ui.pages.ticket

import android.content.Context
import androidx.compose.animation.*
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.syido_ai.com.R
import com.syido_ai.com.ui.component.Symbol
import com.syido_ai.com.ui.component.VerticalSpacer
import com.syido_ai.com.ui.pages.ticket.component.Wallet
import com.syido_ai.com.ui.pages.ticket.data.TicketDb
import com.syido_ai.com.ui.pages.ticket.data.TrainTicket
import com.syido_ai.com.ui.pages.ticket.data.pointsSeat
import kotlinx.coroutines.flow.map
import com.syido_ai.com.ui.pages.ticket.component.LocalTicketBaseWeight
import com.syido_ai.com.ui.pages.ticket.component.LocalTicketSansSerif
import com.syido_ai.com.ui.pages.version.VersionPage
import com.syido_ai.com.ui.theme.Spacing
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.delay

import kotlinx.coroutines.flow.MutableStateFlow

private val ShadowOverlap = 32.dp
private val EmptyWalletActionAlignment = BiasAlignment(0f, 0.5f)
private const val WalletChromeDelayMillis = 500L
private const val PageTransitionMillis = 300
private const val DragScale = 0.4f
private const val HapticsPreference = "haptics"
private const val DashboardPreference = "dashboard"
private val TitleZone = ZoneId.of("Asia/Shanghai")

internal val accessRequested = MutableStateFlow(false)

@Composable
internal fun Ticket() {
    val context = LocalContext.current
    // 导入完成后由Room自动刷新卡包
    val rows = remember(context) {
        TicketDb.get(context).tickets().observe().map { tickets ->
            // 展示旧票时也统一座号格式
            tickets.asReversed().map { ticket ->
                val seat = pointsSeat(ticket.seat, ticket.type)
                if (seat == ticket.seat) ticket else ticket.copy(seat = seat)
            }
        }
    }
    val loadedTickets by rows.collectAsState(initial = null)
    // 界面从旧到新向下堆叠，首次打开定位到最新车票
    val tickets = loadedTickets ?: return
    val pager = rememberPagerState(initialPage = tickets.lastIndex.coerceAtLeast(0)) { tickets.size }
    val nav = rememberNavController()
    val scan = remember(context) { ScanSettings(context) }
    val font = viewModel<TicketFont>()
    val interactionPreferences = remember(context) {
        context.getSharedPreferences("ticket_interaction", Context.MODE_PRIVATE)
    }
    var hapticsEnabled by remember(interactionPreferences) {
        mutableStateOf(interactionPreferences.getBoolean(HapticsPreference, true))
    }
    var dashboardEnabled by remember(interactionPreferences) {
        mutableStateOf(interactionPreferences.getBoolean(DashboardPreference, false))
    }
    var prompt by rememberSaveable { mutableStateOf(false) }
    var showImportGuide by rememberSaveable { mutableStateOf(false) }
    val needsAccess by accessRequested.collectAsState()

    CompositionLocalProvider(
        LocalTicketSansSerif provides font.active,
        LocalTicketBaseWeight provides if (font.bold) FontWeight.Bold else FontWeight.Normal,
    ) {
        // 沿用PV页面前进左滑、返回右滑的转场
        NavHost(
            navController = nav,
            startDestination = "wallet",
            enterTransition = { slideIntoContainer(SlideDirection.Left, tween(PageTransitionMillis)) },
            exitTransition = { slideOutOfContainer(SlideDirection.Left, tween(PageTransitionMillis)) },
            popEnterTransition = { slideIntoContainer(SlideDirection.Right, tween(PageTransitionMillis)) },
            popExitTransition = { slideOutOfContainer(SlideDirection.Right, tween(PageTransitionMillis)) },
        ) {
            composable("wallet") {
                WalletPage(
                    tickets, pager, hapticsEnabled,
                    dashboardEnabled = dashboardEnabled,
                    scan = scan,
                    onScan = { nav.navigate("scan") },
                    onSettings = { nav.navigate("settings") },
                    onImportGuide = { showImportGuide = true },
                )
            }
            composable("scan") {
                ScanPage(scan, onExit = { nav.popBackStack() })
            }
            composable("settings") {
                TicketSettings(
                    scan = scan,
                    hapticsEnabled = hapticsEnabled,
                    onHapticsChange = { enabled ->
                        hapticsEnabled = enabled
                        interactionPreferences.edit().putBoolean(HapticsPreference, enabled).apply()
                    },
                    onMoreSettings = { nav.navigate("more-settings") },
                    onBack = { nav.navigateUp() },
                    onPermission = { prompt = true },
                    onStyle = { nav.navigate("style") },
                    onAbout = { nav.navigate("about") },
                    onImportGuide = { showImportGuide = true },
                    onTrash = { nav.navigate("trash") },
                )
            }
            composable("style") {
                TicketStyle(font) { nav.navigateUp() }
            }
            composable("more-settings") {
                TicketMoreSettings(
                    dashboardEnabled = dashboardEnabled,
                    onDashboardChange = { enabled ->
                        dashboardEnabled = enabled
                        interactionPreferences.edit().putBoolean(DashboardPreference, enabled).apply()
                    },
                    onBack = { nav.navigateUp() },
                )
            }
            composable("about") {
                VersionPage(onBack = { nav.navigateUp() })
            }
            composable("trash") {
                TicketTrash(onBack = { nav.navigateUp() }, onBatch = { nav.navigate("trash/$it") })
            }
            composable("trash/{batch}") { entry ->
                val batch = entry.arguments?.getString("batch")?.toLongOrNull() ?: return@composable
                TicketTrash(onBack = { nav.navigateUp() }, onBatch = {}, batch = batch)
            }
        }
    }
    if (showImportGuide) {
        TicketImportGuide(onDismiss = { showImportGuide = false })
    }
    if (needsAccess || prompt) {
        ImportPermissions {
            prompt = false
            accessRequested.value = false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WalletPage(
    tickets: List<TrainTicket>,
    pager: PagerState,
    hapticsEnabled: Boolean,
    dashboardEnabled: Boolean,
    scan: ScanSettings,
    onScan: () -> Unit,
    onSettings: () -> Unit,
    onImportGuide: () -> Unit,
) {
    var isRebounding by remember { mutableStateOf(false) }
    var toolbarReady by remember { mutableStateOf(false) }
    val scrolling = pager.isScrollInProgress
    LaunchedEffect(scrolling, isRebounding) {
        // 滚动或回弹会取消计时，停稳后再显示工具栏
        toolbarReady = false
        if (!scrolling && !isRebounding) {
            delay(WalletChromeDelayMillis)
            toolbarReady = true
        }
    }
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
        ),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.Small),
                    ) {
                        WalletTitle(tickets, pager)
                        if (tickets.isNotEmpty()) {
                            WalletPageCounter(pager.currentPage, tickets.size)
                        }
                    }
                },
                actions = {
                    ScanEntrance(scan, onScan)
                    IconButton(onClick = onSettings) { Symbol("\ue8b8", "设置") }
                },
            )
        },
    ) { padding ->
        if (tickets.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding).navigationBarsPadding()) {
                Text(
                    text = "点击右上角的按钮开始扫描纸质车票，或了解如何从12306导入车票信息",
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = Spacing.Default),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Button(
                    onClick = onImportGuide,
                    modifier = Modifier.align(EmptyWalletActionAlignment),
                ) { Text("了解如何从12306导入") }
            }
            return@Scaffold
        }
        // 在布局阶段读取标题栏实测高度，避免首帧使用零上边距
        val walletPadding = remember(padding) {
            object : PaddingValues by padding {
                override fun calculateTopPadding() =
                    (padding.calculateTopPadding() - ShadowOverlap).coerceAtLeast(0.dp)
            }
        }
        Wallet(
            tickets = tickets,
            pager = pager,
            dragScale = DragScale,
            hapticsEnabled = hapticsEnabled,
            dashboardEnabled = dashboardEnabled,
            showToolbar = toolbarReady && !scrolling && !isRebounding,
            onReboundChange = { isRebounding = it },
            modifier = Modifier.fillMaxSize().padding(walletPadding),
        )
    }
}

@Composable
private fun WalletPageCounter(page: Int, count: Int) {
    val current = (page + 1).coerceIn(1, count)
    Badge(
        containerColor = MaterialTheme.colorScheme.surfaceDim,
        modifier = Modifier.clip(CircleShape),
    ) {
        // 沿用PV页码的上下滑动和淡入淡出
        AnimatedContent(
            targetState = current,
            transitionSpec = {
                val direction = if (targetState > initialState) 1 else -1
                (slideInVertically { direction * it } + fadeIn()) togetherWith
                    (slideOutVertically { -direction * it } + fadeOut())
            },
            label = "当前车票页码",
        ) { value ->
            Text(
                "$value / $count",
                modifier = Modifier.padding(Spacing.Tiny),
                color = MaterialTheme.colorScheme.secondary,
            )
        }
    }
}

@Composable
private fun WalletTitle(tickets: List<TrainTicket>, pager: PagerState) {
    val start = tickets.getOrNull(pager.currentPage)?.start
    val month = remember(start) {
        start?.let { YearMonth.from(Instant.ofEpochMilli(it).atZone(TitleZone)) }
    }
    AnimatedContent(
        targetState = month,
        contentAlignment = Alignment.CenterStart,
        transitionSpec = {
            val from = initialState
            val to = targetState
            // 月份相同会复用当前标题，只有跨月才上下滚动
            if (from != null && to != null) {
                val direction = if (to > from) 1 else -1
                (slideInVertically { direction * it } + fadeIn()) togetherWith
                    (slideOutVertically { -direction * it } + fadeOut())
            } else {
                (fadeIn() togetherWith fadeOut()).using(null)
            }
        },
        label = "车票月份",
    ) { date ->
        if (date == null) {
            Text(stringResource(R.string.ticket), style = MaterialTheme.typography.headlineLarge)
        } else {
            val season = "冬春夏秋"[date.monthValue % 12 / 3]
            Text(
                "${date.year}年${date.monthValue}月 $season",
                style = MaterialTheme.typography.headlineSmall,
            )
        }
    }
}
