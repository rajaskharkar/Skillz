package com.kingkharnivore.skillz.data.model

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import androidx.room.Room
import com.kingkharnivore.skillz.data.model.migration.SkillzDatabaseMigrations
import com.kingkharnivore.skillz.data.repository.ChronicleRepository
import com.kingkharnivore.skillz.data.repository.PulseRepository
import com.kingkharnivore.skillz.data.repository.shell.IdeaGroveRepository
import com.kingkharnivore.skillz.model.FlowMode
import com.kingkharnivore.skillz.model.state.flow.FlowUiState
import com.kingkharnivore.skillz.model.state.flow.activityTitleSuggestions
import com.kingkharnivore.skillz.model.state.ideagrove.IdeaGroveItemType
import com.kingkharnivore.skillz.model.state.paths.memoryTimeline
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

/** Uses exported historical schemas and the production migration registry; never opens the user's DB. */
class IdeaGroveUpgradeTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), SkillzDatabase::class.java)
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val exactNotes = "  Original idea\nकथा 🐢 — keep spacing  "
    private data class TableSnapshot(val columns: List<String>, val rows: List<List<String?>>)

    @Test fun everyExportedVersionPreservesIdeaJourneysAndExistingMemoriesThroughUpgradeAndReopen() = runBlocking {
        val media = File(context.filesDir, "upgrade-fixture-${UUID.randomUUID()}.bin")
        val payload = byteArrayOf(0, 1, 42, -1, 10)
        media.writeBytes(payload)
        try {
            for (version in 31..49) {
                val name = "idea-upgrade-$version-${UUID.randomUUID()}"
                try {
                    val original = helper.createDatabase(name, version).use { db ->
                        seedJourney(db, version, media.name)
                        snapshot(db)
                    }
                    helper.runMigrationsAndValidate(name, 49, true, *SkillzDatabaseMigrations.ALL_MIGRATIONS).use { db ->
                        assertPreserved(original, db, version)
                        assertHealthy(db)
                    }
                    // Also exercises the no-schema-change app upgrade from an existing v49 DB.
                    val after = openTestDatabase(name).withDatabase { db ->
                        assertPreserved(original, db.openHelper.writableDatabase, version)
                        val chronicle = ChronicleRepository(db, db.chronicleDao())
                        val pulses = PulseRepository(db.pulseDao(), db.sessionDao(), db.tagDao(), db, db.chronicleDao(), chronicle)
                        val grove = IdeaGroveRepository(db, db.ideaGroveDao(), db.pulseDao(), pulses, db.sessionDao(), db.tagDao(), db.chronicleDao())
                        val ideas = grove.observeIdeaGroveItems().first().associateBy { it.pulseId }
                        assertEquals("v$version", 3, ideas.size)
                        assertEquals(IdeaGroveItemType.IDEA, ideas.getValue(1).type)
                        assertEquals(IdeaGroveItemType.COMPLETED_IDEA, ideas.getValue(2).type)
                        assertEquals(IdeaGroveItemType.RAW_PULSE, ideas.getValue(3).type)
                        assertEquals(exactNotes, ideas.getValue(1).description)
                        assertEquals(60_000L, ideas.getValue(1).totalFlowDurationMs)
                        assertEquals(2, memoryTimeline(emptyList(), ideas.values.toList()).size)
                        val suggested = activityTitleSuggestions(emptyList(), emptyList(), FlowUiState(title = "Idea"), ideas.values.toList())
                        assertEquals(setOf(1L, 3L), suggested.map { it.id }.toSet())
                        val draft = db.ongoingSessionDao().getOngoingSession().first()!!
                        assertEquals("idle-idea-draft", draft.flowInstanceId)
                        assertEquals(1L, draft.originPulseId)
                        assertEquals(0L, draft.accumulatedBeforeStartMs)
                        assertEquals(FlowMode.SOFT, draft.mode)
                        assertEquals(3, db.flowPlanDao().observeAll().first().size)
                        assertEquals(if (version >= 45) 2 else 0, db.horizonMemoryDao().observeAll().first().size)
                        val beforeReads = snapshot(db.openHelper.writableDatabase)
                        if (version >= 39) {
                            assertEquals(1L, grove.createIdea("Retry must not duplicate", "No new tag", "existing-idea"))
                            assertEquals(1L, db.sessionDao().findCreatedSession("existing-flow"))
                            assertEquals(media.name, db.chronicleDao().media("media-moment").single().localPath)
                        }
                        assertEquals(beforeReads, snapshot(db.openHelper.writableDatabase))
                        beforeReads
                    }
                    openTestDatabase(name).withDatabase { db ->
                        assertEquals("Reopen v$version", after, snapshot(db.openHelper.writableDatabase))
                        assertHealthy(db.openHelper.writableDatabase)
                    }
                    assertArrayEquals("Media bytes changed for v$version", payload, media.readBytes())
                } finally { context.deleteDatabase(name) }
            }
        } finally { media.delete() }
    }

    @Test fun recentUpgradesPreserveEveryExistingColumnInEveryApplicationTable() {
        for (version in 44..49) {
            val name = "all-data-upgrade-$version-${UUID.randomUUID()}"
            try {
                val before = helper.createDatabase(name, version).use { db ->
                    db.beginTransaction()
                    try {
                        db.execSQL("PRAGMA defer_foreign_keys = ON")
                        tables(db).forEach { insert(db, it) }
                        db.execSQL("UPDATE pulses SET tagId=1,parentSessionId=1")
                        db.execSQL("UPDATE flow_plans SET tagId=1")
                        if (version >= 45) db.execSQL("UPDATE horizon_memories SET sessionId=1")
                        db.setTransactionSuccessful()
                    } finally { db.endTransaction() }
                    assertHealthy(db)
                    snapshot(db)
                }
                // Opening with the registered migrations upgrades and checks every old value.
                openTestDatabase(name).withDatabase { db ->
                    assertPreserved(before, db.openHelper.writableDatabase, version)
                    assertHealthy(db.openHelper.writableDatabase)
                }
            } finally { context.deleteDatabase(name) }
        }
    }

    @Test fun unsupportedDowngradeFailsWithoutErasingDatabase() {
        val name = "future-database-${UUID.randomUUID()}"
        try {
            val before = helper.createDatabase(name, 49).use { db ->
                insert(db, "tags", mapOf("name" to exactNotes))
                db.version = 50
                snapshot(db)
            }
            val attempted = openTestDatabase(name)
            try {
                assertTrue("Unsupported upgrade/downgrade must not recreate the DB",
                    runCatching { attempted.openHelper.writableDatabase }.isFailure)
            } finally { attempted.close() }
            SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                assertEquals(50, db.version)
                db.rawQuery("SELECT name FROM tags", null).use { c ->
                    assertTrue(c.moveToFirst())
                    assertEquals(exactNotes, c.getString(0))
                    assertFalse(c.moveToNext())
                }
                // Reopen the same file read-only: no table or row has been removed.
                before.forEach { (table, expected) ->
                    db.rawQuery("SELECT * FROM `$table`", null).use { c -> assertEquals(expected.rows, rows(c)) }
                }
            }
        } finally { context.deleteDatabase(name) }
    }

    private fun seedJourney(db: SupportSQLiteDatabase, version: Int, mediaPath: String) {
        insert(db, "tags", mapOf("name" to "Workshop"))
        for (id in 1L..2L) insert(db, "sessions", mapOf("id" to id, "title" to "Work $id", "description" to exactNotes,
            "tagId" to 1L, "startTime" to 10L, "endTime" to 60_010L, "durationMs" to 60_000L,
            "isSoftMode" to if (version == 43) "SOFT" else 1L))
        for (id in 1L..3L) insert(db, "pulses", mapOf("id" to id, "title" to "Idea $id", "description" to exactNotes,
            "tagId" to 1L, "parentSessionId" to if (id == 1L) 1L else null,
            "groveStatus" to if (id == 2L) "COMPLETED" else "ALIVE", "groveStatusChangedAt" to 80_000L))
        for (id in 1L..2L) insert(db, "pulse_flow_links", mapOf("id" to id, "pulseId" to id, "sessionId" to id))
        insert(db, "ongoing_session", mapOf("flowInstanceId" to "idle-idea-draft", "title" to "Next step", "description" to exactNotes,
            "tagName" to "Workshop", "originPulseId" to 1L, "originPulseTitleSnapshot" to "Idea 1", "originPulseJourneyNameSnapshot" to "Workshop",
            "isInFlowMode" to 0L, "isRunning" to 0L, "accumulatedBeforeStartMs" to 0L, "isSoftMode" to if (version == 43) "SOFT" else 1L))
        for (id in 1L..3L) insert(db, "flow_plans", mapOf("id" to id, "title" to "Activity $id", "tagId" to 1L,
            "archived" to if (id == 3L) 1L else 0L, "kind" to if (id == 2L) "PLAN" else "HABIT", "completedAt" to if (id == 2L) 60_010L else null))
        if (version >= 39) {
            for ((key, type, owner) in listOf(Triple("pulse-chronicle", "PULSE", "1"), Triple("flow-chronicle", "SESSION", "1"), Triple("draft-chronicle", "ACTIVE_FLOW", "idle-idea-draft"))) {
                insert(db, "chronicles", mapOf("id" to key, "ownerType" to type, "ownerKey" to owner, "draftText" to "Uncommitted draft"))
                insert(db, "chronicle_moments", mapOf("id" to "$key-text", "chronicleId" to key, "type" to "TEXT", "position" to 0L, "text" to exactNotes))
            }
            insert(db, "chronicle_moments", mapOf("id" to "media-moment", "chronicleId" to "pulse-chronicle", "type" to "MEDIA", "position" to 1L))
            insert(db, "chronicle_media_items", mapOf("id" to "photo", "momentId" to "media-moment", "localPath" to mediaPath, "mimeType" to "image/jpeg"))
            insert(db, "pulse_creations", mapOf("creationKey" to "existing-idea", "pulseId" to 1L))
            insert(db, "session_creations", mapOf("flowInstanceId" to "existing-flow", "sessionId" to 1L))
        }
        if (version >= 45) for (id in 1L..2L) insert(db, "horizon_memories", mapOf("flowInstanceId" to "memory-$id", "sourcePlanId" to id,
            "kind" to if (id == 1L) "HABIT" else "PLAN", "sessionId" to id, "mode" to 1L))
        assertHealthy(db)
    }

    /** Populate required historical columns without inventing columns absent in that version. */
    private fun insert(db: SupportSQLiteDatabase, table: String, overrides: Map<String, Any?> = emptyMap()) {
        val values = linkedMapOf<String, Any?>()
        db.query("PRAGMA table_info(`$table`)").use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1)
                values[name] = if (overrides.containsKey(name)) overrides[name]
                else if (c.getInt(3) == 0 && c.getInt(5) == 0) null
                else when (c.getString(2)) { "INTEGER" -> 1L; "REAL" -> 1.25; else -> "Preserved 🌀" }
            }
        }
        db.execSQL("INSERT INTO `$table` (${values.keys.joinToString { "`$it`" }}) VALUES (${values.keys.joinToString { "?" }})", values.values.toTypedArray())
    }

    private fun tables(db: SupportSQLiteDatabase): List<String> = db.query(
        "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT IN ('room_master_table','android_metadata') ORDER BY name"
    ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    private fun snapshot(db: SupportSQLiteDatabase) = tables(db).associateWith { table ->
        db.query("SELECT * FROM `$table`").use { TableSnapshot(it.columnNames.toList(), rows(it)) }
    }
    private fun rows(c: Cursor): List<List<String?>> = buildList {
        while (c.moveToNext()) add(List(c.columnCount) { column ->
            when (c.getType(column)) {
                Cursor.FIELD_TYPE_NULL -> null
                Cursor.FIELD_TYPE_BLOB -> android.util.Base64.encodeToString(c.getBlob(column), android.util.Base64.NO_WRAP)
                else -> c.getString(column)
            }
        })
    }.sortedBy { it.toString() }

    private fun assertPreserved(before: Map<String, TableSnapshot>, db: SupportSQLiteDatabase, fromVersion: Int) {
        before.forEach { (table, old) ->
            // v43 was an intermediate TEXT enum build; the registered repair preserves the mode as INTEGER.
            val expected = old.rows.map { row -> old.columns.mapIndexed { index, column ->
                if (fromVersion == 43 && table in setOf("sessions", "ongoing_session") && column == "isSoftMode")
                    when (row[index]) { "FLOW" -> "0"; "SOFT" -> "1"; "POWER" -> "2"; else -> row[index] }
                else row[index]
            } }.sortedBy { it.toString() }
            db.query("SELECT ${old.columns.joinToString { "`$it`" }} FROM `$table`").use { c ->
                val remaining = rows(c).toMutableList()
                expected.forEach { row -> assertTrue("Lost or changed row in $table upgrading v$fromVersion: $row", remaining.remove(row)) }
            }
        }
    }
    private fun openTestDatabase(name: String): SkillzDatabase =
        Room.databaseBuilder(context, SkillzDatabase::class.java, name)
            .addMigrations(*SkillzDatabaseMigrations.ALL_MIGRATIONS)
            .build()

    private inline fun <T> SkillzDatabase.withDatabase(block: (SkillzDatabase) -> T): T =
        try { block(this) } finally { close() }

    private fun assertHealthy(db: SupportSQLiteDatabase) {
        db.query("PRAGMA foreign_key_check").use { assertFalse("Broken foreign keys", it.moveToFirst()) }
        db.query("PRAGMA integrity_check").use { assertTrue(it.moveToFirst()); assertEquals("ok", it.getString(0)) }
    }
}
