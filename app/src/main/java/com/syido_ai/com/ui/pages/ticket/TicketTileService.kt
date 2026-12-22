package com.syido_ai.com.ui.pages.ticket

import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityManager
import android.app.Activity
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.syido_ai.com.MainActivity
import com.syido_ai.com.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

private val tileAdded = MutableStateFlow(false)
internal val ticketTileAdded = tileAdded.asStateFlow()

class TicketTileService : TileService() {
    override fun onTileAdded() {
        super.onTileAdded()
        tileAdded.value = true
    }

    override fun onTileRemoved() {
        super.onTileRemoved()
        tileAdded.value = false
    }

    override fun onStartListening() {
        qsTile?.apply {
            tileAdded.value = true
            state = Tile.STATE_INACTIVE
            subtitle = "导入车票"
            icon = Icon.createWithResource(this@TicketTileService, R.drawable.ticket_tile_confirmation_number)
            updateTile()
        }
    }

    override fun onClick() {
        if (isLocked) unlockAndRun { launchImport() } else launchImport()
    }

    private fun launchImport() {
        // 导入入口继续使用Android14的PendingIntent收起控制中心
        if (Build.VERSION.SDK_INT < 34) {
            Toast.makeText(this, "车票导入需要Android 14或更高版本", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(this, ImportActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
    }
}

// Use a separate, short-lived task so collapsing the shade reveals 12306, not the wallet.
class ImportActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val service = TicketService.connected
        finishAndRemoveTask()
        if (savedInstanceState != null) return
        // 两种页面都在读取前检查权限
        if (!hasImportAccess()) {
            accessRequested.value = true
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        } else if (service == null) {
            Toast.makeText(this, "车票服务尚未连接，请稍后重试", Toast.LENGTH_SHORT).show()
        } else {
            service.importTickets()
        }
    }
}

internal fun Context.hasImportAccess() = hasTicketAccess()

/** 仅检查本应用的车票无障碍服务 */
internal fun Context.hasTicketAccess(): Boolean {
    val target = ComponentName(this, TicketService::class.java)
    return getSystemService(AccessibilityManager::class.java)
        ?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        ?.any { ComponentName.unflattenFromString(it.id) == target } == true
}

internal fun Context.requestTicketTile() {
    fun manual() = Toast.makeText(this, "请在控制中心的编辑菜单中添加「车票」", Toast.LENGTH_LONG).show()
    if (Build.VERSION.SDK_INT < 33) return manual()
    val manager = getSystemService(StatusBarManager::class.java) ?: return manual()
    manager.requestAddTileService(
        ComponentName(this, TicketTileService::class.java),
        getString(R.string.ticket),
        Icon.createWithResource(this, R.drawable.ticket_tile_confirmation_number),
        mainExecutor
    ) { result ->
        when (result) {
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> {
                tileAdded.value = true
                Toast.makeText(this, "控制中心已有车票", Toast.LENGTH_SHORT).show()
            }
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> tileAdded.value = true
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> Unit
            else -> manual()
        }
    }
}


