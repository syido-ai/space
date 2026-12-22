package com.syido_ai.com.ui.pages.ticket

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.syido_ai.com.ui.component.HorizontalSpacer
import com.syido_ai.com.ui.component.Page
import com.syido_ai.com.ui.component.AppTextField
import com.syido_ai.com.ui.component.ListField
import com.syido_ai.com.ui.component.Symbol
import com.syido_ai.com.ui.component.VerticalSpacer
import com.syido_ai.com.ui.pages.ticket.component.TicketWidget
import com.syido_ai.com.ui.pages.ticket.component.ticketPreviewFrame
import com.syido_ai.com.ui.pages.ticket.data.TicketDb
import com.syido_ai.com.ui.theme.Spacing
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun TicketSettings(
    scan: ScanSettings,
    hapticsEnabled: Boolean,
    onHapticsChange: (Boolean) -> Unit,
    onMoreSettings: () -> Unit,
    onBack: () -> Unit,
    onPermission: () -> Unit,
    onStyle: () -> Unit,
    onAbout: () -> Unit,
    onImportGuide: () -> Unit,
    onTrash: () -> Unit,
) {
    val context = LocalContext.current
    var authorized by remember { mutableStateOf(context.hasImportAccess()) }
    // 从系统设置返回后重新读取两项权限
    LifecycleResumeEffect(context) {
        authorized = context.hasImportAccess()
        onPauseOrDispose {}
    }
    Page("设置", onBack) {
        Column(
            modifier = Modifier.padding(start = Spacing.Default, top = Spacing.Default, end = Spacing.Default),
            verticalArrangement = Arrangement.spacedBy(Spacing.MediumLarge),
        ) {
            ListField(label = "通用") {
                TitledListItem(
                    title = "使用教程",
                    subtitle = "学习如何自动化导入车票信息",
                    leadingContent = { Symbol("\ue887") },
                    trailingContent = { Symbol("\ue5cc") },
                    onClick = onImportGuide,
                )
                TitledListItem(
                    title = "权限设置",
                    subtitle = if (authorized) "已授权" else "未授权",
                    leadingContent = { Symbol("\uef3d") },
                    trailingContent = { Symbol("\ue5cc") },
                    onClick = onPermission,
                )
                ScanEndpointItem(scan)
                TitledListItem(
                    title = "回收站",
                    subtitle = "删除的车票记录可以在这里找回",
                    leadingContent = { Symbol("\ue92e") },
                    trailingContent = { Symbol("\ue5cc") },
                    onClick = onTrash,
                )
            }

            ListField(label = "用户体验") {
                TitledListItem(
                    title = "车票样式",
                    subtitle = "修改车票的显示字体与风格",
                    leadingContent = { Symbol("\ue40a") },
                    trailingContent = { Symbol("\ue5cc") },
                    onClick = onStyle,
                )
                TitledListItem(
                    title = "触觉反馈",
                    subtitle = "滑动翻票和点击车票时振动",
                    leadingContent = { Spacer(Modifier.size(Spacing.MediumLarge)) },
                    onClick = { onHapticsChange(!hapticsEnabled) },
                    trailingContent = {
                        Switch(checked = hapticsEnabled, onCheckedChange = onHapticsChange)
                    },
                )
            }

            ClearRecordsGroup(scan, onAbout, onMoreSettings)
        }
    }
}

@Composable
internal fun TicketMoreSettings(
    dashboardEnabled: Boolean,
    onDashboardChange: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    // 开关继续使用票夹持有的设置状态
    Page("更多设置", onBack) {
        ListField(Modifier.padding(Spacing.Default)) {
            TitledListItem(
                title = "启用看板",
                subtitle = "作者觉得这个做的不太好看",
//                leadingContent = { Spacer(Modifier.size(Spacing.MediumLarge)) },
                trailingContent = { Switch(dashboardEnabled, onDashboardChange) },
                onClick = { onDashboardChange(!dashboardEnabled) },
            )
        }
    }
}

private const val ImportGuideStepCount = 4

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TicketImportGuide(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheet = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    var step by rememberSaveable { mutableIntStateOf(1) }
    var selectedMethod by rememberSaveable { mutableStateOf<Int?>(null) }
    var finishing by remember { mutableStateOf(false) }
    var access by remember(context) { mutableStateOf(context.hasImportAccess()) }
    val tileAdded by ticketTileAdded.collectAsState()
    LifecycleResumeEffect(context) {
        access = context.hasImportAccess()
        onPauseOrDispose {}
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(Spacing.Default),
            verticalArrangement = Arrangement.spacedBy(Spacing.Default),
        ) {
            Text("如何导入自动车票", style = MaterialTheme.typography.titleLarge)
            // 只切换当前步骤，顶部标题和底部按钮保持原位
            AnimatedContent(
                targetState = step,
                modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
                transitionSpec = {
                    val direction = if (targetState > initialState) SlideDirection.Left else SlideDirection.Right
                    slideIntoContainer(direction) togetherWith slideOutOfContainer(direction)
                },
                label = "切换导入步骤",
            ) { current ->
                Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(Spacing.Default),
                ) {
                    Text(
                        text = "第 $current 步",
                        style = MaterialTheme.typography.bodyMedium
                    )

                    when (current) {
                        1 -> {
                            Text("点击“已下载的应用（在页面的最下面）/空间站/启用「空间站」”")
                            ListField {
                                SettingItem("无障碍服务", "找到应用「空间站」并开启", access) {
                                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                }
                            }
                            Text("我们需要这个权限来自动提取车票信息。")
                        }
                        2 -> {
                            Text("将“车票”按钮添加到控制中心。")
                            ListField {
                                SettingItem("添加按钮", "点击这里快速添加", tileAdded) {
                                    context.requestTicketTile()
                                }
                            }
                        }
                        3 -> {
                            // 整行都可选，说明只显示当前选中的导入方法
                            Text("有两种导入方法可以选择：")
                            ListField(modifier = Modifier.selectableGroup()) {
                                listOf(
                                    "方法A. 可以提取30日内与未出行的记录",
                                    "方法B. 可以提取一年内已消费记录，但是学生票金额识别不准确",
                                ).forEachIndexed { method, label ->
                                    val selected = selectedMethod == method
                                    ListItem {
                                        Row(
                                            modifier = Modifier.fillMaxWidth()
                                                .selectable(selected, role = Role.RadioButton) { selectedMethod = method }
                                                .padding(Spacing.Default),
                                            horizontalArrangement = Arrangement.spacedBy(Spacing.Small),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            RadioButton(selected = selected, onClick = null)
                                            Text(label)
                                        }
                                    }
                                }
                            }
                            when (selectedMethod) {
                                0 -> Text("打开“铁路12306”，进入“我的/我的订单/本人车票”。")
                                1 -> Text("打开“铁路12306”，进入“铁路会员/乘车积分”，本方法需要先开通积分功能。")
                                else -> Unit
                            }
                        }
                        4 -> {
                            Text("打开对应页面后，下拉打开控制中心，点击“车票”按钮。")
                            Text("本教程可在设置再次打开。")
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Spacer(Modifier.weight(1f))
                OutlinedButton(enabled = step > 1 && !finishing, onClick = { step-- }) {
                    Text("上一步")
                }
                HorizontalSpacer(Spacing.Default)
                Button(
                    enabled = !finishing,
                    onClick = {
                        if (step < ImportGuideStepCount) {
                            step++
                        } else {
                            finishing = true
                            scope.launch {
                                // 完成收起动画后移除教学浮页
                                try {
                                    sheet.hide()
                                    if (!sheet.isVisible) onDismiss()
                                } finally {
                                    finishing = false
                                }
                            }
                        }
                    },
                ) { Text(if (step == ImportGuideStepCount) "完成" else "下一步") }
            }
        }
    }
}

@Composable
private fun ClearRecordsGroup(scan: ScanSettings, onAbout: () -> Unit, onMoreSettings: () -> Unit) {
    var showDialog by remember { mutableStateOf(false) }
    ListField(label = "应用") {
        TitledListItem(
            title = "关于此应用",
            subtitle = "应用信息与致谢",
            leadingContent = { Symbol("\ue88e") },
            trailingContent = { Symbol("\ue5cc") },
            onClick = onAbout,
        )
        TitledListItem(
            title = "清除所有记录",
            subtitle = "将票夹中的车票移入回收站",
            leadingContent = { Symbol("\ue92e") },
            trailingContent = { Symbol("\ue5cc") },
            onClick = { showDialog = true },
        )
        TitledListItem(
            title = "更多设置",
            subtitle = "一些未做好的功能",
            leadingContent = { Spacer(Modifier.size(Spacing.MediumLarge)) },
            trailingContent = { Symbol("\ue5cc") },
            onClick = onMoreSettings,
        )
        if (scan.debug) {
            TitledListItem(
                title = "模拟识别",
                subtitle = "绕过API调用，模拟结果",
                leadingContent = { Spacer(Modifier.size(Spacing.MediumLarge)) },
                trailingContent = { Switch(scan.mock, scan::changeMock) },
                onClick = { scan.changeMock(!scan.mock) },
            )
        }
    }
    // 关闭后销毁输入状态，每次打开重新生成确认码
    if (showDialog) ClearRecordsDialog { showDialog = false }
}

@Composable
private fun ClearRecordsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val code = remember { Random.nextInt(100000, 1000000).toString() }
    var input by remember { mutableStateOf("") }
    var clearing by remember { mutableStateOf(false) }
    val mismatch = input.length == code.length && input != code

    fun confirm() {
        // 提交时再次核对，防止重复点击
        if (clearing || input != code) return
        clearing = true
        scope.launch {
            try {
                val count = TicketDb.get(context).tickets().trashAll()
                Toast.makeText(context, "已将${count}张车票移入回收站", Toast.LENGTH_SHORT).show()
                onDismiss()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                clearing = false
                Toast.makeText(context, "清除失败，请重试", Toast.LENGTH_SHORT).show()
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!clearing) onDismiss() },
        shape = MaterialTheme.shapes.extraExtraLarge,
        icon = { Symbol("\ue92e") },
        title = { Text("清除所有记录？") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.MediumSmall)) {
                Text("票夹中的所有车票将移入回收站。请输入下方六位数字确认。")
                Text(code, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.align(Alignment.CenterHorizontally))
                AppTextField(
                    value = input,
                    onValueChange = { value ->
                        if (value.length <= code.length && value.all { it in '0'..'9' }) input = value
                    },
                    enabled = !clearing,
                    label = "确认数字",
                    isError = mismatch,
                    supportingText = if (mismatch) { { Text("确认码不匹配") } } else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        },
        dismissButton = { TextButton(enabled = !clearing, onClick = onDismiss) { Text("取消") } },
        confirmButton = {
            Button(
                enabled = !clearing && input == code,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                onClick = ::confirm,
            ) { Text(if (clearing) "正在移动…" else "移至回收站") }
        },
    )
}

@Composable
internal fun TicketStyle(font: TicketFont, onBack: () -> Unit) {
    val date = remember { LocalDate.now() }
    val zone = ZoneId.systemDefault()
    Page("车票样式", onBack) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .padding(start = Spacing.Default, top = Spacing.Default, end = Spacing.Default),
            verticalArrangement = Arrangement.spacedBy(Spacing.MediumLarge),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 使用真实票面，预览行程不写入数据库
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                TicketWidget(
                    from = "吉林",
                    to = "上海虹桥",
                    code = "G1234",
                    seat = "05车06A号",
                    type = "二等座",
                    price = 1000f,
                    startTime = date.atTime(10, 23).atZone(zone).toInstant().toEpochMilli(),
                    endTime = date.atTime(23, 15).atZone(zone).toInstant().toEpochMilli(),
                    modifier = Modifier.fillMaxWidth().ticketPreviewFrame(maxWidth),
                )
            }
            ListField {
                TitledListItem(
                    title = "以非衬线字体代替系统字体",
                    subtitle = "适用于系统字体不像车票的情况",
                    leadingContent = { Symbol("\ue167") },
                    onClick = { font.enable(!font.enabled) },
                    trailingContent = {
                        Switch(checked = font.enabled, onCheckedChange = font::enable)
                    },
                )
                TitledListItem(
                    title = "使用加粗字体",
                    leadingContent = { Spacer(Modifier.size(Spacing.MediumLarge)) },
                    onClick = { font.updateBold(!font.bold) },
                    trailingContent = {
                        Switch(checked = font.bold, onCheckedChange = font::updateBold)
                    },
                )
            }
        }
    }
}
