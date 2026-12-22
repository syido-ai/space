package com.syido_ai.com.ui.pages.ticket

import android.graphics.BitmapFactory
import androidx.compose.animation.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.syido_ai.com.R
import com.syido_ai.com.ui.component.AppTextField
import com.syido_ai.com.ui.component.ListField
import com.syido_ai.com.ui.component.Page
import com.syido_ai.com.ui.component.Symbol
import com.syido_ai.com.ui.pages.ticket.component.*
import com.syido_ai.com.ui.pages.ticket.data.ScanImport
import com.syido_ai.com.ui.pages.ticket.data.TicketDb
import com.syido_ai.com.ui.pages.ticket.data.TrainTicket
import com.syido_ai.com.ui.theme.Spacing
import kotlinx.coroutines.*

private val QueueActionClearance = 88.dp

@Composable
internal fun QueuePage(queue: ScanQueue, settings: ScanSettings, back: () -> Unit) {
    val first = queue.items.firstOrNull { it.result != null }
    val bottomInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
    Page("识别队列", back, scrollable = false, includeBottomSpacing = false) {
        // 队列展示顺序与拍摄顺序一致
        if (queue.items.isEmpty()) {
            Text("还没有扫描车票", Modifier.align(Alignment.Center))
        }
        // 底部安全区和按钮留白随列表滚动，按钮单独避让导航栏
        ListField(
            Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(bottomInsets)
                .padding(Spacing.Default)
                .padding(bottom = if (first != null) QueueActionClearance else 0.dp),
        ) {
            queue.items.forEach { item ->
                key(item) {
                    val ticket = item.result
                    val error = item.error
                    TitledListItem(
                        title = when {
                            ticket != null -> "识别成功"
                            error != null -> "识别失败"
                            item.running -> "正在识别"
                            else -> "等待识别"
                        },
                        subtitle = when {
                            ticket != null -> ticket.code + "  " + ticket.origin + " - " + ticket.destination
                            error != null -> "$error，点击重试"
                            else -> null
                        },
                        leadingContent = {
                            Image(item.thumb.asImageBitmap(), null,
                                Modifier.width(72.dp).aspectRatio(TicketAspectRatio).clip(MaterialTheme.shapes.small),
                                contentScale = ContentScale.Crop)
                        },
                        trailingContent = {
                            when {
                                ticket != null -> Symbol("\ue5cc", "查看结果")
                                error != null -> Symbol("\ue5d5", "重试")
                                else -> CircularProgressIndicator(Modifier.size(Spacing.MediumLarge))
                            }
                        },
                        onClick = {
                            if (ticket != null) queue.reviewing = item
                            else if (error != null) {
                                item.model = settings.model
                                item.error = null
                                queue.process(settings)
                            }
                        },
                    )
                }
            }
        }
        if (first != null) {
            ScanActionButton(
                modifier = Modifier.align(Alignment.BottomEnd)
                    .windowInsetsPadding(bottomInsets)
                    .padding(Spacing.Default),
                onClick = { queue.reviewing = first },
                icon = { Icon(painterResource(R.drawable.ticket_tile_confirmation_number), null) },
                label = "检查结果",
            )
        }
    }
    queue.reviewing?.let { ReviewSheet(queue, it) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReviewSheet(queue: ScanQueue, selected: ScanEntry) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val sheet = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        confirmValueChange = { !saving || it != SheetValue.Hidden },
    )
    ModalBottomSheet(
        sheetState = sheet,
        onDismissRequest = { if (!saving) queue.reviewing = null },
    ) {
        // 仅在入库成功后切换，未完成的项目继续留在队列
        AnimatedContent(
            targetState = selected,
            transitionSpec = {
                slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Left) togetherWith
                    slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Left)
            },
            label = "切换待核对车票",
        ) { entry ->
            ReviewContent(entry, saving || entry !== selected, failed) { ticket ->
                if (saving || queue.reviewing !== entry) return@ReviewContent
                saving = true
                failed = false
                scope.launch {
                    try {
                        TicketDb.get(context).tickets().save(listOf(ticket), queue.importSessionId, ScanImport)
                        val next = queue.items.dropWhile { it !== entry }.drop(1).firstOrNull { it.result != null }
                        queue.items.remove(entry)
                        queue.reviewing = next
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failed = true
                    } finally {
                        saving = false
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewContent(entry: ScanEntry, busy: Boolean, failed: Boolean, save: (TrainTicket) -> Unit) {
    val ticket = entry.result ?: return
    var row by remember(entry) { mutableStateOf(ticket) }
    var editing by remember(entry) { mutableStateOf(false) }
    val canSave = remember(row) {
        TicketDraft(row).valid && row.code.isNotBlank()
    }
    val photo by produceState(entry.thumb, entry) {
        // 只在核对当前车票时解码大图
        value = withContext(Dispatchers.Default) {
            BitmapFactory.decodeByteArray(entry.photo, 0, entry.photo.size) ?: entry.thumb
        }
    }
    Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = Spacing.Default)) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Spacing.Default),
        ) {
            Image(photo.asImageBitmap(), "车票原图",
                Modifier.fillMaxWidth().aspectRatio(TicketAspectRatio).clip(MaterialTheme.shapes.large))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                TicketWidget(
                    row.origin, row.destination, row.code, row.seat, row.type,
                    if (row.cents < 0) -1f else row.cents / 100f, row.start, row.end ?: 0L,
                    Modifier.fillMaxWidth().ticketPreviewFrame(maxWidth),
                )
            }
            if (row.end == null) {
                Text("未搜索到到达时间，建议手动补充", color = MaterialTheme.colorScheme.error)
            }
            if (failed) Text("保存失败，请重试", color = MaterialTheme.colorScheme.error)
        }
        Row(
            Modifier.align(Alignment.End).padding(vertical = Spacing.Default),
            horizontalArrangement = Arrangement.spacedBy(Spacing.Small),
        ) {
            OutlinedButton(enabled = !busy, onClick = { editing = true }) { Text("修改") }
            Button(
                enabled = !busy && canSave,
                onClick = { save(row) },
            ) {
                Text("保存")
            }
        }
    }
    if (editing) {
        ReviewEditDialog(row, onDismiss = { editing = false }) { edited ->
            row = edited
            editing = false
        }
    }
}

@Composable
private fun ReviewEditDialog(
    ticket: TrainTicket,
    onDismiss: () -> Unit,
    onConfirm: (TrainTicket) -> Unit,
) {
    // 仅在确认时替换预览车票，取消直接丢弃这次修改
    val draft = remember(ticket) { TicketDraft(ticket) }
    var code by remember(ticket) { mutableStateOf(ticket.code) }
    var type by remember(ticket) { mutableStateOf(ticket.type) }
    var order by remember(ticket) { mutableStateOf(ticket.orderId) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraExtraLarge,
        title = { Text("编辑车票") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.Small),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Small)) {
                    AppTextField("车次", code, { code = it }, Modifier.weight(1f))
                    AppTextField("席别", type, { type = it }, Modifier.weight(1f))
                }
                AppTextField("订单号或票号", order, { order = it }, Modifier.fillMaxWidth())
                TicketEditor(draft)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        confirmButton = {
            TextButton(
                enabled = draft.valid && code.isNotBlank(),
                onClick = {
                    onConfirm(draft.ticket().copy(
                        code = code.trim().uppercase(),
                        type = type.trim(),
                        orderId = order.trim(),
                    ))
                },
            ) { Text("确定") }
        },
    )
}
