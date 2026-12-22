package com.syido_ai.com.ui.pages.ticket

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import com.syido_ai.com.ui.component.ListField
import com.syido_ai.com.ui.component.Page
import com.syido_ai.com.ui.component.Symbol
import com.syido_ai.com.ui.pages.ticket.component.DetailDate
import com.syido_ai.com.ui.pages.ticket.component.RailwayZone
import com.syido_ai.com.ui.pages.ticket.component.TicketItem
import com.syido_ai.com.ui.pages.ticket.component.TicketInfo
import com.syido_ai.com.ui.pages.ticket.data.TicketDb
import com.syido_ai.com.ui.pages.ticket.data.TrainTicket
import com.syido_ai.com.ui.theme.Spacing
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private data class TrashRestore(val preview: TrainTicket, val count: Int, val run: suspend () -> Int)

/** 首页按删除日期和批次整理，批次详情逐张展示 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TicketTrash(onBack: () -> Unit, onBatch: (Long) -> Unit, batch: Long? = null) {
    val context = LocalContext.current
    val dao = remember(context) { TicketDb.get(context).tickets() }
    val rows by remember(dao) { dao.observeTrash() }.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    var restoring by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<TrainTicket?>(null) }
    var pendingRestore by remember { mutableStateOf<TrashRestore?>(null) }
    val sheet = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    fun restore(request: TrashRestore) {
        if (restoring) return
        restoring = true
        scope.launch {
            // 保留独立记录ID，恢复时不会与票夹里的同程车票合并
            try {
                request.run()
                pendingRestore = null
                if (detail?.id == request.preview.id) {
                    sheet.hide()
                    detail = null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(context, "恢复失败，请重试", Toast.LENGTH_SHORT).show()
            } finally {
                restoring = false
            }
        }
    }

    fun confirmTicket(ticket: TrainTicket) {
        pendingRestore = TrashRestore(ticket, 1) { dao.restore(ticket.id) }
    }

    val groups = remember(rows, batch) {
        rows?.filter { batch == null || it.trashed == batch }?.groupBy { ticket ->
            ticket.deletedAt.takeIf { it > 0 }?.let { Instant.ofEpochMilli(it).atZone(RailwayZone).toLocalDate() }
        }
    }
    Page(if (batch == null) "回收站" else "批次详情", onBack) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(
                start = Spacing.Default, end = Spacing.Default, top = Spacing.Default,
            ),
            verticalArrangement = Arrangement.spacedBy(Spacing.Default),
        ) {
            if (groups?.isEmpty() == true) Text("暂无车票")
            groups?.forEach { (date, tickets) ->
                ListField(label = date?.format(DetailDate) ?: "删除日期未知") {
                    if (batch == null) {
                        tickets.groupBy { it.trashed }.forEach { (order, items) ->
                            val first = items.first()
                            val multiple = items.size > 1
                            key(order) {
                                TicketItem(
                                    ticket = first,
                                    pending = null,
                                    onClick = { if (multiple) onBatch(order) else detail = first },
                                    titleSuffix = if (multiple) " 等${items.size}张车票" else "",
                                    trailingContent = {
                                        IconButton(enabled = !restoring, onClick = {
                                            pendingRestore = TrashRestore(first, items.size) { dao.restoreBatch(order) }
                                        }) { Symbol("\uf053", if (multiple) "批量恢复" else "恢复") }
                                    },
                                )
                            }
                        }
                    } else {
                        tickets.forEach { ticket ->
                            key(ticket.id) {
                                TicketItem(
                                    ticket = ticket,
                                    pending = null,
                                    onClick = { detail = ticket },
                                    trailingContent = {
                                        IconButton(enabled = !restoring, onClick = {
                                            confirmTicket(ticket)
                                        }) { Symbol("\uf053", "恢复") }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    detail?.let { ticket ->
        ModalBottomSheet(
            sheetState = sheet,
            onDismissRequest = { detail = null },
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(Spacing.Default),
                verticalArrangement = Arrangement.spacedBy(Spacing.Default),
            ) {
                // 长内容单独滚动，底部恢复按钮保持可见
                Text("车票详情", style = MaterialTheme.typography.titleLarge)
                TicketInfo(
                    ticket,
                    Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                )
                Button(
                    modifier = Modifier.align(Alignment.End),
                    enabled = !restoring,
                    onClick = { confirmTicket(ticket) },
                ) { Text("恢复车票") }
            }
        }
    }
    pendingRestore?.let { request ->
        AlertDialog(
            shape = MaterialTheme.shapes.extraExtraLarge,
            onDismissRequest = { if (!restoring) pendingRestore = null },
            icon = { Symbol("\uf053") },
            title = { Text("恢复车票？") },
            text = {
                ListField {
                    TicketItem(
                        ticket = request.preview,
                        pending = null,
                        isShort = true,
                        titleSuffix = if (request.count > 1) " 等${request.count}张车票" else "",
                    )
                }
            },
            dismissButton = {
                TextButton(enabled = !restoring, onClick = { pendingRestore = null }) { Text("取消") }
            },
            confirmButton = {
                TextButton(enabled = !restoring, onClick = { restore(request) }) { Text("恢复") }
            },
        )
    }
}
