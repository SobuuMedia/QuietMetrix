package com.quietmetrix.server.experiments

import java.io.File
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExperimentEditorMigrationTest {
    @Test fun `additive migration preserves old definitions and permits application rollback`() {
        DriverManager.getConnection("jdbc:h2:mem:editor_migration_${java.util.UUID.randomUUID()}").use { connection ->
            connection.createStatement().use { statement ->
                statement.execute("CREATE TABLE experiments (id INT PRIMARY KEY, name VARCHAR(255), variants TEXT)")
                statement.execute("INSERT INTO experiments VALUES (1, 'Original', '[{\"name\":\"a\",\"weight\":50},{\"name\":\"b\",\"weight\":50}]')")
                File("migrations/V39__experiment_editor_metadata.sql").readText().split(';').filter { it.isNotBlank() }.forEach(statement::execute)
                statement.executeQuery("SELECT name, variants, goal_label, activity FROM experiments WHERE id=1").use { row ->
                    assertTrue(row.next()); assertEquals("Original", row.getString("name")); assertTrue(row.getString("variants").contains("\"name\":\"a\"")); assertNull(row.getString("goal_label")); assertNull(row.getString("activity"))
                }
                statement.execute("UPDATE experiments SET goal_label='Books added', activity='[]' WHERE id=1")
                // The old application can continue reading its columns without schema contraction.
                statement.executeQuery("SELECT name, variants FROM experiments WHERE id=1").use { row -> assertTrue(row.next()); assertEquals("Original", row.getString("name")) }
            }
        }
    }
}
