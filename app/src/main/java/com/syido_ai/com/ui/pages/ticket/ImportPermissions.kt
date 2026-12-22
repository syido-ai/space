package com.syido_ai.com.ui.pages.ticket

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.syido_ai.com.R
import com.syido_ai.com.ui.component.ListField
import com.syido_ai.com.ui.component.ListFieldScope
import com.syido_ai.com.ui.component.Symbol
import com.syido_ai.com.ui.theme.Spacing

@Composable
internal fun ImportPermissions(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var access by remember { mutableStateOf(context.hasTicketAccess()) }
    // 返回设置页后刷新无障碍服务的授权状态
    LifecycleResumeEffect(context) {
        access = context.hasTicketAccess()
        onPauseOrDispose {}
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraExtraLarge,
        icon = { Symbol("\uef3d") },
        title = { Text("权限设置") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ListField {
                    SettingItem("无障碍服务", "找到应用「应用空间」并开启", access) {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                }
                Text(
                    "应用需要无障碍服务权限来识别12306的车票信息，以自动化将车票导入到应用中。",
                    Modifier.padding(top = Spacing.Default),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("确认") }
        },
    )
}

@Composable
internal fun ListFieldScope.SettingItem(
    title: String, explanation: String, granted: Boolean, onClick: () -> Unit,
) {
    // 复用现有设置列表的行间距、形状和点击反馈
    TitledListItem(
        title = title,
        subtitle = explanation,
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painterResource(if (granted) R.drawable.ticket_check_circle else R.drawable.ticket_error),
                    contentDescription = if (granted) "已授权" else "未授权",
                    tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                Symbol("\ue5cc")
            }
        },
        onClick = onClick,
    )
}
