package com.syido_ai.com.ui.pages.ticket

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.util.Log
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import com.syido_ai.com.ui.pages.ticket.data.PointsTicket
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CompletableDeferred

private typealias Node = AccessibilityNodeInfo

internal fun String.isPointsEntry() =
    startsWith("收入,乘车积分,") || startsWith("使用积分,兑换车票,")

/** 用行程字段识别详情，允许缺少订单号 */
internal fun String.isPointsDetail() =
    (startsWith("车次,") || ",车次," in this) && ",发车日期," in this

/** 部分WebView只在按文字查询时返回虚拟子节点 */
internal fun AccessibilityNodeInfo.pointsNodes(): List<AccessibilityNodeInfo> =
    listOf("乘车积分", "兑换车票").flatMap { findAccessibilityNodeInfosByText(it) }.distinct().filter {
        it.packageName == "com.MobileTicket" &&
            listOf(it.text, it.contentDescription).any { value ->
                value?.toString()?.trim()?.replace('，', ',')?.isPointsEntry() == true
            }
    }

/** 每次点击或翻页后重新获取12306节点，避免对旧窗口执行操作 */
internal class PointsReader(
    private val service: TicketService,
    private val panel: ImportSheet,
) {
    private val visited = mutableSetOf<Pair<String, Int>>()
    private var failures = 0
    private var entryFailures = 0

    /** 只清空连续失败计数，保留本次导入已读取的条目 */
    fun resetFailures() {
        failures = 0
        entryFailures = 0
    }

    private fun Node.label(): String {
        val description = contentDescription?.toString().orEmpty().trim().replace('，', ',')
        if (description.isPointsEntry() || description.isPointsDetail()) return description
        return text?.toString().orEmpty().trim().replace('，', ',').ifBlank { description }
    }
    private fun Node.bounds() = Rect().also { getBoundsInScreen(it) }

    private fun Node.flatten(searchPoints: Boolean = true): List<Node> = buildList {
        fun visit(node: Node) {
            add(node)
            for (i in 0 until node.childCount) node.getChild(i)?.let { visit(it) }
        }
        visit(this@flatten)
        if (searchPoints && none { it.label().isPointsEntry() || it.label().isPointsDetail() }) {
            addAll(this@flatten.pointsNodes())
        }
    }

    private fun page(): List<Node> {
        val root = service.freshRoot()
        check(root != null && root.packageName == "com.MobileTicket") { "已离开12306，停止导入" }
        return root.flatten()
    }

    private fun List<Node>.detail() = firstOrNull {
        it.label().isPointsDetail()
    }

    private fun List<Node>.entries() = filter {
        it.label().isPointsEntry()
    }

    private fun List<Node>.entry(key: Pair<String, Int>): Node? =
        entries().filter { it.label() == key.first }.getOrNull(key.second - 1)

    private fun List<Node>.canReach(node: Node): Boolean {
        val bounds = node.bounds()
        return !bounds.isEmpty && first().bounds().contains(bounds.centerX(), bounds.centerY())
    }

    private fun checkedList(windowId: Int): List<Node> {
        val nodes = page()
        check(nodes.first().windowId == windowId && nodes.detail() == null && nodes.entries().isNotEmpty()) {
            "积分列表已变化，已停止操作"
        }
        return nodes
    }

    /** 核对同名条目的出现顺序，悬浮面板遮挡时仍可直接请求节点点击 */
    private suspend fun clickEntry(windowId: Int, key: Pair<String, Int>): Node? {
        currentCoroutineContext().ensureActive()
        val nodes = checkedList(windowId)
        val current = nodes.entry(key) ?: return null
        if (!nodes.canReach(current)) return null
        val accepted = current.performAction(Node.ACTION_CLICK)
        Log.d("TicketImport", "积分条目ACTION_CLICK=$accepted，可见=${current.isVisibleToUser}，位置=${current.bounds()}")
        if (!accepted) return null
        return waitFor { it.detail() != null }?.detail()
    }

    /** 动作被接受不代表WebView实际滚动，位置改变后才继续读取 */
    private suspend fun scrollList(nodes: List<Node>, target: Node?): List<Node>? {
        val windowId = nodes.first().windowId
        val before = nodes.entries().map { it.label() to it.bounds() }
        suspend fun changed(timeout: Long) = withTimeoutOrNull(timeout) {
            waitFor { list ->
                val after = list.entries()
                list.first().windowId == windowId && after.isNotEmpty() &&
                    after.map { it.label() to it.bounds() } != before
            }
        }
        if (target?.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id) == true) {
            changed(1_000L)?.let {
                Log.d("TicketImport", "ACTION_SHOW_ON_SCREEN定位后列表已移动")
                return it
            }
        }
        // 定位动作无效时仍尝试实际翻页，不因其返回true而跳过滚动
        val current = checkedList(windowId)
        if (current.entries().map { it.label() to it.bounds() } != before) return current
        for (scroll in current.asReversed().filter { it.isScrollable }) {
            if (scroll.performAction(Node.ACTION_SCROLL_FORWARD)) {
                changed(1_600L)?.let {
                    Log.d("TicketImport", "ACTION_SCROLL_FORWARD翻页后列表已移动")
                    return it
                }
                if (target == null) break
            }
        }
        if (target == null && current.none { it.isScrollable }) return null
        // 节点操作未生效时先在面板上方滑动，最后才让出整个列表
        suspend fun swipe(panelTop: Int?): Boolean {
            val fresh = checkedList(windowId)
            if (fresh.entries().map { it.label() to it.bounds() } != before) return false
            val viewport = fresh.first().bounds()
            if (panelTop != null) viewport.bottom = minOf(viewport.bottom, panelTop)
            if (viewport.isEmpty) return false
            val rows = fresh.entries().map { it.bounds() }.filter {
                it.intersect(viewport) && it.height() > 1
            }
            if (rows.size < 2) return false
            val top = rows.minOf { it.top }
            val bottom = rows.maxOf { it.bottom }
            val span = bottom - top
            if (span < viewport.height() / 5) return false
            val x = viewport.exactCenterX()
            val start = bottom - span * 0.12f
            val end = top + span * 0.20f
            val path = Path().apply {
                moveTo(x, start)
                lineTo(x, end)
            }
            Log.d("TicketImport", "上滑积分列表，面板顶部=$panelTop，起点=$start，终点=$end")
            dispatchPath(path, 540L)
            return true
        }
        for (attempt in 1..(if (target == null) 1 else 2)) {
            val top = panel.panelTop() ?: break
            if (!swipe(top)) break
            changed(1_600L)?.let {
                Log.d("TicketImport", "面板上方第${attempt}次短滑后列表已移动")
                return it
            }
            // 探测是否还有下一页时最多发一次手势，避免到底后反复滑动
            if (target == null) {
                val latest = checkedList(windowId)
                return latest.takeIf { it.entries().map { entry -> entry.label() to entry.bounds() } != before }
            }
        }
        val latest = checkedList(windowId)
        if (latest.entries().map { it.label() to it.bounds() } != before) return latest
        val dispatched = panel.withTapArea { swipe(null) }
        // 手势结束就恢复面板，在显示进度的同时等惯性滚动停止
        if (!dispatched) return changed(600L)
        var previous = before
        val moved = withTimeoutOrNull(if (target == null) 1_600L else PageTimeoutMillis) {
            waitFor { list ->
                val after = list.entries().map { it.label() to it.bounds() }
                val stable = list.first().windowId == windowId && after.isNotEmpty() &&
                    after != before && after == previous
                previous = after
                stable
            }
        }
        Log.d("TicketImport", "手势滚动后列表已更新=${moved != null}")
        return moved
    }

    private suspend fun tapCenter(bounds: Rect) {
        val path = Path().apply { moveTo(bounds.exactCenterX(), bounds.exactCenterY()) }
        dispatchPath(path, ViewConfiguration.getTapTimeout().toLong())
    }

    private suspend fun dispatchPath(path: Path, duration: Long) {
        // 轻触和滑动共用系统手势回调，取消导入后不再发起操作
        currentCoroutineContext().ensureActive()
        val stroke = GestureDescription.StrokeDescription(path, 0L, duration)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val result = CompletableDeferred<Boolean>()
        val callback = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription) {
                result.complete(true)
            }

            override fun onCancelled(gestureDescription: GestureDescription) {
                result.complete(false)
            }
        }
        check(service.dispatchGesture(gesture, callback, null)) {
            "系统未接受手势，请重新开启车票无障碍服务"
        }
        val completed = withTimeoutOrNull(PageTimeoutMillis) { result.await() }
        check(completed != null) { "等待手势完成超时" }
        check(completed) { "手势被系统取消" }
    }

    private suspend fun waitFor(test: suspend (List<Node>) -> Boolean): List<Node>? =
        withTimeoutOrNull(PageTimeoutMillis) {
            // 等待WebView完成弹层切换
            var nodes: List<Node>? = null
            while (nodes == null) {
                delay(PagePollMillis)
                val root = service.freshRoot() ?: continue
                check(root.packageName == "com.MobileTicket") { "已离开12306，停止导入" }
                val snapshot = root.flatten()
                if (test(snapshot)) nodes = snapshot
            }
            nodes
        }

    private suspend fun closeDetail(detail: Node): Boolean {
        val label = detail.label()
        val windowId = detail.windowId
        var previous: Rect? = null
        var tapArea: Rect? = null
        panel.status = "正在识别积分明细"
        // WebView先返回文字再完成布局，每次重新读取卡片与遮罩的实际边界
        val ready = waitFor { nodes ->
            val root = nodes.first()
            val current = nodes.detail()
            if (current == null) {
                previous = null
                return@waitFor nodes.entries().isNotEmpty()
            }
            check(root.windowId == windowId && current.label() == label) { "积分详情已变化，已停止点击" }
            val card = current.bounds()
            val mask = current.parent?.bounds()
            if (mask == null || card.isEmpty || !mask.intersect(root.bounds()) || !mask.contains(card)) {
                previous = null
                return@waitFor false
            }
            // 连续两次位置一致才点击上方遮罩，避免点到动画中的详情
            mask.bottom = card.top
            val stable = !mask.isEmpty && card == previous
            previous = card
            if (stable) tapArea = mask
            stable
        }
        if (ready == null) return false
        val mask = tapArea ?: return true
        // 详情卡片的父容器旁有一个空白、全屏、可点击的遮罩节点
        val card = ready.detail() ?: return false
        val container = card.parent
        val backdrop = ready.firstOrNull {
            it != container && it.parent == container?.parent && it.isClickable &&
                it.childCount == 0 && it.label().isBlank() && it.bounds() == container?.bounds()
        }
        if (backdrop?.performAction(Node.ACTION_CLICK) == true) {
            Log.d("TicketImport", "详情遮罩ACTION_CLICK=true")
            return true
        }
        panel.withTapArea {
            val current = page().detail()
            check(current != null && current.windowId == windowId &&
                current.label() == label && current.bounds() == previous) {
                "积分详情已变化，已停止点击"
            }
            tapCenter(mask)
        }
        Log.d("TicketImport", "已点击详情遮罩")
        return true
    }

    private fun List<Node>.memberEntry(): Node? {
        // 会员页上方还有到期和升级提示，只匹配独立入口及其积分数字
        if (none { it.label() == "铁路会员" || it.label() == "会员须知" }) return null
        val label = Regex("""(?:[0-9,]+[\s,]*)?乘车积分(?:[\s,]*[0-9,]+)?""")
        return firstOrNull { node ->
            node.isVisibleToUser && !node.bounds().isEmpty &&
                listOf(node.text, node.contentDescription).any {
                    label.matches(it?.toString().orEmpty().trim().replace('，', ','))
                }
        }
    }

    /** 会员页入口静态可用，先按文字查找，定期补查节点树 */
    private suspend fun awaitMemberEntry(): Node? = withTimeoutOrNull(PageTimeoutMillis) {
        var polls = 0
        var entry: Node? = null
        while (entry == null) {
            val root = service.freshRoot()
            if (root != null) {
                check(root.packageName == "com.MobileTicket") { "已离开12306，停止导入" }
                val candidates = root.findAccessibilityNodeInfosByText("乘车积分")
                if (candidates.isNotEmpty()) {
                    val anchors = root.findAccessibilityNodeInfosByText("铁路会员").ifEmpty {
                        root.findAccessibilityNodeInfosByText("会员须知")
                    }
                    entry = (candidates + anchors).memberEntry()
                }
                if (entry == null && ++polls % 4 == 0) {
                    val nodes = root.flatten(searchPoints = false)
                    if (nodes.detail() == null && nodes.entries().isEmpty()) entry = nodes.memberEntry()
                }
            }
            if (entry == null) delay(60L)
        }
        entry
    }

    private fun List<Node>.emptyPoints(): Boolean {
        // 详情仍在或网页已有内容时禁止返回
        if (detail() != null || entries().isNotEmpty()) return false
        val web = firstOrNull {
            it.className == "android.webkit.WebView" && it.label() == "我的积分"
        } ?: return false
        return (0 until web.childCount).all { index ->
            val child = web.getChild(index)
            child == null || (child.childCount == 0 && child.label().isEmpty())
        }
    }

    /** 首次尝试后允许三次独立重进，每次只在确认积分页后发送一次返回 */
    suspend fun enterPoints(force: Boolean = false): Node {
        panel.status = "正在识别积分明细"
        entryFailures = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            try {
                return openList(force || entryFailures > 0)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                Log.w("TicketImport", "进入积分列表第${entryFailures + 1}次失败：${e.message}")
                if (entryFailures >= 3) throw e
                entryFailures++
                delay(PagePollMillis)
                val root = service.freshRoot()
                if (root != null && root.packageName != "com.MobileTicket") throw e
            }
        }
    }

    private suspend fun openList(force: Boolean): Node {
        var nodes = page()
        if (!force && (nodes.entries().isNotEmpty() || nodes.detail() != null)) return nodes.first()
        // 详情必须先点遮罩，不能用返回键直接关闭
        nodes.detail()?.let { detail ->
            check(closeDetail(detail)) { "未能定位积分详情" }
            nodes = waitFor { it.detail() == null && (it.emptyPoints() ||
                it.entries().isNotEmpty() || it.memberEntry() != null) }
                ?: error("积分详情未关闭")
        }
        val member = nodes.memberEntry()?.takeIf { nodes.entries().isEmpty() && nodes.detail() == null }
        if (member == null && (nodes.emptyPoints() || force && nodes.entries().isNotEmpty())) {
            delay(PagePollMillis * 2)
            val current = page()
            if (!force && current.entries().isNotEmpty()) return current.first()
            val confirmed = current.emptyPoints() || force && current.entries().isNotEmpty()
            if (current.first().windowId == nodes.first().windowId && current.detail() == null && confirmed) {
                check(service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)) {
                    "未能返回铁路会员页"
                }
                Log.d("TicketImport", "已发送返回，等待铁路会员页")
            }
        }
        val entry = member ?: awaitMemberEntry()
            ?: error("5秒内未找到铁路会员页的乘车积分入口")
        val bounds = entry.bounds()
        // 文字本身不可点击时，尝试同一入口的可点击容器
        val clicked = entry.performAction(Node.ACTION_CLICK) ||
            generateSequence(entry.parent) { it.parent }.take(2).firstOrNull {
                it.isClickable && it.windowId == entry.windowId && it.bounds().contains(bounds) &&
                    it.bounds().width() <= bounds.width() * 3 && it.bounds().height() <= bounds.height() * 5
            }?.performAction(Node.ACTION_CLICK) == true
        if (!clicked) {
            panel.withTapArea {
                val fresh = page().memberEntry()
                check(fresh != null && fresh.windowId == entry.windowId && fresh.bounds() == bounds) {
                    "乘车积分入口位置已变化，已停止点击"
                }
                tapCenter(bounds)
            }
        }
        Log.d("TicketImport", "已点击铁路会员页的乘车积分")
        return waitFor { it.entries().isNotEmpty() }?.first()
            ?: error("进入乘车积分后5秒内未读取到列表")
    }

    /** 重进后保留访问记录，同一条读取失败最多恢复三次 */
    suspend fun read(
        root: Node,
        onDetail: (PointsTicket, Int?, Int) -> Unit,
    ) {
        var nodes = root.flatten()
        if (visited.isNotEmpty() && nodes.detail() != null) {
            nodes = enterPoints(force = true).flatten()
        }
        nodes.detail()?.let {
            panel.total = 1
            onDetail(PointsTicket.parse(it.label()) ?: error("积分详情解析失败"), null, 1)
            return
        }
        while (true) {
            try {
                if (readList(nodes, onDetail)) return
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                if (failures >= 3) throw e
                failures++
                Log.w("TicketImport", "识别积分失败，第${failures}次恢复：${e.message}")
            }
            // 独立执行重进，耗尽重进次数后直接交给上层保存已有结果
            nodes = enterPoints(force = true).flatten()
        }
    }

    /** 返回false表示已读取一条详情，需要重进积分页 */
    private suspend fun readList(
        initial: List<Node>,
        onDetail: (PointsTicket, Int?, Int) -> Unit,
    ): Boolean {
        var nodes = initial
        val scrollPositions = mutableSetOf<List<Pair<String, Rect>>>()
        val count = visited.size + 1
        while (true) {
            currentCoroutineContext().ensureActive()
            val entries = nodes.entries()
            check(entries.isNotEmpty()) { "未找到乘车积分，请切换到积分明细或收入积分" }
            // 同分同日的多笔记录按出现次序区分，离屏节点滚动后再点击
            val repeats = mutableMapOf<String, Int>()
            val pending = entries.map { entry ->
                val label = entry.label()
                val occurrence = repeats.getOrDefault(label, 0) + 1
                repeats[label] = occurrence
                entry to (label to occurrence)
            }.filterNot { it.second in visited }
            panel.total = maxOf(panel.total, visited.size + pending.size)
            val windowId = nodes.first().windowId
            val target = pending.firstOrNull { nodes.canReach(it.first) }
            if (target == null) {
                val before = entries.map { it.label() to it.bounds() }
                if (!scrollPositions.add(before)) {
                    check(pending.isEmpty()) { "列表未继续滚动，请重新打开积分明细" }
                    break
                }
                if (pending.isEmpty()) {
                    nodes = scrollList(nodes, null) ?: break
                    continue
                }
            }
            val key = (target ?: pending.first()).second
            panel.status = "正在识别第${count}条积分明细"
            // 保持面板显示，先请求WebView定位目标或翻页
            if (target == null) {
                nodes = scrollList(nodes, pending.first().first) ?: error("未能显示剩余积分明细")
                continue
            }
            val detail = clickEntry(windowId, key) ?: panel.withTapArea {
                val fresh = page()
                check(fresh.first().windowId == windowId) { "积分窗口已变化" }
                fresh.detail()?.let { return@withTapArea it }
                clickEntry(windowId, key) ?: error("面板让位后仍未读取到积分详情")
            }
            val label = key.first
            val ticket = PointsTicket.parse(detail.label())?.copy(redeemed = label.startsWith("使用积分,兑换车票,"))
                ?: error("积分详情解析失败")
            visited += key
            val points = label.substringAfter(',').substringAfter(',').substringBefore("分")
                .replace(",", "").trim().removePrefix("-").toIntOrNull()
            onDetail(ticket, points, count)
            // 查询已在后台运行，直接关闭详情并读取下一条
            check(closeDetail(detail)) { "5秒内无法定位积分详情" }
            // 只确认详情关闭，不等待原页恢复明细
            waitFor {
                it.detail() == null && (it.entries().isNotEmpty() || it.emptyPoints() || it.memberEntry() != null)
            } ?: error("积分列表未恢复")
            return false
        }
        return true
    }
}
