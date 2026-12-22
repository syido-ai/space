package com.syido_ai.com.ui.pages.ticket

import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Base64
import androidx.camera.core.ImageProxy
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.syido_ai.com.ui.pages.ticket.data.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val zone = ZoneId.of("Asia/Shanghai")
private val clock = DateTimeFormatter.ofPattern("H:mm", java.util.Locale.ROOT)
private const val Prompt = """提取中国火车票，仅输出一个JSON对象。看不清或没有的字段用空字符串，不猜测，不输出乘客身份信息。
字段 orderId 订单号或票号，code 车次，origin 出发站和 destination 终到站均去掉站字，date 乘车日期yyyy-MM-dd，
start 发车时间HH:mm，arrival 到达时间HH:mm，type 席别如二等座，seat 座位如01车08A号，price 票面金额（元，纯数字）。"""

internal class ScanEntry(val photo: ByteArray, val thumb: Bitmap, var model: String, val mock: Boolean) {
    var running by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var result by mutableStateOf<TrainTicket?>(null)
    var missingArrival by mutableStateOf(false)
}

/** 队列只随扫描导航项存活，转屏时继续识别 */
internal class ScanQueue : ViewModel() {
    val items = mutableStateListOf<ScanEntry>()
    var taking by mutableStateOf(false)
    var captureFailed by mutableStateOf(false)
    var reviewing by mutableStateOf<ScanEntry?>(null)
    private val rail = RailLog()
    private var worker: Job? = null
    private var mockIndex = 0

    fun capture(image: ImageProxy, settings: ScanSettings) {
        // 在相机回调结束前交接图像所有权，取消时仍释放缓冲区
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val model = settings.model
                val mock = settings.mock
                val entry = image.use { withContext(Dispatchers.Default) { encode(image, model, mock) } }
                items.add(entry)
                process(settings)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                captureFailed = true
            } finally {
                taking = false
            }
        }
    }

    fun process(settings: ScanSettings) {
        if (worker?.isActive == true) return
        // 保持串行，同一张票失败后只接受用户手动重试
        worker = viewModelScope.launch {
            while (isActive) {
                val item = items.firstOrNull { it.result == null && it.error == null } ?: break
                item.running = true
                try {
                    val (row, missing) = if (item.mock || settings.mock) {
                        delay(5000)
                        mockTicket(mockIndex++) to false
                    } else {
                        withContext(Dispatchers.IO) { recognize(item.photo, settings, item.model, rail) }
                    }
                    item.missingArrival = missing
                    item.result = row
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    item.error = e.message?.takeIf { it.startsWith("扫描失败：") }
                        ?.removePrefix("扫描失败：") ?: "请检查网络、接口或票面清晰度"
                } finally {
                    item.running = false
                }
            }
        }
    }

    fun discard() {
        worker?.cancel()
        items.clear()
    }
}

private fun encode(image: ImageProxy, model: String, mock: Boolean): ScanEntry {
    val bounds = image.cropRect
    val source = image.toBitmap()
    // 按取景框裁切并转正，只保留压缩图和小缩略图
    val matrix = Matrix().apply {
        setRotate(image.imageInfo.rotationDegrees.toFloat())
        val scale = minOf(1f, 1800f / maxOf(bounds.width(), bounds.height()))
        postScale(scale, scale)
    }
    val photo = Bitmap.createBitmap(source, bounds.left, bounds.top, bounds.width(), bounds.height(), matrix, true)
    val bytes = ByteArrayOutputStream()
    check(photo.compress(Bitmap.CompressFormat.JPEG, 91, bytes))
    val thumb = Bitmap.createScaledBitmap(photo, 192, 192 * photo.height / photo.width, true)
    if (source !== photo) source.recycle()
    if (photo !== thumb) photo.recycle()
    return ScanEntry(bytes.toByteArray(), thumb, model, mock)
}

private fun mockTicket(index: Int): TrainTicket {
    val date = LocalDate.now(zone).minusDays(index.toLong())
    return TrainTicket(
        "MOCK-$date", date.atTime(10, 23).atZone(zone).toInstant().toEpochMilli(),
        "G1234", "吉林", "上海虹桥", date.atTime(23, 15).atZone(zone).toInstant().toEpochMilli(),
        "", "二等座", "05车06A号", 100000,
    )
}

private fun scanFailure(reason: String): Nothing = error("扫描失败：$reason")

private fun request(photo: ByteArray, settings: ScanSettings, model: String): JSONObject {
    // 仅将裁切后的图片放入用户消息，不记录请求体或密钥
    val data = "data:image/jpeg;base64," + Base64.encodeToString(photo, Base64.NO_WRAP)
    val content = JSONArray()
        .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", data)))
        .put(JSONObject().put("type", "text").put("text", Prompt))
    val message = JSONObject().put("role", "user").put("content", content)
    val body = JSONObject().put("model", model).put("messages", JSONArray().put(message))
    val url = settings.address.removeSuffix("/chat/completions") + "/chat/completions"
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 15000
        connection.readTimeout = 90000
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.setRequestProperty("Authorization", "Bearer " + settings.apiKey())
        connection.outputStream.use { it.write(body.toString().toByteArray()) }
        val status = connection.responseCode
        if (status !in 200..299) scanFailure("接口返回HTTP $status")
        val response = connection.inputStream.bufferedReader().use { it.readText() }
        val text = JSONObject(response).getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").getString("content")
        return JSONObject(text.substring(text.indexOf('{'), text.lastIndexOf('}') + 1))
    } finally {
        connection.disconnect()
    }
}

private suspend fun recognize(
    photo: ByteArray, settings: ScanSettings, model: String, rail: RailLog,
): Pair<TrainTicket, Boolean> {
    val json = request(photo, settings, model)
    fun field(name: String) = if (json.isNull(name)) "" else json.optString(name).trim()
    val ticket = PointsTicket(
        field("orderId"), field("code").uppercase(), LocalDate.parse(field("date")),
        field("origin").removeSuffix("站"), field("destination").removeSuffix("站"),
        field("type"), pointsSeat(field("seat"), field("type")),
    )
    if (ticket.code.isBlank() || ticket.origin.isBlank() || ticket.destination.isBlank()) {
        scanFailure("未读到车次或站名")
    }
    // 优先使用票面出发时刻，RailLog只补时刻和跨日信息
    currentCoroutineContext().ensureActive()
    val schedule = try {
        rail.resolve(ticket)
    } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
        null
    }
    val start = runCatching { LocalTime.parse(field("start"), clock) }.getOrNull()
        ?.let { ticket.date.atTime(it).atZone(zone).toInstant().toEpochMilli() }
        ?: schedule?.start ?: scanFailure("未读到发车时间")
    val end = schedule?.end ?: runCatching { LocalTime.parse(field("arrival"), clock) }.getOrNull()?.let {
        // 票面只有到达时刻时，早于出发时刻表示跨日
        val arrival = ticket.date.atTime(it).atZone(zone)
        val sameDay = arrival.toInstant().toEpochMilli()
        if (sameDay < start) arrival.plusDays(1).toInstant().toEpochMilli() else sameDay
    }
    val cents = field("price").toBigDecimalOrNull()?.movePointRight(2)?.toInt() ?: -1
    return TrainTicket(
        ticket.order, start, ticket.code, ticket.origin, ticket.destination,
        end, "", ticket.type, ticket.seat, cents,
    ) to (end == null)
}
