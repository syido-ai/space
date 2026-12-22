package com.syido_ai.com.ui.pages.ticket.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import javax.xml.parsers.SAXParserFactory

private val ticketZone = ZoneId.of("Asia/Shanghai")

private fun TrainTicket.departureDate() = Instant.ofEpochMilli(start).atZone(ticketZone).toLocalDate()

@Entity(indices = [Index(value = ["trashed", "code", "start"])])
data class TrainTicket(
    val orderId: String,
    val start: Long,
    val code: String,
    val origin: String,
    val destination: String,
    val end: Long?,
    val status: String,
    val type: String,
    val seat: String,
    val cents: Int,
    val note: String = "",
    @ColumnInfo(defaultValue = "0") val trashed: Long = 0,
    @ColumnInfo(defaultValue = "0") val importedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "0") val modifiedAt: Long = importedAt,
    @ColumnInfo(defaultValue = "0") val estimated: Boolean = false,
    @ColumnInfo(defaultValue = "0") val deletedAt: Long = 0,
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
)

/** 保存最近分配的删除批次号，恢复车票后也继续递增 */
@Entity
internal data class TicketTrashCounter(@PrimaryKey val id: Int, val value: Long)

@Dao
abstract class TicketDao {
    @Query("SELECT * FROM TrainTicket WHERE trashed = 0 ORDER BY start DESC, code, id DESC")
    abstract fun observe(): Flow<List<TrainTicket>>

    @Query("SELECT * FROM TrainTicket WHERE trashed > 0 ORDER BY deletedAt DESC, trashed DESC, id DESC")
    abstract fun observeTrash(): Flow<List<TrainTicket>>

    @Query("INSERT OR IGNORE INTO TicketTrashCounter (id, value) VALUES (1, 0)")
    protected abstract suspend fun initializeTrashCounter()

    @Query("UPDATE TicketTrashCounter SET value = value + 1 WHERE id = 1")
    protected abstract suspend fun advanceTrashCounter()

    @Query("SELECT value FROM TicketTrashCounter WHERE id = 1")
    protected abstract suspend fun currentTrashOrder(): Long

    private suspend fun nextTrashOrder(): Long {
        initializeTrashCounter()
        advanceTrashCounter()
        return currentTrashOrder()
    }

    @Query("UPDATE TrainTicket SET trashed = :order, deletedAt = :now, modifiedAt = :now WHERE id = :id AND trashed = 0")
    protected abstract suspend fun moveToTrash(id: Long, order: Long, now: Long): Int

    @Query("UPDATE TrainTicket SET trashed = :order, deletedAt = :now, modifiedAt = :now WHERE trashed = 0")
    protected abstract suspend fun moveAllToTrash(order: Long, now: Long): Int

    @Query("UPDATE TrainTicket SET trashed = 0, deletedAt = 0, modifiedAt = :now WHERE id = :id AND trashed > 0")
    abstract suspend fun restore(id: Long, now: Long = System.currentTimeMillis()): Int

    @Query("UPDATE TrainTicket SET trashed = 0, deletedAt = 0, modifiedAt = :now WHERE trashed = :order AND trashed > 0")
    abstract suspend fun restoreBatch(order: Long, now: Long = System.currentTimeMillis()): Int

    /** 在同一事务中分配删除顺序并移动单张车票 */
    @Transaction
    open suspend fun trash(id: Long): Int =
        moveToTrash(id, nextTrashOrder(), System.currentTimeMillis())

    /** 同批车票共用删除顺序和删除时间 */
    @Transaction
    open suspend fun trashAll(): Int = moveAllToTrash(nextTrashOrder(), System.currentTimeMillis())

    @Insert
    protected abstract suspend fun insert(row: TrainTicket)

    @Update
    protected abstract suspend fun update(row: TrainTicket): Int

    @Query("""SELECT * FROM TrainTicket WHERE trashed = 0 AND code = :code
        AND origin = :origin AND destination = :destination
        AND start >= :day AND start < :next ORDER BY id DESC LIMIT 1""")
    protected abstract suspend fun find(
        code: String,
        origin: String,
        destination: String,
        day: Long,
        next: Long,
    ): TrainTicket?

    private suspend fun match(row: TrainTicket): TrainTicket? {
        val day = row.departureDate()
        return find(
            row.code,
            row.origin,
            row.destination,
            day.atStartOfDay(ticketZone).toInstant().toEpochMilli(),
            day.plusDays(1).atStartOfDay(ticketZone).toInstant().toEpochMilli(),
        )
    }

    @Transaction
    open suspend fun edit(original: TrainTicket, edited: TrainTicket) {
        // 回收站恢复的同程副本仍可独立编辑
        val row = edited.copy(code = edited.code.trim().uppercase())
        if (original.code != row.code || original.departureDate() != row.departureDate() ||
            original.origin != row.origin || original.destination != row.destination
        ) {
            check(match(row) == null) { "已有相同行程的车票" }
        }
        val changed = row.copy(id = original.id, importedAt = original.importedAt, modifiedAt = System.currentTimeMillis())
        check(update(changed) == 1) { "原车票已变更" }
    }

    @Transaction
    open suspend fun save(rows: List<TrainTicket>): Int {
        // 出发日期、车次和起终点站都相同才去重
        var skipped = 0
        for (incoming in rows) {
            val row = incoming.copy(code = incoming.code.trim().uppercase())
            val old = match(row)
            if (old == null) {
                val now = System.currentTimeMillis()
                insert(row.copy(id = 0, importedAt = now, modifiedAt = now))
                continue
            }
            skipped++
            // 实付金额优先于积分估算，重复导入不覆盖用户备注
            val merged = when {
                row.cents < 0 -> old
                row.estimated && !old.estimated && old.cents >= 0 -> old
                row.estimated -> old.copy(cents = row.cents, estimated = true)
                else -> row.copy(
                    id = old.id,
                    note = old.note,
                    end = row.end ?: old.end,
                    importedAt = old.importedAt,
                    modifiedAt = old.modifiedAt,
                )
            }.copy(orderId = old.orderId.ifBlank { row.orderId })
            if (merged != old) update(merged.copy(modifiedAt = System.currentTimeMillis()))
        }
        return skipped
    }
}

@Database(entities = [TrainTicket::class, TicketTrashCounter::class], version = 1, exportSchema = false)
abstract class TicketDb : RoomDatabase() {
    abstract fun tickets(): TicketDao

    companion object {
        private var instance: TicketDb? = null

        @Synchronized
        fun get(context: Context) = instance ?: Room.databaseBuilder(
            context.applicationContext, TicketDb::class.java, "tickets-v1.db"
        ).build().also { instance = it }
    }
}

object TicketParser {
    private val date = Regex("""乘车日期[:：]\s*(\d{4})年(\d+)月(\d+)日""")
    private val train = Regex("""([A-Z0-9]+)车次,起止站:([^,]+?)至([^,]+),乘车时间:(\d\d:\d\d)至(\d\d:\d\d),车票状态:([^,]+),(?:[^,]*,)*?([^,]+),金额:([\d.]+)元""")
    private val order = Regex("""订单号:([A-Za-z0-9]+)""")
    private val separator = Regex("""\s*,\s*""")

    fun parse(xml: String): List<TrainTicket> {
        val rows = mutableListOf<TrainTicket>()
        var day: LocalDate? = null
        var title = false
        // 只读取12306无障碍节点的票面字段
        SAXParserFactory.newInstance().newSAXParser().parse(
            InputSource(StringReader(xml.removePrefix("\uFEFF"))), object : DefaultHandler() {
                override fun startElement(uri: String?, local: String?, name: String?, a: Attributes) {
                    if (a.getValue("package") != "com.MobileTicket") return
                    val text = a.getValue("text").orEmpty().ifBlank { a.getValue("content-desc").orEmpty() }.trim()
                    if (text == "本人车票") title = true
                    date.find(text)?.destructured?.let { (y, m, d) ->
                        day = LocalDate.of(y.toInt(), m.toInt(), d.toInt())
                    }
                    val current = day ?: return
                    val normalized = text.replace('，', ',').replace('：', ':').replace(separator, ",")
                    val g = train.find(normalized)?.groupValues ?: return
                    val seat = g[7].split(Regex("""\s+"""), limit = 2)
                    val start = current.atTime(LocalTime.parse(g[4])).atZone(ticketZone)
                    val end = current.atTime(LocalTime.parse(g[5])).atZone(ticketZone)
                    rows += TrainTicket(
                        order.find(normalized)?.groupValues?.get(1).orEmpty(),
                        start.toInstant().toEpochMilli(), g[1], g[2], g[3],
                        (if (end < start) end.plusDays(1) else end).toInstant().toEpochMilli(),
                        g[6], seat.first(),
                        pointsSeat(seat.getOrNull(1).orEmpty().replace(" ", ""), seat.first()),
                        g[8].toBigDecimal().movePointRight(2).intValueExact(),
                    )
                }
            }
        )
        return if (title) rows else emptyList()
    }
}


