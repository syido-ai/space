package com.syido_ai.com.ui.pages.version

import android.annotation.SuppressLint
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.syido_ai.com.R
import com.syido_ai.com.ui.component.ListField
import com.syido_ai.com.ui.component.Page
import com.syido_ai.com.ui.component.Symbol
import com.syido_ai.com.ui.component.VerticalSpacer
import com.syido_ai.com.ui.theme.SpaceTheme
import com.syido_ai.com.ui.theme.Spacing

private val AboutIconSize = 72.dp
private val AboutIconShape = RoundedCornerShape(16.dp)
private const val AboutIconCropScale = 1.02f
private const val ProjectUrl = "https://github.com/syido-ai/space-ticket"
private const val RailLogUrl = "https://www.raillog.top"

private data class OpenSourceCredit(val name: String, val contribution: String, val url: String)

private val OpenSourceCredits = listOf(
    OpenSourceCredit("Jetpack Compose · Material 3", "界面与组件", "https://developer.android.com/jetpack/compose"),
    OpenSourceCredit("Navigation Compose", "页面导航", "https://developer.android.com/develop/ui/compose/navigation"),
    OpenSourceCredit("CameraX", "车票扫描", "https://developer.android.com/media/camera/camerax"),
    OpenSourceCredit("Room", "本地票夹数据库", "https://developer.android.com/training/data-storage/room"),
    OpenSourceCredit("Kotlin · kotlinx.coroutines", "标准库与协程", "https://github.com/Kotlin/kotlinx.coroutines"),
    OpenSourceCredit("Material Symbols Rounded", "界面图标", "https://github.com/google/material-design-icons"),
)

@SuppressLint("LocalContextGetResourceValueCall")
@Composable
fun VersionPage(onBack: (() -> Unit)? = null) {
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    var showNotices by remember { mutableStateOf(false) }
    val iconSizePx = with(LocalDensity.current) { AboutIconSize.roundToPx() }
    // 复用启动器图标，由Android绘制自适应图标的前景和背景
    val icon = remember(context, iconSizePx) {
        requireNotNull(context.getDrawable(R.mipmap.ic_launcher_ticket))
            .toBitmap(iconSizePx, iconSizePx)
            .asImageBitmap()
    }
    Page("关于", onBack) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .padding(start = Spacing.Default, top = Spacing.Default, end = Spacing.Default),
            verticalArrangement = Arrangement.spacedBy(Spacing.Default)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.MediumLarge),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.Small),
            ) {
                Image(
                    bitmap = icon,
                    contentDescription = null,
                    // 放大原图，使系统遮罩的外缘落在圆角矩形裁切范围外
                    modifier = Modifier.size(AboutIconSize)
                        .clip(AboutIconShape)
                        .scale(AboutIconCropScale),
                )
                VerticalSpacer(Spacing.Default)
                Text("票夹", style = MaterialTheme.typography.headlineSmall)
                Text("by syido · v1.0", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "此程序是「应用空间」的一部分",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            ListField {
                TitledListItem(
                    "项目地址",
                    "给作者点个⭐吧qwq",
                    leadingContent = { Icon(painterResource(R.drawable.ic_github), "GitHub") },
                    trailingContent = { Symbol("\ue5cc") },
                    onClick = { uriHandler.openUri(ProjectUrl) },
                )
            }

            ListField(label = "致谢") {
                TitledListItem(
                    "RailLog 轨记",
                    "www.raillog.top",
                    trailingContent = { Symbol("\ue5cc") },
                    onClick = { uriHandler.openUri(RailLogUrl) },
                )

                OpenSourceCredits.forEach { credit ->
                    TitledListItem(
                        title = credit.name,
                        subtitle = "Apache 2.0",
                        trailingContent = { Symbol("\ue5cc") },
                        onClick = { uriHandler.openUri(credit.url) },
                    )
                }
                TitledListItem(
                    title = "开源许可证",
                    trailingContent = { Symbol("\ue5cc") },
                    onClick = { showNotices = true },
                )
            }
        }
    }
    if (showNotices) {
        // 从应用资源读取完整许可文本，离线也可查看
        val notices = remember(context) {
            context.resources.openRawResource(R.raw.open_source_notices)
                .bufferedReader().use { it.readText() }
        }
        AlertDialog(
            shape = MaterialTheme.shapes.extraExtraLarge,
            onDismissRequest = { showNotices = false },
            title = { Text("开源许可证") },
            text = {
                Text(notices, Modifier.verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodySmall)
            },
            confirmButton = { TextButton(onClick = { showNotices = false }) { Text("关闭") } },
        )
    }
}

@Preview
@Composable
fun VersionPagePreview() {
    SpaceTheme { VersionPage() }
}
