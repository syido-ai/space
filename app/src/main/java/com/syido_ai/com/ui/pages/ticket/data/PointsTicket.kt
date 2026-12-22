package com.syido_ai.com.ui.pages.ticket.data

import android.util.Log
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val railwayZone = ZoneId.of("Asia/Shanghai")
private val dayFormat = DateTimeFormatter.ofPattern("yyyy.M.d", java.util.Locale.ROOT)
private val clockFormat = DateTimeFormatter.ofPattern("H:mm", java.util.Locale.ROOT)

private val paddedSeatNumber = Regex("""(?<=车)0([0-9]{2})(?![0-9])""")
private val berthNumber = Regex("""(?<=车)(?:0[0-9]{3}|[0-9]{1,3})(?![0-9])""")
private val standingSeat = Regex("""(?:^|,)(?:([^,\s()（）]+)\s*[(（]\s*)?(无座|无票)\s*[)）]?[, \s]*(\d+)\s*车厢""")

/** 普通座号去掉一个前导零，卧铺号码保留三位 */
internal fun pointsSeat(seat: String, type: String): String = if ('卧' in type) {
    berthNumber.replace(seat) { match ->
        match.value.takeLast(3).padStart(3, '0')
    }
} else {
    paddedSeatNumber.replace(seat, "$1")
}

/** 积分明细不保留乘车人，无积分数值时用负值表示未知票价 */
internal data class PointsTicket(
    val order: String, val code: String, val date: LocalDate,
    val origin: String, val destination: String, val type: String, val seat: String,
    val redeemed: Boolean = false,
) {
    companion object {
        fun parse(text: String): PointsTicket? {
            // 积分有效期紧接座号，先截取车票字段
            val fields = text.replace('，', ',').substringBefore("积分有效期").split(',').map { it.trim() }
            fun after(label: String) = fields.indexOf(label).takeIf { it >= 0 }?.let { fields.getOrNull(it + 1) }
            val day = after("发车日期")?.replace('年', '.')?.replace('月', '.')?.removeSuffix("日") ?: return null
            val date = runCatching { LocalDate.parse(day, dayFormat) }.getOrNull() ?: return null
            val car = fields.indexOfFirst { "车厢座位号" in it }
            val standing = standingSeat.find(fields.joinToString(","))
            val type = standing?.groupValues?.get(1) ?: fields.getOrNull(car - 1).orEmpty()
            val number = fields.getOrNull(car + 1).orEmpty()
            val seat = when {
                standing != null -> "${standing.groupValues[3]}车${standing.groupValues[2]}"
                car < 0 -> fields.lastOrNull { it == "无座" || it == "无票" }.orEmpty()
                else -> fields[car].substringBefore("车厢") + "车" + number + "号"
            }
            return PointsTicket(
                after("订单号").orEmpty(), after("车次") ?: return null, date,
                after("出发站") ?: return null, after("到达站") ?: return null,
                type, pointsSeat(seat, type),
            )
        }
    }
}

/** 每次导入共享版本列表和车次快照，网络请求在IO协程执行 */
internal class RailLog(private val stopped: () -> Boolean = { false }) {
    private val versionFormat = DateTimeFormatter.ofPattern("yyyy.MM.dd", java.util.Locale.ROOT)
    private val schedules = java.util.concurrent.ConcurrentHashMap<Pair<String, String>, String>()
    private val versionLock = Mutex()
    private var versionResult: Result<List<String>>? = null

    private suspend fun versions(): List<String> = versionLock.withLock {
        // 同一批车票共享版本请求和重试次数，断网时避免每张都重试版本接口
        val result = versionResult ?: try {
            Result.success(query("/versions") { body ->
                val array = JSONArray(body)
                List(array.length()) { array.getString(it) }
            })
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            Result.failure<List<String>>(e)
        }
        versionResult = result
        result.getOrThrow()
    }

    private suspend fun <T> query(suffix: String, parse: (String) -> T): T {
        // 首次请求失败后最多重试五次，取消导入时停止排队
        var retries = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            if (stopped()) throw IOException("已停止查询")
            try {
                return parse(request(suffix))
            } catch (e: Exception) {
                if (e !is IOException && e !is org.json.JSONException) throw e
                if (stopped() || retries == 5) throw e
                retries++
                Log.w("TicketImport", "RailLog 第${retries}次重试 $suffix", e)
                delay(400L * retries)
            }
        }
    }

    private fun request(suffix: String): String {
        val url = URL("https://api.raillog.top/api/train-timetables" + suffix)
        Log.d("TicketImport", "RailLog GET $url")
        val connection = url.openConnection() as HttpURLConnection
        // 只提交车次号和版本，不上传订单、乘客、站点或页面
        return try {
            connection.connectTimeout = 6000
            connection.readTimeout = 8000
            val status = connection.responseCode
            Log.d("TicketImport", "RailLog HTTP $status $url")
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            // 按字符分段输出，避免中文时刻表超过Logcat单条日志上限
            val parts = body.ifEmpty { "（空响应）" }.chunked(900)
            parts.forEachIndexed { index, part ->
                Log.d("TicketImport", "RailLog $suffix 响应[${index + 1}/${parts.size}] $part")
            }
            if (status !in 200..299) throw IOException("RailLog HTTP $status")
            body
        } catch (e: IOException) {
            Log.w("TicketImport", "RailLog 请求失败 $url", e)
            throw e
        } finally {
            connection.disconnect()
        }
    }

    suspend fun resolve(ticket: PointsTicket, points: Int? = null, birthday: LocalDate? = null): TrainTicket? {
        // 使用不晚于发车日期的最近快照，按运行方向匹配两个站点
        val target = ticket.date.format(versionFormat)
        val version = versions().lastOrNull { it <= target } ?: return null
        val key = ticket.code to version
        val stops = schedules[key]?.let { JSONArray(it) } ?: run {
            val code = URLEncoder.encode(ticket.code, "UTF-8")
            query("?trainNumber=$code&version=$version") { body ->
                JSONObject(body).getJSONArray("stops")
            }.also { schedules[key] = it.toString() }
        }
        var departure: LocalTime? = null
        var firstDay = 0
        for (index in 0 until stops.length()) {
            val stop = stops.getJSONObject(index)
            val station = stop.optString("station_name")
            val day = stop.optInt("arrive_day_diff")
            val arrival = stop.optString("arrive_time").takeIf { it.isNotBlank() }
                ?.let { LocalTime.parse(it, clockFormat) }
            if (departure == null && station == ticket.origin) {
                departure = LocalTime.parse(stop.getString("start_time"), clockFormat)
                // 经停站可能在午夜前到站、次日发车
                firstDay = day + if (arrival != null && departure < arrival) 1 else 0
            } else if (departure != null && station == ticket.destination && arrival != null) {
                val offset = (day - firstDay).coerceAtLeast(if (arrival < departure) 1 else 0)
                // 按每张车票的乘车日计算周岁，青年加倍积分从2025年10月20日起实施
                val age = birthday?.until(ticket.date)?.years ?: 0
                val rate = when {
                    age >= 60 -> 15
                    age in 14..28 && ticket.date >= LocalDate.of(2025, 10, 20) -> 10
                    else -> 5
                }
                // 兑换车票每积分折合一分钱，直接写入以分为单位的金额
                val price = if (ticket.redeemed) points else points?.let {
                    ((it * 100L + rate / 2) / rate).toInt()
                }
                return TrainTicket(
                    ticket.order, ticket.date.atTime(departure).atZone(railwayZone).toInstant().toEpochMilli(),
                    ticket.code, ticket.origin, ticket.destination,
                    end = ticket.date.plusDays(offset.toLong()).atTime(arrival)
                        .atZone(railwayZone).toInstant().toEpochMilli(),
                    status = "", type = ticket.type, seat = ticket.seat, cents = price ?: -1,
                    estimated = !ticket.redeemed && price != null,
                )
            }
        }
        return null
    }
}
