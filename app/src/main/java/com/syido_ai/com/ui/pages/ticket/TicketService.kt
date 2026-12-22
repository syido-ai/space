package com.syido_ai.com.ui.pages.ticket

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.util.Log
import android.view.WindowManager
import android.util.Xml
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.syido_ai.com.MainActivity
import com.syido_ai.com.ui.pages.ticket.data.TicketDb
import com.syido_ai.com.ui.pages.ticket.data.AutomaticImport
import com.syido_ai.com.ui.pages.ticket.data.TicketParser
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import com.syido_ai.com.ui.pages.ticket.data.RailLog
import com.syido_ai.com.ui.pages.ticket.data.PointsTicket
import com.syido_ai.com.ui.pages.ticket.data.TrainTicket
import java.io.StringWriter
import java.time.LocalDate

internal const val PageTimeoutMillis = 5_000L
internal const val PagePollMillis = 200L

class TicketService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var importing: Job? = null
    private var sheet: ImportSheet? = null

    companion object {
        internal var connected: TicketService? = null
            private set
    }

    private fun closeImport() {
        importing?.cancel()
        sheet?.dispose()
        sheet = null
    }

    private fun openWallet() {
        // 仅在用户确认后将票夹切到前台
        closeImport()
        startActivity(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
    }

    internal fun importTickets() {
        if (Build.VERSION.SDK_INT < 34) return
        if (importing?.isActive == true) return
        closeImport()
        val panel = ImportSheet(this, ::closeImport, ::openWallet)
        sheet = panel
        importing = scope.launch {
            try {
                // 控制中心收起后确认12306在前台再启动导入
                val root = withTimeoutOrNull(PageTimeoutMillis) {
                    var active = rootInActiveWindow
                    while (active?.packageName != "com.MobileTicket") {
                        delay(PagePollMillis)
                        active = rootInActiveWindow
                    }
                    active
                }
                if (root == null) {
                    Toast.makeText(this@TicketService, "请在12306中点击车票磁贴", Toast.LENGTH_SHORT).show()
                    closeImport()
                    return@launch
                }
                panel.show()
                runImport(panel)
            } catch (e: CancellationException) {
                throw e
            } catch (e: WindowManager.BadTokenException) {
                windowUnavailable()
            } catch (e: SecurityException) {
                windowUnavailable()
            } catch (e: IllegalStateException) {
                Log.w("TicketImport", "导入中止：${panel.status}，位置=${e.stackTrace.firstOrNull()}")
                panel.status = e.message ?: "无法完成导入，请重试"
            } catch (e: Exception) {
                Log.w("TicketImport", "导入失败：${e.javaClass.simpleName}")
                panel.status = "无法完成导入，请重新打开12306页面后重试"
            } finally {
                panel.finished = true
            }
        }
    }

    /** 识别页面与等候可用数据共用一次超时，避免WebView空壳被当成失败 */
    private suspend fun awaitPage(
        panel: ImportSheet,
        reader: PointsReader,
        pointsOnly: Boolean = false,
    ): Pair<AccessibilityNodeInfo, List<TrainTicket>> {
        var reason = "请打开12306的本人车票或我的积分页面"
        var attempts = 0
        var sawPointsPage = false
        var diagnostics = "未获取到12306窗口"
        var enterPoints = false
        val result = withTimeoutOrNull(PageTimeoutMillis) {
            var ready: Pair<AccessibilityNodeInfo, List<TrainTicket>>? = null
            while (ready == null) {
                attempts++
                val root = freshRoot()
                if (root != null && root.packageName == "com.MobileTicket") {
                    // 中文在XML中可能被转义，页面识别只读取原始节点
                    val page = withContext(Dispatchers.IO) { snapshot(root) }
                    val matches = if (!page.hasEntries && !page.hasDetail && !page.hasTickets) {
                        root.pointsNodes().size
                    } else 0
                    diagnostics = "节点=${page.count}，文本节点=${page.textCount}，" +
                        "WebView=${page.webViews}，按文字命中=$matches"
                    if (page.hasPointsTitle || pointsOnly) sawPointsPage = true
                    when {
                        page.hasEntries || page.hasDetail || matches > 0 -> {
                            Log.d("TicketImport", "已识别积分内容，$diagnostics")
                            ready = root to emptyList<TrainTicket>()
                        }
                        !page.hasTickets && (page.hasMemberEntry || page.hasPointsWeb && attempts >= 4) -> {
                            enterPoints = true
                            ready = root to emptyList<TrainTicket>()
                        }
                        sawPointsPage && !page.hasTickets -> {
                            panel.status = "正在识别积分明细"
                            reason = "5秒内未读取到乘车积分。请退出「我的积分」，重新进入后再点击车票磁贴"
                        }
                        page.hasTickets && !pointsOnly -> {
                            val rows = withContext(Dispatchers.Default) { TicketParser.parse(page.xml) }
                            if (rows.isNotEmpty()) ready = root to rows
                            else {
                                panel.status = "正在等待12306加载车票"
                                reason = "已识别本人车票，5秒内未读取到完整车票"
                            }
                        }
                        else -> reason = "未读取到车票或积分明细，请退出当前12306页面并重新进入后再试"
                    }
                }
                if (ready == null) delay(PagePollMillis)
            }
            ready
        }
        if (result == null) {
            Log.w("TicketImport", "识别超时，读取${attempts}次，$diagnostics，积分页=$sawPointsPage")
            error(reason)
        }
        if (enterPoints) return reader.enterPoints() to emptyList()
        return result
    }

    /** 刷新无障碍缓存，避免重复读取WebView加载前的节点 */
    internal fun freshRoot(): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT < 34) return null
        clearCache()
        val root = rootInActiveWindow ?: return null
        return root
    }

    private fun windowUnavailable() {
        // 处理权限在启动悬浮窗的瞬间被撤销的情况
        closeImport()
        if (!hasImportAccess()) {
            accessRequested.value = true
            openWallet()
        } else {
            Toast.makeText(this, "无法显示导入面板，请检查无障碍服务", Toast.LENGTH_LONG).show()
        }
    }

    /** 识别任务可独立停止，已开始的查询和入库属于本次导入会话 */
    private suspend fun runImport(panel: ImportSheet) = coroutineScope {
        val reader = PointsReader(this@TicketService, panel)
        val dao = TicketDb.get(this@TicketService).tickets()
        val pending = mutableMapOf<Int, Pair<PointsTicket, Int?>>()
        val slots = Semaphore(3)
        var birthday: LocalDate? = null
        var readingComplete = false
        var direct: List<TrainTicket>? = null
        while (true) {
            val workers = mutableListOf<Job>()
            val timetable = RailLog { panel.stopped }
            var interruption: String? = null
            var latestIndex = 0

            fun submit(ticket: PointsTicket, points: Int?, index: Int) {
                // 仅在Room写入成功后移出待办，手动继续时重查未完成的车票
                pending[index] = ticket to points
                latestIndex = index
                panel.pending = ticket
                panel.latest = null
                val birth = checkNotNull(birthday)
                workers += launch {
                    try {
                        val row = slots.withPermit {
                            if (panel.stopped) return@launch
                            withContext(Dispatchers.IO) { timetable.resolve(ticket, points, birth) }
                        } ?: return@launch
                        val skipped = dao.save(listOf(row), panel.importSessionId, AutomaticImport)
                        panel.imported += 1 - skipped
                        panel.duplicates += skipped
                        pending.remove(index)
                        reader.resetFailures()
                        if (latestIndex == index) panel.latest = row
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("TicketImport", "第${index}张车票处理失败", e)
                    }
                }
            }

            // 停止只取消页面识别，查询任务与识别任务同级，不随之取消
            val scanner = launch(start = CoroutineStart.LAZY) {
                try {
                    pending.toList().forEach { (index, item) -> submit(item.first, item.second, index) }
                    if (readingComplete) return@launch
                    val (root, rows) = awaitPage(panel, reader, pointsOnly = birthday != null)
                    if (rows.isNotEmpty()) {
                        direct = rows
                        panel.total = rows.size
                        panel.recognized = rows.size
                        readingComplete = true
                        return@launch
                    }
                    val current = if (birthday == null) {
                        birthday = panel.askBirthday()
                        awaitPage(panel, reader, pointsOnly = true).first
                    } else root
                    panel.status = "正在识别积分明细"
                    reader.read(current) { ticket, points, index ->
                        // 只统计新解析的条目，网络重试不重复计数
                        panel.recognized = index
                        submit(ticket, points, index)
                    }
                    readingComplete = true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("TicketImport", "页面识别中断", e)
                    interruption = if (e is IllegalStateException) e.message ?: "识别中断" else "页面识别中断"
                }
            }
            panel.onStop = {
                panel.stopped = true
                panel.onStop = null
                panel.status = "正在等待已发出的请求完成"
                scanner.cancel()
            }
            scanner.start()
            scanner.join()
            if (workers.any { it.isActive } && !panel.stopped) {
                panel.status = "正在等待时刻表查询完成"
            }
            workers.joinAll()
            panel.onStop = null
            direct?.let { rows ->
                panel.status = "正在保存车票"
                panel.latest = rows.last()
                try {
                    val skipped = dao.save(rows, panel.importSessionId, AutomaticImport)
                    panel.imported = rows.size - skipped
                    panel.duplicates = skipped
                    reader.resetFailures()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("TicketImport", "保存本人车票失败", e)
                    interruption = "保存车票失败"
                }
            }
            if (interruption == null && pending.isEmpty() && readingComplete) {
                panel.status = "导入完成"
                panel.success = true
                break
            }

            // 中断后等待用户决定，保留访问记录、未完成查询和累计进度
            panel.status = if (panel.stopped) "已停止识别"
                else interruption ?: "还有${pending.size}张车票未能匹配时刻表或保存"
            val resume = CompletableDeferred<Unit>()
            panel.onRetry = {
                panel.onRetry = null
                resume.complete(Unit)
            }
            resume.await()
            panel.stopped = false
            reader.resetFailures()
            panel.status = "正在继续识别"
        }
    }

    override fun onServiceConnected() {
        connected = this
    }

    override fun onDestroy() {
        if (connected === this) connected = null
        closeImport()
        scope.cancel()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = closeImport()

    /** 仅在单次轮询中保存识别结果，日志不含页面原文 */
    private class PageSnapshot {
        var count = 0
        var textCount = 0
        var webViews = 0
        var hasPointsTitle = false
        var hasPointsWeb = false
        var hasMemberEntry = false
        var hasEntries = false
        var hasDetail = false
        var hasTickets = false
        var xml = ""

        fun inspect(value: CharSequence?) {
            if (value.isNullOrBlank()) return
            // 属性分别检查，避免不同节点的文字拼成错误的订单
            val text = value.toString().trim().replace('，', ',')
            if ("我的积分" in text || "积分明细" in text) hasPointsTitle = true
            if (text.isPointsEntry()) hasEntries = true
            if (text.isPointsDetail()) hasDetail = true
            if (text == "本人车票") hasTickets = true
        }
    }

    private fun snapshot(root: AccessibilityNodeInfo): PageSnapshot {
        val page = PageSnapshot()
        val labels = mutableListOf<Pair<String, String>>()
        fun visit(node: AccessibilityNodeInfo) {
            // 直接检查WebView提供的文本，保留本人车票解析所依赖的先后顺序
            page.count++
            if (node.className?.toString()?.endsWith("WebView") == true) page.webViews++
            val text = node.text?.toString().orEmpty()
            val description = node.contentDescription?.toString().orEmpty()
            if (node.className == "android.webkit.WebView" && text.trim() == "我的积分") {
                page.hasPointsWeb = true
            }
            if ("乘车积分" in text || "乘车积分" in description) page.hasMemberEntry = true
            page.inspect(text)
            page.inspect(description)
            page.inspect(node.paneTitle)
            if (text.isNotBlank() || description.isNotBlank()) {
                page.textCount++
                if (node.packageName == "com.MobileTicket") labels.add(text to description)
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { visit(it) }
        }
        visit(root)
        if (!page.hasTickets) return page

        // 本人车票仍交给原有SAX解析器，XML实体由解析器解码
        val writer = StringWriter()
        val xml = Xml.newSerializer()
        xml.setOutput(writer)
        xml.startDocument("UTF-8", true)
        xml.startTag(null, "hierarchy")
        for ((text, description) in labels) {
            xml.startTag(null, "node")
            xml.attribute(null, "package", "com.MobileTicket")
            xml.attribute(null, "text", text)
            xml.attribute(null, "content-desc", description)
            xml.endTag(null, "node")
        }
        xml.endTag(null, "hierarchy")
        xml.endDocument()
        page.xml = writer.toString()
        return page
    }
}

