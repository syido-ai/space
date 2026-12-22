package com.syido_ai.com.ui.pages.ticket

import androidx.compose.ui.graphics.toArgb
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.setViewTreeOnBackPressedDispatcherOwner
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.style.TextAlign
import com.syido_ai.com.ui.component.ListField
import com.syido_ai.com.ui.pages.ticket.component.PickerField
import com.syido_ai.com.ui.pages.ticket.component.TicketItem
import com.syido_ai.com.ui.pages.ticket.data.PointsTicket
import com.syido_ai.com.ui.pages.ticket.data.TrainTicket
import androidx.lifecycle.*
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.syido_ai.com.ui.component.VerticalSpacer
import com.syido_ai.com.ui.theme.SpaceTheme
import com.syido_ai.com.ui.theme.Spacing
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay

/** 独立显示导入面板、遮罩和生日弹窗 */
@RequiresApi(34)
internal class ImportSheet(
    context: TicketService,
    private val onClose: () -> Unit,
    private val onWallet: () -> Unit,
) : SavedStateRegistryOwner, OnBackPressedDispatcherOwner {
    val importSessionId: String = UUID.randomUUID().toString()
    override val onBackPressedDispatcher = OnBackPressedDispatcher()
    private val view = ComposeView(context)
    private val window = TicketWindow(context, view)
    private var yielding = false
    private var disposed = false
    private val registry = SavedStateRegistryController.create(this)
    override val lifecycle = LifecycleRegistry(this)
    override val savedStateRegistry get() = registry.savedStateRegistry
    var status by mutableStateOf("正在识别12306页面")
    var latest by mutableStateOf<TrainTicket?>(null)
    var pending by mutableStateOf<PointsTicket?>(null)
    var total by mutableIntStateOf(0)
    var recognized by mutableIntStateOf(0)
    var imported by mutableIntStateOf(0)
    var duplicates by mutableIntStateOf(0)
    var stopped by mutableStateOf(false)
    var onStop by mutableStateOf<(() -> Unit)?>(null)
    var onRetry by mutableStateOf<(() -> Unit)?>(null)
    var finished by mutableStateOf(false)
    var success by mutableStateOf(false)
    private val preferences = context.getSharedPreferences("ticket_interaction", android.content.Context.MODE_PRIVATE)
    private val birthdayKey = "birthday_epoch_day"
    private val birthday = CompletableDeferred<LocalDate>()
    private val savedBirthday = if (preferences.contains(birthdayKey)) {
        LocalDate.ofEpochDay(preferences.getLong(birthdayKey, 0L))
    } else null
    private var editing by mutableStateOf(false)
    private var choosingBirthday by mutableStateOf(false)

    suspend fun askBirthday(): LocalDate {
        editing = false
        choosingBirthday = true
        return birthday.await()
    }

    fun show() {
        // 服务没有Activity提供的视图树生命周期，随悬浮窗创建和销毁
        registry.performRestore(null)
        lifecycle.currentState = Lifecycle.State.CREATED
        view.setViewTreeLifecycleOwner(this)
        view.setViewTreeSavedStateRegistryOwner(this)
        view.setViewTreeOnBackPressedDispatcherOwner(this)
        view.setContent { SpaceTheme { OverlayContent() } }
        window.show()
        lifecycle.currentState = Lifecycle.State.RESUMED
    }

    /** 根据面板实际位置确定可滑动区域 */
    fun panelTop(): Int? {
        if (yielding || !view.isLaidOut) return null
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        return location[1]
    }

    /** 仅在需要让出手势区域时隐藏窗口 */
    suspend fun <T> withTapArea(action: suspend () -> T): T {
        if (yielding) return action()
        yielding = true
        window.hide(true)
        return try {
            delay(PagePollMillis)
            action()
        } finally {
            yielding = false
            if (!disposed) window.hide(false)
        }
    }

    fun dispose() {
        if (disposed) return
        // 先释放悬浮窗，再停止重组
        disposed = true
        window.release()
        view.disposeComposition()
        if (lifecycle.currentState != Lifecycle.State.INITIALIZED) {
            lifecycle.currentState = Lifecycle.State.DESTROYED
        }
    }

    @Composable
    private fun OverlayContent() {
        var shown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { shown = true }
        val dim by animateFloatAsState(if (shown) 0.48f else 0f, label = "导入遮罩")
        val modal = choosingBirthday && editing
        // 复用主题遮罩色，背景透明度由独立窗口控制
        val color = MaterialTheme.colorScheme.scrim.toArgb()
        SideEffect { window.update(modal, color, dim) }
        Box(if (modal) Modifier.fillMaxSize() else Modifier.fillMaxWidth()) {
            Box(Modifier.align(Alignment.BottomCenter)) { Sheet() }
            if (modal) {
                val cancel: () -> Unit = { editing = false }
                Box(
                    Modifier.fillMaxSize()
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = cancel,
                        ),
                )
                Box(Modifier.align(Alignment.Center).padding(Spacing.Default).widthIn(max = 360.dp)) {
                    BirthdayPicker(savedBirthday, cancel)
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Sheet() {
        // 悬浮窗按内容高度布局，抵消BottomSheet按屏幕高度计算的展开偏移
        val state = rememberBottomSheetState(
            initialValue = SheetValue.Expanded,
            enabledValues = setOf(SheetValue.Expanded, SheetValue.Hidden),
        )
        BottomSheet(
            state = state,
            onDismissRequest = onClose,
            backHandlerEnabled = false,
            modifier = Modifier.layout { measurable, constraints ->
                val sheet = measurable.measure(constraints)
                layout(sheet.width, sheet.height) {
                    sheet.placeRelative(0, sheet.height - constraints.maxHeight)
                }
            },
        ) {
            if (choosingBirthday) BirthdayPrompt() else Content()
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun BirthdayPrompt() {
        // 点击字段才展开日历，已保存的生日可以直接继续
        val saved = savedBirthday
        Column(
            Modifier.fillMaxWidth().padding(Spacing.Default),
            verticalArrangement = Arrangement.spacedBy(Spacing.Small),
        ) {
            Text("出生日期", style = MaterialTheme.typography.titleLarge)
            Text("在12306购票时，不同年龄的乘客积分不相同，为了准确计算票价，我们需要你提供出生日期。日期只会保存在本设备上，不会对外发送。")
            PickerField(
                label = "出生日期",
                value = saved?.format(DateTimeFormatter.ofPattern("yyyy年M月d日")).orEmpty(),
                modifier = Modifier.fillMaxWidth(),
                hint = "输入你的生日",
                open = { editing = true },
            )
            if (saved != null) {
                Button(
                    onClick = { finishBirthday(saved) },
                    modifier = Modifier.align(Alignment.End),
                ) { Text("继续") }
            } else {
                VerticalSpacer(Spacing.Default)
            }
        }
    }

    private fun finishBirthday(date: LocalDate) {
        editing = false
        choosingBirthday = false
        birthday.complete(date)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun BirthdayPicker(saved: LocalDate?, cancel: () -> Unit) {
        // 日期选择器使用UTC零点，避免跨时区时生日偏移
        val today = remember { LocalDate.now() }
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = saved?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
            yearRange = 1900..today.year,
            selectableDates = remember {
                object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                        utcTimeMillis <= today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                }
            },
        )
        val selected = picker.selectedDateMillis?.let {
            java.time.Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
        }
        Surface(
            shape = MaterialTheme.shapes.extraExtraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                DatePicker(
                    state = picker,
                    title = { Text("选择生日", Modifier.padding(Spacing.Default)) },
                    showModeToggle = false,
                    colors = DatePickerDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                )
                Row(
                    Modifier.fillMaxWidth().padding(Spacing.Default),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = cancel) { Text("取消") }
                    Button(enabled = selected != null, onClick = {
                        val date = selected ?: return@Button
                        preferences.edit().putLong(birthdayKey, date.toEpochDay()).apply()
                        finishBirthday(date)
                    }) { Text("确定") }
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Content() {
        // 导入中可下滑取消，结束后共用右下角操作按钮
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.MediumLarge)
                .padding(bottom = Spacing.Default),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.MediumSmall),
        ) {
            val title = when {
                stopped && (onRetry != null || finished) -> "已停止导入"
                onRetry != null -> "导入中断"
                !finished -> "正在导入"
                success -> "导入成功"
                else -> "导入失败"
            }
            Text(title, style = MaterialTheme.typography.titleLarge)
            val fraction = if (total > 0) recognized.toFloat() / total else 0f
            if (total == 0 && !finished && onRetry == null) {
                CircularProgressIndicator()
            } else {
                CircularProgressIndicator(
                    progress = { fraction.coerceIn(0f, 1f) },
                    color = if (finished && !success && !stopped) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.primary,
                )
            }
            Text(buildString {
                append(status)
                append("\n已识别$recognized/${total}张车票")
                if (duplicates > 0) append("，其中有${duplicates}张已去重")
            }, textAlign = TextAlign.Center)
            ListField {
                TicketItem(latest, pending)
            }
            Row(
                modifier = Modifier.align(Alignment.End),
                horizontalArrangement = Arrangement.spacedBy(Spacing.Small),
            ) {
                val retry = onRetry
                if (!finished) {
                    OutlinedButton(
                        enabled = retry != null || onStop != null,
                        onClick = { (onRetry ?: onStop)?.invoke() },
                    ) { Text(if (retry != null) "继续导入" else "停止") }
                }
                val close = !success && !stopped && (finished || retry != null) && imported + duplicates == 0
                Button(
                    onClick = if (close) onClose else onWallet,
                    enabled = finished || retry != null,
                ) { Text(if (close) "关闭" else "完成") }
            }
        }
    }
}
