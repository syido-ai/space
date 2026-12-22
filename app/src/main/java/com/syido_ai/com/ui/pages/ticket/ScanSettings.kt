package com.syido_ai.com.ui.pages.ticket

import android.content.Context
import android.content.pm.ApplicationInfo
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.syido_ai.com.ui.component.AppTextField
import com.syido_ai.com.ui.component.ListFieldScope
import com.syido_ai.com.ui.component.Symbol
import com.syido_ai.com.ui.theme.Spacing
import java.net.URI
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val DefaultAddress = "https://dashscope.aliyuncs.com/compatible-mode/v1"
private const val Alias = "ticket_scan_key"
private val ApiKeyPlaceholder = "0".repeat(64)
internal const val DefaultModel = "qwen3.5-ocr"

/** 密钥与接口地址绑定，切换地址时不能沿用其他服务的密钥 */
private fun crypt(value: String, address: String, encrypt: Boolean): String {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    val key = store.getKey(Alias, null) as? SecretKey ?: run {
        check(encrypt)
        // 由系统生成不可导出的AES密钥
        val generator = KeyGenerator.getInstance("AES", "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(Alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        generator.generateKey()
    }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    if (encrypt) {
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(address.toByteArray())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()), Base64.NO_WRAP)
    }
    val bytes = Base64.decode(value, Base64.NO_WRAP)
    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
    cipher.updateAAD(address.toByteArray())
    return cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
}

internal class ScanSettings(context: Context) {
    private val prefs = context.getSharedPreferences("ticket_scan", Context.MODE_PRIVATE)
    val debug = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    var mock by mutableStateOf(debug && prefs.getBoolean("mock", false))
        private set
    var address by mutableStateOf(prefs.getString("address", null) ?: DefaultAddress)
        private set
    var secret by mutableStateOf(prefs.getString("secret", null).orEmpty())
        private set
    var model by mutableStateOf(prefs.getString("model", null) ?: DefaultModel)
        private set

    fun changeMock(enabled: Boolean) {
        mock = debug && enabled
        prefs.edit().putBoolean("mock", mock).apply()
    }

    fun changeModel(name: String) {
        model = name.trim().ifEmpty { DefaultModel }
        prefs.edit().putString("model", model).apply()
    }

    fun save(url: String, encrypted: String) {
        address = url
        secret = encrypted
        prefs.edit().putString("address", url).putString("secret", encrypted).apply()
    }

    fun apiKey() = runCatching { crypt(secret, address, false) }
        .getOrElse { error("扫描失败：请在设置中重新填写API Key") }
}

@Composable
internal fun ScanEntrance(settings: ScanSettings, open: () -> Unit) {
    var prompt by remember { mutableStateOf(false) }
    // 首次配置成功后直接进入取景页
    IconButton(onClick = {
        if (settings.mock || settings.secret.isNotEmpty()) open() else prompt = true
    }) { Symbol("\ue5fa", "扫描纸质车票") }
    if (prompt) {
        EndpointDialog(settings, { prompt = false }) {
            prompt = false
            open()
        }
    }
}

@Composable
internal fun ListFieldScope.ScanEndpointItem(settings: ScanSettings) {
    var prompt by remember { mutableStateOf(false) }
    val host = remember(settings.address) { runCatching { URI(settings.address).host }.getOrNull() }
    TitledListItem(
        title = "配置模型API",
        subtitle = if (settings.secret.isEmpty()) "未配置" else host,
        leadingContent = { Symbol("\uf31e") },
        trailingContent = { Symbol("\ue5cc") },
        onClick = { prompt = true },
    )
    if (prompt) EndpointDialog(settings, { prompt = false }) { prompt = false }
}

@Composable
private fun EndpointDialog(settings: ScanSettings, dismiss: () -> Unit, done: () -> Unit) {
    var address by remember { mutableStateOf(settings.address) }
    var key by remember {
        mutableStateOf(if (settings.secret.isNotEmpty()) ApiKeyPlaceholder else "")
    }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val url = address.trim().trimEnd('/')
    val keep = url == settings.address && settings.secret.isNotEmpty()
    val enteredKey = key.trim()
    val keepKey = enteredKey.isEmpty() || enteredKey == ApiKeyPlaceholder
    val close = {
        key = ""
        dismiss()
    }
    // 占位内容只允许沿用原接口的密钥
    val valid = runCatching {
        val uri = URI(url)
        uri.scheme == "https" && uri.host != null && uri.userInfo == null &&
            uri.query == null && uri.fragment == null
    }.getOrDefault(false)
    AlertDialog(
        shape = MaterialTheme.shapes.extraExtraLarge,
        onDismissRequest = close,
        icon = { Symbol("\uf31e") },
        title = { Text("配置模型API") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.Small)) {
                Text("使用大模型服务时，请求会发送到你填写的配置中。")
                AppTextField(
                    label = "接口地址（HTTPS）",
                    value = address,
                    onValueChange = { address = it },
                    enabled = !busy,
                    isError = !valid,
                    trailingIcon = { PasteButton(!busy) { address = it } },
                )
                AppTextField(
                    label = if (keep) "API Key（留空保留）" else "API Key",
                    value = key,
                    onValueChange = { input ->
                        key = if (key == ApiKeyPlaceholder &&
                            input.length < ApiKeyPlaceholder.length &&
                            ApiKeyPlaceholder.startsWith(input)
                        ) {
                            ""
                        } else {
                            input
                        }
                    },
                    enabled = !busy,
                    trailingIcon = { PasteButton(!busy) { key = it } },
                    visualTransformation = PasswordVisualTransformation(),
                )
                if (failed) Text("无法保存密钥，请重新输入", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = valid && (!keepKey || keep) && !busy, onClick = {
                busy = true
                scope.launch {
                    val encrypted = withContext(Dispatchers.IO) {
                        runCatching {
                            if (keepKey) settings.secret else crypt(enteredKey, url, true)
                        }.getOrNull()
                    }
                    busy = false
                    if (encrypted == null) failed = true else {
                        settings.save(url, encrypted)
                        done()
                    }
                }
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = close) { Text("取消") } },
    )
}

@Composable
private fun PasteButton(enabled: Boolean, onPaste: (String) -> Unit) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    // 仅在用户点击时读取剪贴板中的文本
    IconButton(enabled = enabled, onClick = {
        scope.launch {
            val data = clipboard.getClipEntry()?.clipData
            if (data != null && data.itemCount > 0) {
                data.getItemAt(0).text?.toString()?.let(onPaste)
            }
        }
    }) { Symbol("\ue14f", "粘贴") }
}
