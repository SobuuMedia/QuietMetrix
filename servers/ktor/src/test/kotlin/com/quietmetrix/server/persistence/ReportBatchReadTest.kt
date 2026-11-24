package com.quietmetrix.server.persistence

import com.quietmetrix.server.persistence.tables.CounterCellsV2
import com.quietmetrix.server.persistence.tables.Counters
import com.quietmetrix.server.persistence.tables.Projects
import com.quietmetrix.server.persistence.tables.Users
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class ReportBatchReadTest {
    @Test fun `chart bins and groups never multiply report SQL reads`() {
        val db = Database.connect("jdbc:h2:mem:reportbatch_${java.util.UUID.randomUUID()};DB_CLOSE_DELAY=-1", "org.h2.Driver", "sa", "")
        val anchor = LocalDate.of(2026, 10, 7)
        transaction(db) {
            SchemaUtils.create(Users, Projects, Counters, CounterCellsV2)
            val owner = Users.insert { it[email] = "batch@example.test"; it[passwordHash] = "unused" }[Users.id]
            val project = Projects.insert { it[name] = "Batch"; it[ownerUserId] = owner; it[apiKeyHash] = "unused" }[Projects.id]
            repeat(50) { index ->
                CounterCellsV2.insert {
                    it[projectId] = project; it[day] = anchor; it[hour] = (-1).toShort()
                    it[metric] = "event_v2"; it[platform] = "android"; it[appVersion] = ""; it[country] = ""
                    it[dimsHash] = index.toString().padStart(64, '0'); it[dims] = """{"name":"action_$index"}"""
                    it[n] = 10; it[contributors] = 5
                }
            }
            val repo = ProjectReportRepository(db)
            for (range in listOf("today", "7d", "30d", "90d")) for (compare in listOf(false, true)) {
                val before = statementCount
                val result = repo.read(project, range, anchor, "all", compare)
                assertEquals(2, statementCount - before, "$range compare=$compare")
                assertEquals("insufficient_data", result.overview.getValue("people").state)
            }
        }
    }
}
