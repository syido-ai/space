package com.syido_ai.com.ui.pages.ticket.component

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import com.syido_ai.com.ui.component.HorizontalSpacer
import com.syido_ai.com.ui.component.ListField
import com.syido_ai.com.ui.component.Symbol
import com.syido_ai.com.ui.component.VerticalSpacer
import com.syido_ai.com.ui.pages.ticket.data.TicketDb
import com.syido_ai.com.ui.pages.ticket.data.TrainTicket
import com.syido_ai.com.ui.theme.Spacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 展开时展示操作栏，编辑草稿在对话框中提交 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TicketActions(
    ticket: TrainTicket,
    enabled: Boolean,
    onSaved: (TrainTicket) -> Unit,
    onTrashed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val dao = remember(context) { TicketDb.get(context).tickets() }
    val scope = rememberCoroutineScope()
    var confirmTrash by remember(ticket) { mutableStateOf(false) }
    var busy by remember(ticket) { mutableStateOf(false) }
    var draft by remember(ticket) { mutableStateOf<TicketDraft?>(null) }

    fun perform(error: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            // 失败时保留草稿，允许用户修正后再提交
            try {
                action()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
            } finally {
                busy = false
            }
        }
    }

    @Composable
    fun Action(icon: String, label: String, click: () -> Unit) {
        IconButton(
            enabled = enabled && !busy && draft == null,
            shapes = IconButtonDefaults.shapes(),
            onClick = click,
        ) { Symbol(icon, label) }
    }

    HorizontalFloatingToolbar(
        expanded = true,
        modifier = modifier,
        colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
    ) {
        Action("\uf097", "编辑") { draft = TicketDraft(ticket) }
        Action("\ue92e", "删除") { confirmTrash = true }
    }

    draft?.let { editing ->
        MaterialExpressiveTheme(colorScheme = MaterialTheme.colorScheme) {
            AlertDialog(
                onDismissRequest = { if (!busy) draft = null },
                shape = MaterialTheme.shapes.extraExtraLarge,
                icon = { Symbol("\uf3f1") },
                title = { Text("编辑车票") },
                text = {
                    TicketEditor(
                        editing,
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState(), overscrollEffect = null),
                    )
                },
                confirmButton = {
                    Row {
                        val focus = LocalFocusManager.current

                        TextButton(
                            enabled = !busy,
                            onClick = {
                                focus.clearFocus()
                                draft = TicketDraft(ticket)
                            },
                            content = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Symbol("\uf053")
                                    HorizontalSpacer(Spacing.Small)
                                    Text("恢复")
                                }
                            }
                        )

                        Spacer(Modifier.weight(1f))
                        TextButton(enabled = !busy, onClick = {
                            if (!busy) draft = null
                        }) { Text("取消") }

                        TextButton(enabled = !busy && editing.valid, onClick = {
                            val edited = editing.ticket()
                            focus.clearFocus()
                            perform("保存失败，请检查是否已有相同行程") {
                                if (edited != ticket) dao.edit(ticket, edited)
                                draft = null
                                onSaved(edited)
                            }
                        }) { Text("确认") }
                    }
                },
            )
        }
    }
    if (confirmTrash) {
        AlertDialog(
            shape = MaterialTheme.shapes.extraExtraLarge,
            onDismissRequest = { confirmTrash = false },
            icon = { Symbol("\ue92e") },
            title = { Text("删除车票？") },
            text = {
                Column {
                    ListField { TicketItem(ticket, isShort = true) }
                    VerticalSpacer(Spacing.Default)
                    Text("删除的车票可以在回收站恢复")
                }

            },
            dismissButton = { TextButton(onClick = { confirmTrash = false }) { Text("取消") } },
            confirmButton = {
                TextButton(onClick = {
                    confirmTrash = false
                    perform("移至回收站失败") {
                        check(dao.trash(ticket.id) == 1) { "车票已变更" }
                        onTrashed()
                    }
                }) { Text("移至回收站") }
            },
        )
    }
}
