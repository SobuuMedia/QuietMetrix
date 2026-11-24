package com.quietmetrix.server.maintenance

import com.quietmetrix.server.config.AppConfig
import com.quietmetrix.server.persistence.tables.AuthSessions
import com.quietmetrix.server.persistence.tables.CounterBatchReceipts
import com.quietmetrix.server.persistence.tables.CounterBatchReceiptsV2
import com.quietmetrix.server.persistence.tables.CounterCellsV2
import com.quietmetrix.server.persistence.tables.Counters
import com.quietmetrix.server.persistence.tables.CountersQuarantine
import com.quietmetrix.server.persistence.tables.EventCountsDaily
import com.quietmetrix.server.persistence.tables.Projects
import com.quietmetrix.server.persistence.tables.RequestRateBuckets
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.exposed.v1.core.Column
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.koin.ktor.ext.get
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/** Transactions inspect at most 200 rows; the scheduled worker resumes between batches. */
class DataMaintenance(private val database: Database, private val config: AppConfig) {
    private var pending: Iterator<() -> Int>? = null
    private var nextPassAt = 0L

    /** Complete a pass for trusted callers and deterministic maintenance tests. */
    @Synchronized
    fun run(today: LocalDate = LocalDate.now(ZoneOffset.UTC)): Int = batches(today).sumOf { it() }

    /** A process-local cursor is safe to discard: all mutations are idempotent. */
    @Synchronized
    fun runBatch(today: LocalDate = LocalDate.now(ZoneOffset.UTC)): Int {
        if (pending == null && System.currentTimeMillis() < nextPassAt) return 0
        val iterator = pending ?: batches(today).iterator().also { pending = it }
        if (!iterator.hasNext()) { pending = null; nextPassAt = System.currentTimeMillis() + 60_000; return 0 }
        return iterator.next().invoke()
    }

    private fun rowKey(table: Table, row: ResultRow): Op<Boolean> =
        table.primaryKey!!.columns.map { column ->
            @Suppress("UNCHECKED_CAST")
            (column as Column<Any?>) eq row[column]
        }.reduce { left, right -> left and right }

    private fun rows(table: Table, predicate: () -> Op<Boolean>, expire: (ResultRow) -> Boolean = { true },
        sanitize: Boolean = false): Sequence<() -> Int> = sequence {
        var offset = 0L
        var done = false
        while (!done) yield {
            val outcome = transaction(database) {
                val batch = table.selectAll().where { predicate() }
                    .orderBy(*table.primaryKey!!.columns.map { it to SortOrder.ASC }.toTypedArray())
                    .limit(200).offset(offset).toList()
                var removed = 0
                var retained = 0L
                batch.forEach { row ->
                    if (sanitize) {
                        CountersQuarantine.update({ rowKey(table, row) }) {
                            it[payload] = "{}"; it[quarantineDetail] = null
                        }
                    } else if (expire(row)) removed += table.deleteWhere { rowKey(table, row) }
                    else retained++
                }
                Triple(removed, retained, batch.size < 200)
            }
            offset += outcome.second
            done = outcome.third
            outcome.first
        }
    }

    private fun windowExpired(raw: String, cutoff: LocalDate): Boolean {
        val dims = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return false
        val end = dims["end_day"]?.jsonPrimitive?.content?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val days = dims["days"]?.jsonPrimitive?.intOrNull
        val entry = dims["entry_day"]?.jsonPrimitive?.content?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        return (entry != null && entry.isBefore(cutoff)) ||
            (end != null && days != null && end.minusDays(days.toLong() - 1).isBefore(cutoff))
    }

    private fun batches(today: LocalDate): Sequence<() -> Int> = sequence {
        val now = LocalDateTime.now(ZoneOffset.UTC)
        yieldAll(rows(AuthSessions, { AuthSessions.expiresAt lessEq now }))
        yieldAll(rows(RequestRateBuckets, { RequestRateBuckets.expiresAt lessEq now.toEpochSecond(ZoneOffset.UTC) }))
        yieldAll(rows(CounterBatchReceiptsV2, { CounterBatchReceiptsV2.expiresAt lessEq now }))
        yieldAll(rows(CounterBatchReceipts, { CounterBatchReceipts.createdAt less now.minusDays(14) }))
        yieldAll(rows(CountersQuarantine, { CountersQuarantine.quarantinedAt less now.minusDays(7) }))
        yieldAll(rows(CountersQuarantine, {
            (CountersQuarantine.payload neq "{}") or CountersQuarantine.quarantineDetail.isNotNull()
        }, sanitize = true))
        var after = 0L
        while (true) {
            val project = transaction(database) {
                Projects.selectAll().where { Projects.id greater after }.orderBy(Projects.id).limit(1).singleOrNull()
            } ?: break
            val id = project[Projects.id]; after = id
            val retention = config.retentionDays ?: if (config.isCloud) when (project[Projects.planId]) {
                "hobby" -> 90; "startup" -> 365; "business" -> 730; else -> 30
            } else 0
            if (retention <= 0) { yield { 0 }; continue }
            val cutoff = today.minusDays(retention.toLong() - 1)
            yieldAll(rows(Counters, { (Counters.projectId eq id) and (Counters.day less cutoff) }))
            yieldAll(rows(EventCountsDaily, { (EventCountsDaily.projectId eq id) and (EventCountsDaily.day less cutoff) }))
            yieldAll(rows(CounterCellsV2, { (CounterCellsV2.projectId eq id) and (CounterCellsV2.day less cutoff) }))
            yieldAll(rows(CounterCellsV2, {
                (CounterCellsV2.projectId eq id) and (CounterCellsV2.metric inList listOf("unique_window_v2", "witness_window_v2", "funnel_step_v2", "retention_entry_v2", "retention_return_v2"))
            }, { windowExpired(it[CounterCellsV2.dims], cutoff) }))
            yieldAll(rows(Counters, { (Counters.projectId eq id) and (Counters.metric eq "unique_window_v2") },
                { windowExpired(it[Counters.dims], cutoff) }))
        }
    }
}

fun Application.configureDataMaintenance(config: AppConfig) {
    val maintenance = DataMaintenance(get(), config)
    val job = CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
        while (isActive) {
            runCatching { maintenance.runBatch() }.onSuccess { if (it > 0) environment.log.info("Data maintenance removed $it expired rows") }
                .onFailure { environment.log.error("Data maintenance failed", it) }
            delay(1_000)
        }
    }
    monitor.subscribe(ApplicationStopped) { job.cancel() }
}
