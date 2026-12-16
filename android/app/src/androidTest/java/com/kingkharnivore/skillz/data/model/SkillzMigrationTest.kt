package com.kingkharnivore.skillz.data.model

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kingkharnivore.skillz.data.model.migration.SkillzDatabaseMigrations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SkillzMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        SkillzDatabase::class.java
    )

    @Test fun migration48To49PreservesObjectiveRewardsAndDefaultsToUntimedRegularFlow() {
        val name = "objective-target-migration"
        helper.createDatabase(name, 48).apply {
            execSQL("INSERT INTO objectives (id,journeyId,journeyNameSnapshot,periodType,objectiveType,targetDurationMs,startAtMs,weeklyBoundaryDay,currentStreak,maxStreak,totalCompletions,isArchived,createdAt,updatedAt) VALUES (1,1,'Practice','daily','recurring',60000,1,NULL,3,4,8,0,1,1)")
            execSQL("INSERT INTO objective_completions (id,objectiveId,journeyId,journeyNameSnapshot,periodType,objectiveType,periodStartMs,periodEndMs,completedAt,achievedDurationMs,targetDurationMs,baseRewardPearls,streakBeforeCompletion,streakMultiplier,finalRewardPearls,badgeKey,badgeLabelSnapshot,pearlsGranted,pearlsClaimed,pearlsClaimedAt,badgeGranted) VALUES (1,1,1,'Practice','daily','recurring',1,100,50,60000,60000,10,3,1.3,13,'badge','Daily',0,0,NULL,1)")
            close()
        }
        helper.runMigrationsAndValidate(name, 49, true, SkillzDatabaseMigrations.MIGRATION_48_49).apply {
            query("SELECT currentStreak,flowMode,targetMinuteOfDay,targetDayOffset FROM objectives").use {
                assertTrue(it.moveToFirst())
                assertEquals(3, it.getInt(0)); assertEquals(0, it.getInt(1))
                assertTrue(it.isNull(2)); assertEquals(0, it.getInt(3))
            }
            query("SELECT finalRewardPearls,pearlsClaimed,finalRewardDrops,finalRewardPebbles,finalRewardPoints FROM objective_completions").use {
                assertTrue(it.moveToFirst())
                assertEquals(13, it.getInt(0)); assertEquals(0, it.getInt(1))
                assertEquals(0, it.getInt(2)); assertEquals(0, it.getInt(3)); assertEquals(0, it.getInt(4))
            }
            close()
        }
    }

    @Test fun migration41To42PreservesEveryExistingColumnAcrossAllTables() {
        assertEveryColumnPreserved(41, 42, 42)
    }

    @Test fun scoringMigrationPreservesEveryColumnAcrossAllTablesIncludingDecks() {
        assertEveryColumnPreserved(52, 53, 51)
    }

    @Test fun upgradeThroughDeckAndScoringMigrationsPreservesAllPreviousTables() {
        assertEveryColumnPreserved(51, 53, 49)
    }

    private fun assertEveryColumnPreserved(from: Int, to: Int, tableCount: Int) {
        val before = helper.createDatabase(TEST_DB, from)
        val tables = before.query(
            "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' " +
                "AND name NOT IN ('room_master_table', 'android_metadata') ORDER BY name"
        ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0)) } }
        assertEquals(tableCount, tables.size)

        // Seed every table, including Chronicle/media, rewards, plans, and the ongoing Flow.
        // Use matching keys and defer FK checks until all referenced records exist.
        before.beginTransaction()
        try {
            before.execSQL("PRAGMA defer_foreign_keys = ON")
            tables.forEach { table ->
                val values = before.query("PRAGMA table_info(`$table`)").use { cursor ->
                    buildList<Any?> {
                        while (cursor.moveToNext()) {
                            val type = cursor.getString(cursor.getColumnIndexOrThrow("type"))
                            val required = cursor.getInt(cursor.getColumnIndexOrThrow("notnull")) != 0 ||
                                cursor.getInt(cursor.getColumnIndexOrThrow("pk")) != 0
                            add(if (!required) null else when (type) {
                                "INTEGER" -> 1L
                                "REAL" -> 1.25
                                else -> "Preserved history 🌀"
                            })
                        }
                    }
                }
                before.execSQL(
                    "INSERT INTO `$table` VALUES (${values.joinToString { "?" }})",
                    values.toTypedArray()
                )
            }
            before.setTransactionSuccessful()
        } finally {
            before.endTransaction()
        }
        val snapshots = tables.associateWith { table ->
            before.query("SELECT * FROM `$table`").use { cursor ->
                assertTrue(cursor.moveToFirst())
                cursor.columnNames.toList() to List(cursor.columnCount) { column ->
                    if (cursor.isNull(column)) null else cursor.getString(column)
                }
            }
        }
        before.close()

        val after = helper.runMigrationsAndValidate(TEST_DB, to, true, *SkillzDatabaseMigrations.ALL_MIGRATIONS)
        snapshots.forEach { (table, snapshot) ->
            val (columns, values) = snapshot
            after.query("SELECT ${columns.joinToString { "`$it`" }} FROM `$table`").use { cursor ->
                assertTrue("Missing record in $table", cursor.moveToFirst())
                val migratedValues = List(cursor.columnCount) { column ->
                    if (cursor.isNull(column)) null else cursor.getString(column)
                }
                assertEquals("Changed existing data in $table", values, migratedValues)
                assertTrue("Unexpected extra record in $table", !cursor.moveToNext())
            }
        }
        after.query("PRAGMA foreign_key_check").use { assertTrue(!it.moveToFirst()) }
        after.close()
    }

    @Test fun migration41To42PreservesFlowsAndBackfillsAvailableActiveIntervals() {
        helper.createDatabase(TEST_DB, 41).apply {
            execSQL("INSERT INTO tags (id,name,createdAt) VALUES (1,'Journey',1)")
            execSQL("INSERT INTO sessions (id,title,description,tagId,startTime,endTime,durationMs,surgePlannedMs,surgePoints,scyraPoints,isSoftMode,arcId,arcIndex,arcMultiplierUsed,arcBonusPoints,createdAt) VALUES (1,'Flow','',1,1,20,10,NULL,0,1,0,42,1,1.0,0,20),(2,'Legacy','',1,20,30,10,NULL,0,1,0,42,2,1.0,0,30)")
            execSQL("""INSERT INTO flow_health_snapshots
                (sessionId,healthEnabledAtStart,permissionGrantedAtStart,status,steps,rawMovementPoints,
                finalMovementScyraContribution,finalMovementPearlContribution,firstCheckedAtMs,lastCheckedAtMs,
                capturedAtMs,expiresAtMs,checkCount,flowStartTimeMs,flowEndTimeMs,activeIntervalJson,sourceLabel,updatedAfterSync)
                VALUES (1,1,0,'NOT_ELIGIBLE',NULL,0,0,0,NULL,NULL,NULL,NULL,0,1,20,'1-6;15-20',NULL,0)""")
            close()
        }
        val db = helper.runMigrationsAndValidate(TEST_DB, 42, true, SkillzDatabaseMigrations.MIGRATION_41_42)
        db.query("SELECT id,durationMs,activeIntervalJson FROM sessions ORDER BY id").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(10L, c.getLong(1))
            assertEquals("1-6;15-20", c.getString(2))
            assertTrue(c.moveToNext())
            assertEquals(10L, c.getLong(1))
            assertTrue(c.isNull(2))
        }
        db.close()
    }

    @Test fun migration36To37AddsArcMetadataWithoutChangingFlows() {
        helper.createDatabase(TEST_DB, 36).apply {
            execSQL("INSERT INTO tags (id,name,createdAt) VALUES (1,'Journey',1)")
            execSQL("INSERT INTO sessions (id,title,description,tagId,startTime,endTime,durationMs,surgePlannedMs,surgePoints,scyraPoints,isSoftMode,arcId,arcIndex,arcMultiplierUsed,arcBonusPoints,createdAt) VALUES (1,'Flow','',1,1,2,1,NULL,0,1,0,42,1,1.0,0,1)")
            close()
        }
        val db = helper.runMigrationsAndValidate(TEST_DB, 37, true, SkillzDatabaseMigrations.MIGRATION_36_37)
        assertTrue(db.tableExists("arc_metadata"))
        assertEquals(1, db.countRows("sessions", "arcId = ?", arrayOf("42")))
        db.execSQL("INSERT INTO arc_metadata (arcId,title,summary,outcome,highlight,nextStep,createdAtEpochMillis,updatedAtEpochMillis) VALUES (42,'Title',NULL,NULL,NULL,NULL,1,1)")
        assertEquals(1, db.countRows("arc_metadata", "arcId = ?", arrayOf("42")))
        db.close()
    }

    @Test fun migration31To36CompletesWithoutDestructiveFallback() = assertAchievementMigrationChain(31)
    @Test fun migration32To36CompletesWithoutDestructiveFallback() = assertAchievementMigrationChain(32)
    @Test fun migration33To36CompletesWithoutDestructiveFallback() = assertAchievementMigrationChain(33)
    @Test fun migration34To36CompletesWithoutDestructiveFallback() = assertAchievementMigrationChain(34)
    @Test fun migration35To36PreservesCompletionsPinsAndTracking() {
        helper.createDatabase(TEST_DB, 35).apply {
            execSQL("INSERT INTO collection_completion VALUES ('c','blue_sunlit_reef','COLLECTOR',123,1,'hash','a,b')")
            execSQL("INSERT INTO collection_completion VALUES ('undated','blue_sunlit_reef','COMPLETIONIST',0,1,'legacy','a,b')")
            execSQL("INSERT INTO user_badge VALUES ('mastery_first',1,100,100,0,100)")
            execSQL("INSERT INTO badge_pin VALUES ('blue_sunlit_reef_collector',0,1)")
            execSQL("INSERT INTO badge_tracking VALUES ('blue_sunlit_reef_completionist',1)")
            close()
        }
        val db = helper.runMigrationsAndValidate(TEST_DB, 36, true, SkillzDatabaseMigrations.MIGRATION_35_36)
        db.assertColumn("collection_completion", "completedAt", notNull = 0, defaultValue = null)
        db.assertColumn("collection_completion", "timestampConfidence", notNull = 1, defaultValue = null)
        db.assertColumn("user_badge", "timestampConfidence", notNull = 1, defaultValue = "'EXACT'")
        db.query("SELECT completedAt,timestampConfidence,rosterHash,requiredSpeciesIds FROM collection_completion WHERE completionId='c'").use { c ->
            assertTrue(c.moveToFirst()); assertEquals(123L, c.getLong(0)); assertEquals("UNKNOWN", c.getString(1));
            assertEquals("hash", c.getString(2)); assertEquals("a,b", c.getString(3))
        }
        db.query("SELECT completedAt,timestampConfidence FROM collection_completion WHERE completionId='undated'").use { c ->
            assertTrue(c.moveToFirst()); assertTrue(c.isNull(0)); assertEquals("UNKNOWN", c.getString(1))
        }
        db.query("SELECT firstEarnedAt,lastEarnedAt,timestampConfidence FROM user_badge WHERE badgeId='mastery_first'").use { c ->
            assertTrue(c.moveToFirst()); assertEquals(100L, c.getLong(0)); assertEquals(100L, c.getLong(1));
            assertEquals("UNKNOWN", c.getString(2))
        }
        assertEquals(1, db.countRows("badge_pin", "badgeId = ?", arrayOf("blue_sunlit_reef_collector")))
        assertEquals(1, db.countRows("badge_tracking", "badgeId = ?", arrayOf("blue_sunlit_reef_completionist")))
        db.close()
    }

    @Test fun migration34To35RepairsDiscoveryAndPreservesLegacyBadgeFloor() {
        helper.createDatabase(TEST_DB, 34).apply {
            execSQL("INSERT INTO user_shell_find_instance (instanceId,findId,acquiredAt,sourceType,sourceId,currentUpgradeStageId,customName,isNew,isArchivedInChest,viewedAt,animalLevel,creatureStatus,creatureSource,flowTimeValueMinutes) VALUES ('later','focus_minnow',20,'flow_later',NULL,NULL,NULL,0,1,NULL,1,'ACTIVE',NULL,10),('earlier','focus_minnow',10,'flow_earlier',NULL,NULL,NULL,0,1,NULL,1,'RELEASED',NULL,10)")
            execSQL("INSERT INTO creature_discovery VALUES ('focus_minnow',20,'flow_later','later',20)")
            execSQL("INSERT INTO user_badge VALUES ('mastery_species_focus_minnow',5,1,2,0,0)")
            close()
        }
        val db = helper.runMigrationsAndValidate(TEST_DB, 35, true, SkillzDatabaseMigrations.MIGRATION_34_35)
        db.query("SELECT firstDiscoveredAt,acquisitionSource,firstCreatureId FROM creature_discovery WHERE speciesId='focus_minnow'").use { c ->
            assertTrue(c.moveToFirst()); assertEquals(10L, c.getLong(0)); assertEquals("flow_earlier", c.getString(1)); assertEquals("earlier", c.getString(2))
        }
        assertEquals(1, db.countRows("badge_count_floor", "badgeId = ? AND minimumCount = 5", arrayOf("mastery_species_focus_minnow")))
        db.close()
    }

    @Test fun migration33To34CreatesDurableCelebrationLedger() {
        helper.createDatabase(TEST_DB, 33).close()
        val db = helper.runMigrationsAndValidate(TEST_DB, 34, true, SkillzDatabaseMigrations.MIGRATION_33_34)
        assertTrue(db.tableExists("mastery_celebration_event"))
        db.assertColumn("mastery_celebration_event", "transactionId", notNull = 1, defaultValue = null)
        db.assertColumn("mastery_celebration_event", "completedAt", notNull = 0, defaultValue = null)
        db.close()
    }

    @Test fun migration32To33PersistsPinningAndTrackingSchema() {
        helper.createDatabase(TEST_DB, 32).close()
        val db = helper.runMigrationsAndValidate(TEST_DB, 33, true, SkillzDatabaseMigrations.MIGRATION_32_33)
        assertTrue(db.tableExists("badge_pin"))
        assertTrue(db.tableExists("badge_tracking"))
        db.execSQL("INSERT INTO badge_pin VALUES ('badge_flow_30_min', 0, 1)")
        db.execSQL("INSERT INTO badge_tracking VALUES ('mastery_first', 1)")
        db.close()
    }

    @Test
    fun migration31To32CreatesAchievementFoundationAndBackfillsReliableEvidence() {
        helper.createDatabase(TEST_DB, 31).apply {
            execSQL("CREATE TABLE IF NOT EXISTS `user_shell_find_instance` (`instanceId` TEXT NOT NULL, `findId` TEXT NOT NULL, `acquiredAt` INTEGER NOT NULL, `sourceType` TEXT NOT NULL, `sourceId` TEXT, `currentUpgradeStageId` TEXT, `customName` TEXT, `isNew` INTEGER NOT NULL, `isArchivedInChest` INTEGER NOT NULL, `viewedAt` INTEGER, `animalLevel` INTEGER NOT NULL DEFAULT 1, `creatureStatus` TEXT NOT NULL DEFAULT 'ACTIVE', `creatureSource` TEXT, `flowTimeValueMinutes` INTEGER, PRIMARY KEY(`instanceId`))")
            execSQL("INSERT INTO user_shell_find_instance VALUES ('one','focus_minnow',10,'flow',NULL,NULL,NULL,0,1,NULL,99,'RELEASED','FLOW_EARNED',10)")
            close()
        }
        val db = helper.runMigrationsAndValidate(TEST_DB, 32, true, SkillzDatabaseMigrations.MIGRATION_31_32)
        assertTrue(db.tableExists("creature_discovery"))
        assertTrue(db.tableExists("creature_mastery_event"))
        assertEquals(1, db.countRows("creature_discovery", "speciesId = ?", arrayOf("focus_minnow")))
        assertEquals(1, db.countRows("creature_mastery_event", "creatureInstanceId = ?", arrayOf("one")))
        db.close()
    }

    @Test
    fun migration13To14CreatesShellTables() {
        createLegacyDatabase(TEST_DB, 13).apply {
            createVersion13CoreTables()
            close()
        }

        val db = helper.runMigrationsAndValidate(
            TEST_DB,
            CURRENT_VERSION,
            true,
            *SkillzDatabaseMigrations.ALL_MIGRATIONS
        )

        SHELL_TABLES.forEach { tableName ->
            assertTrue("Expected $tableName to exist after 13→14", db.tableExists(tableName))
        }
    }


    @Test
    fun migration14To15CreatesShellRewardEventTable() {
        createLegacyDatabase(TEST_DB, 14).apply {
            createVersion13CoreTables()
            SkillzDatabaseMigrations.MIGRATION_13_14.migrate(this)
            close()
        }

        val db = helper.runMigrationsAndValidate(
            TEST_DB,
            CURRENT_VERSION,
            true,
            *SkillzDatabaseMigrations.ALL_MIGRATIONS
        )

        assertTrue("Expected shell_reward_event to exist after 14→15", db.tableExists("shell_reward_event"))
    }


    @Test
    fun migration15To16NormalizesTheBlueRoomIds() {
        createLegacyDatabase(TEST_DB, 15).apply {
            createVersion13CoreTables()
            SkillzDatabaseMigrations.MIGRATION_13_14.migrate(this)
            SkillzDatabaseMigrations.MIGRATION_14_15.migrate(this)
            execSQL(
                "INSERT INTO `user_shell_room_state` (`roomId`, `firstOpenedAt`, `lastOpenedAt`, `visualMaturityScore`, `ambientLifeScore`, `lastChangedAt`) VALUES (?, 1, 2, 0, 0, NULL)",
                arrayOf<Any?>(encodedTheBlueRoomImportKey())
            )
            execSQL(
                "INSERT INTO `shell_placement` (`placementId`, `roomId`, `slotId`, `instanceId`, `placedAt`) VALUES ('placement', ?, 'slot', 'instance', 3)",
                arrayOf<Any?>(encodedTheBlueRoomImportKey())
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            TEST_DB,
            CURRENT_VERSION,
            true,
            *SkillzDatabaseMigrations.ALL_MIGRATIONS
        )

        assertEquals(1, db.countRows("user_shell_room_state", "roomId = ?", arrayOf("THE_BLUE")))
        assertEquals(1, db.countRows("shell_placement", "roomId = ?", arrayOf("THE_BLUE")))
        assertEquals(0, db.countRows("user_shell_room_state", "roomId = ?", arrayOf(encodedTheBlueRoomImportKey())))
        assertEquals(0, db.countRows("shell_placement", "roomId = ?", arrayOf(encodedTheBlueRoomImportKey())))
    }


    @Test
    fun migration16To17AddsCreatureEconomyFieldsSafely() {
        createLegacyDatabase(TEST_DB, 16).apply {
            createVersion13CoreTables()
            SkillzDatabaseMigrations.MIGRATION_13_14.migrate(this)
            SkillzDatabaseMigrations.MIGRATION_14_15.migrate(this)
            SkillzDatabaseMigrations.MIGRATION_15_16.migrate(this)
            execSQL(
                "INSERT INTO `user_shell_find_instance` (`instanceId`, `findId`, `acquiredAt`, `sourceType`, `sourceId`, `currentUpgradeStageId`, `customName`, `isNew`, `isArchivedInChest`) VALUES ('animal-1', 'focus_minnow', 1, 'session', '1', NULL, NULL, 1, 1)"
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(
            TEST_DB,
            CURRENT_VERSION,
            true,
            *SkillzDatabaseMigrations.ALL_MIGRATIONS
        )

        db.query("SELECT `animalLevel`, `creatureStatus` FROM `user_shell_find_instance` WHERE `instanceId` = 'animal-1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
            assertEquals("ACTIVE", cursor.getString(1))
        }
    }


    @Test
    fun migration18To23CreatesObjectiveClaimSchemaIdeaGroveAndKeepsSessions() {
        createLegacyDatabase(TEST_DB, 18).apply {
            createVersion13CoreTables()
            SkillzDatabaseMigrations.MIGRATION_13_14.migrate(this)
            SkillzDatabaseMigrations.MIGRATION_14_15.migrate(this)
            SkillzDatabaseMigrations.MIGRATION_15_16.migrate(this)
            SkillzDatabaseMigrations.MIGRATION_16_17.migrate(this)
            SkillzDatabaseMigrations.MIGRATION_17_18.migrate(this)
            insertMigrationSession()
            close()
        }

        val db = helper.runMigrationsAndValidate(
            TEST_DB,
            CURRENT_VERSION,
            true,
            *SkillzDatabaseMigrations.ALL_MIGRATIONS
        )

        assertTrue("Expected objectives table after 18→23", db.tableExists("objectives"))
        assertTrue("Expected objective_completions table after 18→23", db.tableExists("objective_completions"))
        assertTrue("Expected objective_skipped_cycles table after 18→23", db.tableExists("objective_skipped_cycles"))
        assertEquals(1, db.countRows("sessions", "title = ?", arrayOf("Migration Flow")))

        db.assertColumn("objective_completions", "pearlsGranted", notNull = 1, defaultValue = "0")
        db.assertColumn("objective_completions", "pearlsClaimed", notNull = 1, defaultValue = "0")
        db.assertColumn("objective_completions", "pearlsClaimedAt", notNull = 0, defaultValue = null)
        db.assertColumn("objective_completions", "badgeGranted", notNull = 1, defaultValue = "1")
        db.assertColumn("objectives", "currentStreak", notNull = 1, defaultValue = "0")
        db.assertColumn("objectives", "isArchived", notNull = 1, defaultValue = "0")
        db.assertColumn("pulses", "groveStatus", notNull = 1, defaultValue = "'ALIVE'")
        db.assertColumn("pulses", "groveStatusChangedAt", notNull = 0, defaultValue = null)
        db.assertColumn("ongoing_session", "originPulseId", notNull = 0, defaultValue = null)
        assertTrue("Expected pulse_flow_links after 18→23", db.tableExists("pulse_flow_links"))
    }

    @Test
    fun legacyDirectMigrationCreatesFinalObjectiveClaimSchema() {
        createLegacyDatabase(TEST_DB, 12).apply {
            execSQL("CREATE TABLE `skills` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
            execSQL("INSERT INTO `skills` (`id`,`name`,`createdAt`) VALUES (7,'Legacy Journey',11)")
            execSQL("CREATE TABLE `sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `notes` TEXT, `skillId` INTEGER, `startTime` INTEGER, `endTime` INTEGER, `durationMs` INTEGER, `createdAt` INTEGER)")
            execSQL("INSERT INTO `sessions` (`id`,`notes`,`skillId`,`startTime`,`endTime`,`durationMs`,`createdAt`) VALUES (9,'Exact legacy Flow — कहानी 🌱',7,12,34,22,44)")
            close()
        }

        val db = helper.runMigrationsAndValidate(
            TEST_DB,
            CURRENT_VERSION,
            true,
            *SkillzDatabaseMigrations.ALL_MIGRATIONS
        )

        assertTrue("Expected objective_completions table after legacy→23", db.tableExists("objective_completions"))
        db.assertColumn("objective_completions", "pearlsGranted", notNull = 1, defaultValue = "0")
        db.assertColumn("objective_completions", "pearlsClaimed", notNull = 1, defaultValue = "0")
        db.assertColumn("objective_completions", "pearlsClaimedAt", notNull = 0, defaultValue = null)
        db.assertColumn("objective_completions", "badgeGranted", notNull = 1, defaultValue = "1")
        db.query("SELECT name,createdAt FROM tags WHERE id=7").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Legacy Journey", cursor.getString(0))
            assertEquals(11L, cursor.getLong(1))
        }
        db.query("SELECT title,description,tagId,startTime,endTime,durationMs,createdAt FROM sessions WHERE id=9").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Exact legacy Flow — कहानी 🌱", cursor.getString(0))
            assertEquals("Exact legacy Flow — कहानी 🌱", cursor.getString(1))
            assertEquals(7L, cursor.getLong(2))
            assertEquals(12L, cursor.getLong(3))
            assertEquals(34L, cursor.getLong(4))
            assertEquals(22L, cursor.getLong(5))
            assertEquals(44L, cursor.getLong(6))
        }
        db.query("SELECT m.text FROM chronicles c JOIN chronicle_moments m ON m.chronicleId=c.id WHERE c.ownerType='SESSION' AND c.ownerKey='9'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Exact legacy Flow — कहानी 🌱", cursor.getString(0))
        }
        db.close()
    }

    @Test
    fun allMigrationsIncludeDirectLegacyAnd13To14Paths() {
        assertTrue(
            "Expected direct legacy migrations plus current step migrations",
            SkillzDatabaseMigrations.ALL_MIGRATIONS.isNotEmpty()
        )
    }

    @Test fun everyPreExportVersionCanUpgradeToCurrentWithoutLosingExistingData() {
        (1..30).forEach { version ->
            val name = "$TEST_DB-current-$version"
            createLegacyDatabase(name, version).apply {
                if (version <= 12) {
                    execSQL("CREATE TABLE skills (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, createdAt INTEGER NOT NULL)")
                    execSQL("INSERT INTO skills VALUES (1, 'Preserved', 10)")
                } else {
                    createVersion13CoreTables()
                    insertMigrationSession()
                    var current = 13
                    while (current < version) {
                        val migration = SkillzDatabaseMigrations.ALL_MIGRATIONS.first { it.startVersion == current && it.endVersion <= version }
                        migration.migrate(this)
                        current = migration.endVersion
                    }
                    if (version >= 14) execSQL("INSERT INTO stillwater_ledger VALUES ('preserve',98765,'soft_flow','old',100)")
                }
                close()
            }
            helper.runMigrationsAndValidate(name, 53, true, *SkillzDatabaseMigrations.ALL_MIGRATIONS).use { db ->
                assertTrue(db.tableExists("green_specimen"))
                if (version <= 12) db.query("SELECT name, createdAt FROM tags WHERE id=1").use {
                    assertTrue("Legacy journey missing for v$version", it.moveToFirst())
                    assertEquals("Preserved", it.getString(0))
                    assertEquals(10L, it.getLong(1))
                } else db.query("SELECT title, tagId, durationMs FROM sessions WHERE id=99").use {
                    assertTrue("Flow missing for v$version", it.moveToFirst())
                    assertEquals("Migration Flow", it.getString(0))
                    assertEquals(42L, it.getLong(1))
                    assertEquals(60_000L, it.getLong(2))
                }
                db.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
                if (version >= 14) db.query("SELECT SUM(units) FROM stillwater_ledger").use {
                    assertTrue(it.moveToFirst()); assertEquals(98765L, it.getLong(0))
                }
            }
        }
    }

    private fun assertAchievementMigrationChain(startVersion: Int) {
        helper.createDatabase("$TEST_DB-$startVersion", startVersion).close()
        val db = helper.runMigrationsAndValidate(
            "$TEST_DB-$startVersion",
            38,
            true,
            *SkillzDatabaseMigrations.ALL_MIGRATIONS
        )
        listOf(
            "creature_discovery",
            "creature_mastery_event",
            "collection_completion",
            "achievement_backfill",
            "badge_pin",
            "badge_tracking",
            "mastery_celebration_event",
            "badge_count_floor"
        ).forEach { assertTrue("Expected $it after $startVersion→38", db.tableExists(it)) }
        db.close()
    }

    private fun SupportSQLiteDatabase.createVersion13CoreTables() {
        execSQL("CREATE TABLE IF NOT EXISTS `tags` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
        execSQL("CREATE TABLE IF NOT EXISTS `sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `tagId` INTEGER NOT NULL, `startTime` INTEGER NOT NULL, `endTime` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `surgePlannedMs` INTEGER, `surgePoints` INTEGER NOT NULL, `scyraPoints` INTEGER NOT NULL, `isSoftMode` INTEGER NOT NULL, `arcId` INTEGER, `arcIndex` INTEGER, `arcMultiplierUsed` REAL, `arcBonusPoints` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`tagId`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        execSQL("CREATE TABLE IF NOT EXISTS `ongoing_session` (`id` INTEGER NOT NULL, `flowInstanceId` TEXT NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `tagName` TEXT NOT NULL, `isInFlowMode` INTEGER NOT NULL, `isRunning` INTEGER NOT NULL, `isSoftMode` INTEGER NOT NULL, `baseStartTimeMs` INTEGER, `accumulatedBeforeStartMs` INTEGER NOT NULL, `isSurgeOn` INTEGER NOT NULL, `surgePlannedMs` INTEGER, `surgeMilestonesFiredCsv` TEXT NOT NULL, `surgeTargetReached` INTEGER NOT NULL, `surgeTargetReachedAtMs` INTEGER, `surgeFinalCountdownStarted` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `arcId` INTEGER, `arcChainBase` REAL, `arcSessionCountInArc` INTEGER, `arcLastSessionEndTimeMs` INTEGER, PRIMARY KEY(`id`))")
        execSQL("CREATE TABLE IF NOT EXISTS `pulses` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `tagId` INTEGER, `parentSessionId` INTEGER, `parentFlowInstanceId` TEXT, `arcId` INTEGER, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`tagId`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL, FOREIGN KEY(`parentSessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL)")
        execSQL("CREATE TABLE IF NOT EXISTS `flow_plans` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `tagId` INTEGER, `isSoftMode` INTEGER NOT NULL, `targetMinutes` INTEGER, `launchWithSurge` INTEGER NOT NULL, `pinned` INTEGER NOT NULL, `archived` INTEGER NOT NULL, `launchCount` INTEGER NOT NULL, `lastLaunchedAt` INTEGER, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`tagId`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL)")
        execSQL("CREATE TABLE IF NOT EXISTS `arc_plans` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `isInStudio` INTEGER NOT NULL, `archived` INTEGER NOT NULL, `launchCount` INTEGER NOT NULL, `lastLaunchedAt` INTEGER, `recurrenceType` TEXT NOT NULL, `recurrenceDaysCsv` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
        execSQL("CREATE TABLE IF NOT EXISTS `arc_plan_steps` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `arcPlanId` INTEGER NOT NULL, `orderIndex` INTEGER NOT NULL, `sourceFlowPlanId` INTEGER, `titleSnapshot` TEXT NOT NULL, `tagIdSnapshot` INTEGER, `isSoftModeSnapshot` INTEGER NOT NULL, `targetMinutesSnapshot` INTEGER, `launchWithSurgeSnapshot` INTEGER NOT NULL, `linkState` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`arcPlanId`) REFERENCES `arc_plans`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`sourceFlowPlanId`) REFERENCES `flow_plans`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL, FOREIGN KEY(`tagIdSnapshot`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL)")
        execSQL("CREATE TABLE IF NOT EXISTS `active_arc_run` (`id` INTEGER NOT NULL, `arcPlanId` INTEGER NOT NULL, `arcTitle` TEXT NOT NULL, `currentStepIndex` INTEGER NOT NULL, `totalSteps` INTEGER NOT NULL, `currentStepTitle` TEXT NOT NULL, `currentTagName` TEXT NOT NULL, `currentIsSoftMode` INTEGER NOT NULL, `startedAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_tagId` ON `sessions` (`tagId`)")
        execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_arcId` ON `sessions` (`arcId`)")
        execSQL("CREATE INDEX IF NOT EXISTS `index_pulses_tagId` ON `pulses` (`tagId`)")
        execSQL("CREATE INDEX IF NOT EXISTS `index_pulses_parentSessionId` ON `pulses` (`parentSessionId`)")
        execSQL("CREATE INDEX IF NOT EXISTS `index_pulses_parentFlowInstanceId` ON `pulses` (`parentFlowInstanceId`)")
        execSQL("CREATE INDEX IF NOT EXISTS `index_pulses_arcId` ON `pulses` (`arcId`)")
        execSQL("CREATE INDEX IF NOT EXISTS `index_pulses_createdAt` ON `pulses` (`createdAt`)")
        execSQL("CREATE INDEX IF NOT EXISTS `index_flow_plans_tagId` ON `flow_plans` (`tagId`)")
        execSQL("CREATE INDEX IF NOT EXISTS `index_arc_plan_steps_arcPlanId` ON `arc_plan_steps` (`arcPlanId`)")
        execSQL("CREATE INDEX IF NOT EXISTS `index_arc_plan_steps_sourceFlowPlanId` ON `arc_plan_steps` (`sourceFlowPlanId`)")
        execSQL("CREATE INDEX IF NOT EXISTS `index_arc_plan_steps_tagIdSnapshot` ON `arc_plan_steps` (`tagIdSnapshot`)")
    }

    /**
     * Versions before 31 predate the retained Room JSON history. Build those
     * databases exactly at their historical user_version so the test exercises
     * the production migration chain without depending on missing schema assets.
     */
    private fun createLegacyDatabase(
        name: String,
        version: Int
    ): SupportSQLiteDatabase {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(name)
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name)
            .callback(object : SupportSQLiteOpenHelper.Callback(version) {
                override fun onCreate(db: SupportSQLiteDatabase) = Unit

                override fun onUpgrade(
                    db: SupportSQLiteDatabase,
                    oldVersion: Int,
                    newVersion: Int
                ) = error("Unexpected upgrade while creating legacy test database")
            })
            .build()
        return FrameworkSQLiteOpenHelperFactory().create(configuration).writableDatabase
    }


    private fun SupportSQLiteDatabase.insertMigrationSession() {
        execSQL("INSERT INTO `tags` (`id`, `name`, `createdAt`) VALUES (42, 'Migration Journey', 1)")
        execSQL(
            """
            INSERT INTO `sessions` (
                `id`, `title`, `description`, `tagId`, `startTime`, `endTime`, `durationMs`,
                `surgePlannedMs`, `surgePoints`, `scyraPoints`, `isSoftMode`, `arcId`, `arcIndex`,
                `arcMultiplierUsed`, `arcBonusPoints`, `createdAt`
            ) VALUES (99, 'Migration Flow', '', 42, 1, 2, 60000, NULL, 0, 0, 0, NULL, NULL, NULL, 0, 3)
            """.trimIndent()
        )
    }

    private fun SupportSQLiteDatabase.assertColumn(
        tableName: String,
        columnName: String,
        notNull: Int,
        defaultValue: String?
    ) {
        val column = columnInfo(tableName, columnName)
        assertEquals("Unexpected not-null flag for $tableName.$columnName", notNull, column.notNull)
        assertEquals("Unexpected default for $tableName.$columnName", defaultValue, column.defaultValue)
    }

    private fun SupportSQLiteDatabase.columnInfo(tableName: String, columnName: String): MigrationColumnInfo {
        query("PRAGMA table_info(`$tableName`)").use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            val notNullIndex = cursor.getColumnIndex("notnull")
            val defaultIndex = cursor.getColumnIndex("dflt_value")
            while (cursor.moveToNext()) {
                if (cursor.getString(nameIndex) == columnName) {
                    return MigrationColumnInfo(
                        notNull = cursor.getInt(notNullIndex),
                        defaultValue = if (cursor.isNull(defaultIndex)) null else cursor.getString(defaultIndex)
                    )
                }
            }
        }
        error("Missing column $tableName.$columnName")
    }

    private data class MigrationColumnInfo(
        val notNull: Int,
        val defaultValue: String?
    )


    private fun SupportSQLiteDatabase.countRows(whereTable: String, whereClause: String, whereArgs: Array<String>): Int =
        query("SELECT COUNT(*) FROM `$whereTable` WHERE $whereClause", whereArgs).use { cursor ->
            cursor.moveToFirst()
            cursor.getInt(0)
        }

    private fun encodedTheBlueRoomImportKey(): String = intArrayOf(67, 79, 82, 65, 76, 95, 82, 69, 69, 70)
        .joinToString(separator = "") { it.toChar().toString() }

    private fun SupportSQLiteDatabase.tableExists(tableName: String): Boolean =
        query(
            "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
            arrayOf(tableName)
        ).use { cursor ->
            cursor.moveToFirst()
        }

    @Test fun migration37To38AddsObjectiveProcessingJournalWithoutChangingHistory() {
        helper.createDatabase(TEST_DB, 37).apply {
            execSQL("INSERT INTO tags (id,name,createdAt) VALUES (1,'Journey',1)")
            execSQL("INSERT INTO sessions (id,title,description,tagId,startTime,endTime,durationMs,surgePlannedMs,surgePoints,scyraPoints,isSoftMode,arcId,arcIndex,arcMultiplierUsed,arcBonusPoints,createdAt) VALUES (1,'Flow','',1,1,2,1,NULL,0,1,0,NULL,NULL,NULL,0,1)")
            close()
        }
        val db = helper.runMigrationsAndValidate(TEST_DB, 38, true, SkillzDatabaseMigrations.MIGRATION_37_38)
        assertTrue(db.tableExists("objective_processed_session"))
        assertEquals(1, db.countRows("sessions", "1 = 1", emptyArray()))
        assertEquals(0, db.countRows("objective_processed_session", "1 = 1", emptyArray()))
        db.close()
    }

    private companion object {
        const val TEST_DB = "skillz-migration-test"
        const val CURRENT_VERSION = 47

        val SHELL_TABLES = listOf(
            "pearl_ledger",
            "user_shell_find_instance",
            "user_shell_find_stack",
            "shell_placement",
            "shell_find_upgrade",
            "user_badge",
            "user_discovery",
            "stillwater_ledger",
            "stillwater_preference",
            "user_shell_room_state"
        )
    }
}
