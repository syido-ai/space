package com.syido_ai.com.ui.pages.ticket

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.syido_ai.com.ui.component.ListField
import com.syido_ai.com.ui.component.AppTextField
import com.syido_ai.com.ui.component.Page
import com.syido_ai.com.ui.component.Symbol
import com.syido_ai.com.ui.pages.ticket.component.TicketAspectRatio
import com.syido_ai.com.ui.theme.Spacing

@Composable
internal fun ScanPage(settings: ScanSettings, onExit: () -> Unit) {
    val queue = viewModel<ScanQueue>()
    val nav = rememberNavController()
    var confirm by rememberSaveable { mutableStateOf(false) }
    fun back() {
        // 仅离开扫描流程时确认是否放弃队列
        when {
            queue.taking -> Unit
            queue.items.isNotEmpty() -> confirm = true
            else -> onExit()
        }
    }
    NavHost(
        navController = nav,
        startDestination = "viewfinder",
        enterTransition = { slideIntoContainer(SlideDirection.Left) },
        exitTransition = { slideOutOfContainer(SlideDirection.Left) },
        popEnterTransition = { slideIntoContainer(SlideDirection.Right) },
        popExitTransition = { slideOutOfContainer(SlideDirection.Right) },
    ) {
        composable("viewfinder") {
            BackHandler { back() }
            Page("扫描纸质车票", ::back, scrollable = false) {
                Viewfinder(queue, settings) { nav.navigate("queue") { launchSingleTop = true } }
            }
        }
        composable("queue") {
            QueuePage(queue, settings) { nav.popBackStack() }
        }
    }
    if (confirm) {
        AlertDialog(
            shape = MaterialTheme.shapes.extraExtraLarge,
            onDismissRequest = { confirm = false },
            title = { Text("放弃识别结果？") },
            text = { Text("队列中还有" + queue.items.size + "张车票。退出将丢弃未保存的照片和结果，已发送的请求可能仍会计费。") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    queue.discard()
                    onExit()
                }) { Text("放弃并退出", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("继续扫描") } },
        )
    }
}

@Composable
private fun Viewfinder(queue: ScanQueue, settings: ScanSettings, onQueue: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val permission = Manifest.permission.CAMERA
    fun granted() = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(granted()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    LifecycleResumeEffect(context) {
        allowed = granted()
        onPauseOrDispose {}
    }
    LaunchedEffect(Unit) {
        if (!allowed && !asked) {
            asked = true
            request.launch(permission)
        }
    }
    val capture = remember { ImageCapture.Builder().build() }
    val cameraPreview = remember { Preview.Builder().build() }
    var ready by remember { mutableStateOf(false) }
    var unavailable by remember { mutableStateOf(false) }
    val preview = remember(context) {
        PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
    }
    if (allowed) {
        // 以取景窗口的显示方向和裁切范围绑定CameraX，不安装重力方向监听
        DisposableEffect(owner, preview, cameraPreview, capture) {
            val executor = context.mainExecutor
            val future = ProcessCameraProvider.getInstance(context)
            var provider: ProcessCameraProvider? = null
            var bound = false
            var disposed = false
            fun bind() {
                val camera = provider ?: return
                val display = preview.display ?: return
                val viewport = preview.viewPort ?: return
                if (bound || unavailable) return
                runCatching {
                    cameraPreview.targetRotation = display.rotation
                    capture.targetRotation = display.rotation
                    cameraPreview.setSurfaceProvider(preview.surfaceProvider)
                    val group = UseCaseGroup.Builder().setViewPort(viewport)
                        .addUseCase(cameraPreview).addUseCase(capture).build()
                    camera.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, group)
                    bound = true
                }.onFailure { unavailable = true }
            }
            val observer = Observer<PreviewView.StreamState> { ready = it == PreviewView.StreamState.STREAMING }
            preview.previewStreamState.observe(owner, observer)
            val layout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> bind() }
            preview.addOnLayoutChangeListener(layout)
            future.addListener({
                if (!disposed) {
                    runCatching { future.get() }.onSuccess {
                        provider = it
                        bind()
                    }.onFailure { unavailable = true }
                }
            }, executor)
            onDispose {
                disposed = true
                preview.removeOnLayoutChangeListener(layout)
                preview.previewStreamState.removeObserver(observer)
                provider?.unbind(cameraPreview, capture)
                cameraPreview.setSurfaceProvider(null)
                ready = false
            }
        }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.Default),
        verticalArrangement = Arrangement.spacedBy(Spacing.Default),
    ) {
        Surface(
            Modifier.fillMaxWidth().aspectRatio(TicketAspectRatio),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Box(contentAlignment = Alignment.Center) {
                when {
                    !allowed -> TextButton(onClick = {
                        context.startActivity(Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        ))
                    }) { Text("前往设置允许使用相机") }
                    unavailable -> Text("相机不可用")
                    else -> AndroidView(factory = { preview }, modifier = Modifier.fillMaxSize())
                }
            }
        }
        Text(
            if (settings.mock) "当前为模拟模式。"
            else "使用大模型识别车票，点击右下角队列确认识别结果。\n按Qwen3.5-OCR估算，识别约400张耗费1元，实际费用以服务商账单为准。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ModelItem(settings)
        if (queue.captureFailed) Text("拍照失败，请重试", color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.weight(1f))
        Box(Modifier.fillMaxWidth().padding(vertical = Spacing.MediumLarge), contentAlignment = Alignment.Center) {
            ScanActionButton(
                label = "识别车票",
                icon = { Symbol("\ue5fa") },
                enabled = ready && !queue.taking,
                onClick = {
                    queue.taking = true
                    queue.captureFailed = false
                    fun failed() {
                        queue.taking = false
                        queue.captureFailed = true
                    }
                    try {
                        preview.display?.let { capture.targetRotation = it.rotation }
                        capture.takePicture(context.mainExecutor, object : ImageCapture.OnImageCapturedCallback() {
                            override fun onCaptureSuccess(image: ImageProxy) = queue.capture(image, settings)
                            override fun onError(exception: ImageCaptureException) = failed()
                        })
                    } catch (_: IllegalStateException) {
                        failed()
                    }
                },
            )
            BadgedBox(
                modifier = Modifier.align(Alignment.CenterEnd),
                badge = {
                    if (queue.items.isNotEmpty()) {
                        Badge(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ) { Text(queue.items.size.toString()) }
                    }
                },
            ) {
                Surface(
                    modifier = Modifier.size(48.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    onClick = onQueue,
                    enabled = !queue.taking,
                ) {
                    val last = queue.items.lastOrNull()
                    if (last == null) Box(contentAlignment = Alignment.Center) { Symbol("\ue413", "识别队列") }
                    else Image(last.thumb.asImageBitmap(), "识别队列", contentScale = ContentScale.Crop)
                }
            }
        }
    }
}

/** 扫描和核对共用主操作按钮的形状、尺寸和图文间距 */
@Composable
internal fun ScanActionButton(
    label: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        icon()
        Spacer(Modifier.width(Spacing.Small))
        Text(label)
    }
}

@Composable
private fun ModelItem(settings: ScanSettings) {
    var editing by remember { mutableStateOf(false) }
    // 空名称使用默认模型
    ListField {
        TitledListItem(
            title = "识别模型", subtitle = settings.model,
            leadingContent = { Symbol("\ue8b8") },
            trailingContent = { Symbol("\ue5cc") },
            onClick = { editing = true },
        )
    }
    if (editing) {
        var name by remember { mutableStateOf(settings.model) }
        AlertDialog(
            shape = MaterialTheme.shapes.extraExtraLarge,
            onDismissRequest = { editing = false },
            title = { Text("识别模型") },
            text = {
                AppTextField("模型名称", name, { name = it }, hint = DefaultModel)
            },
            confirmButton = {
                TextButton(onClick = {
                    settings.changeModel(name)
                    editing = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("取消") } },
        )
    }
}
