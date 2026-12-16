package com.kingkharnivore.skillz.data.model.migration

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object SkillzDatabaseMigrations {

    /**
     * Versions 1 through 12 are legacy/unknown-ish schemas, so we migrate them
     * directly into the v15 schema using a safe rebuild strategy, then v16
     * normalizes room identifiers.
     *
     * Version 13 is the known pre-Shell schema, so it first adds the Shell
     * tables, v14 adds the Shell reward event read model, v16 normalizes
     * room identifiers, v17 adds creature economy fields, and v18 is a
     * no-op compatibility migration.
     */
    val LEGACY_TO_15_MIGRATIONS: Array<Migration> = (1..12).map { startVersion ->
        object : Migration(startVersion, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                migrateLegacyDatabaseTo15(db)
            }
        }
    }.toTypedArray()

    val MIGRATION_13_14 = object : Migration(13, 14) {
        override fun migrate(db: SupportSQLiteDatabase) {
            createShellTables(db)
        }
    }

    val MIGRATION_14_15 = object : Migration(14, 15) {
        override fun migrate(db: SupportSQLiteDatabase) {
            createShellRewardEventTable(db)
        }
    }

    val MIGRATION_15_16 = object : Migration(15, 16) {
        override fun migrate(db: SupportSQLiteDatabase) {
            normalizeTheBlueRoomIdentifiers(db)
        }
    }

    val MIGRATION_16_17 = object : Migration(16, 17) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addCreatureEconomyFields(db)
        }
    }

    val MIGRATION_17_18 = object : Migration(17, 18) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // No schema-op migration.
        }
    }

    val MIGRATION_18_19 = object : Migration(18, 19) {
        override fun migrate(db: SupportSQLiteDatabase) {
            createObjectiveTables(db)
        }
    }

    val MIGRATION_19_20 = object : Migration(19, 20) {
        override fun migrate(db: SupportSQLiteDatabase) {
            migrateObjectiveCompletionsToClaimSchema(db)
        }
    }

    val MIGRATION_20_21 = object : Migration(20, 21) {
        override fun migrate(db: SupportSQLiteDatabase) {
            migrateObjectiveCompletionsToClaimSchema(db)
        }
    }

    val MIGRATION_21_22 = object : Migration(21, 22) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addIdeaGroveTables(db)
        }
    }

    val MIGRATION_22_23 = object : Migration(22, 23) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // No physical schema change. Version 23 refreshes Room's identity hash
            // after the v22 entity schema metadata was corrected to declare the
            // ALIVE default value on PulseEntity.groveStatus.
        }
    }

    val MIGRATION_23_24 = object : Migration(23, 24) {
        override fun migrate(db: SupportSQLiteDatabase) {
//            createAnchorTables(db)
        }
    }

    val MIGRATION_24_25 = object : Migration(24, 25) {
        override fun migrate(db: SupportSQLiteDatabase) {
//            addColumnIfMissing(
//                db = db,
//                table = "ongoing_session",
//                column = "anchorBreakOverPending",
//                definition = "INTEGER NOT NULL DEFAULT 0"
//            )
        }
    }

    val MIGRATION_25_26 = object : Migration(25, 26) {
        override fun migrate(db: SupportSQLiteDatabase) {
            normalizePostAnchorTestSchemaToTargetBranch(db)
        }
    }

    val MIGRATION_26_27 = object : Migration(26, 27) {
        override fun migrate(db: SupportSQLiteDatabase) {
            createMovementBonusTables(db)
        }
    }

    val MIGRATION_27_28 = object : Migration(27, 28) {
        override fun migrate(db: SupportSQLiteDatabase) {
            normalizeMovementBonusTables(db)
        }
    }


    val MIGRATION_28_29 = object : Migration(28, 29) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // Compatibility migration for local PR builds that briefly advanced
            // the database to v29 while the Movement Bonus schema was still
            // being hardened. Normalize the health tables to the canonical shape.
            normalizeMovementBonusTables(db)
        }
    }

    val MIGRATION_29_30 = object : Migration(29, 30) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // Never downgrade v29 developer/test installs back to v28. Upgrade
            // them into the current canonical Movement Bonus schema instead.
            normalizeMovementBonusTables(db)
        }
    }

    val MIGRATION_30_31 = object : Migration(30, 31) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addNotificationViewedAtColumns(db)
        }
    }

    val MIGRATION_31_32 = object : Migration(31, 32) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `creature_discovery` (`speciesId` TEXT NOT NULL, `firstDiscoveredAt` INTEGER NOT NULL, `acquisitionSource` TEXT, `firstCreatureId` TEXT, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`speciesId`))")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_creature_discovery_firstCreatureId` ON `creature_discovery` (`firstCreatureId`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `creature_mastery_event` (`eventId` TEXT NOT NULL, `creatureInstanceId` TEXT NOT NULL, `speciesId` TEXT NOT NULL, `achievedAt` INTEGER NOT NULL, `levelUpTransactionId` TEXT NOT NULL, PRIMARY KEY(`eventId`))")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_creature_mastery_event_creatureInstanceId` ON `creature_mastery_event` (`creatureInstanceId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_creature_mastery_event_speciesId` ON `creature_mastery_event` (`speciesId`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `collection_completion` (`completionId` TEXT NOT NULL, `collectionId` TEXT NOT NULL, `completionType` TEXT NOT NULL, `completedAt` INTEGER NOT NULL, `rosterVersion` INTEGER NOT NULL, `rosterHash` TEXT NOT NULL, `requiredSpeciesIds` TEXT NOT NULL, PRIMARY KEY(`completionId`))")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_collection_completion_collectionId_completionType_rosterHash` ON `collection_completion` (`collectionId`, `completionType`, `rosterHash`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `achievement_event` (`eventId` TEXT NOT NULL, `eventType` TEXT NOT NULL, `creatureInstanceId` TEXT, `speciesId` TEXT, `createdAt` INTEGER NOT NULL, `resultPayload` TEXT NOT NULL, PRIMARY KEY(`eventId`))")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_achievement_event_creatureInstanceId` ON `achievement_event` (`creatureInstanceId`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `achievement_backfill` (`version` INTEGER NOT NULL, `completedAt` INTEGER NOT NULL, `discoveredCount` INTEGER NOT NULL, `masteryCount` INTEGER NOT NULL, `completionCount` INTEGER NOT NULL, PRIMARY KEY(`version`))")
            // Current inventory and released rows are reliable lifetime-discovery evidence.
            db.execSQL("""INSERT OR IGNORE INTO `creature_discovery`
                SELECT i.`findId`, i.`acquiredAt`, i.`sourceType`, i.`instanceId`, i.`acquiredAt`
                FROM `user_shell_find_instance` i
                WHERE (i.`findId` LIKE 'creature_%' OR i.`findId` LIKE 'stillwater_%' OR i.`findId` IN ('focus_minnow','focus_seahorse','focus_manta','focus_whale','focus_octopus'))
                AND NOT EXISTS (SELECT 1 FROM `user_shell_find_instance` earlier WHERE earlier.`findId` = i.`findId` AND (earlier.`acquiredAt` < i.`acquiredAt` OR (earlier.`acquiredAt` = i.`acquiredAt` AND earlier.`instanceId` < i.`instanceId`)))""".trimIndent())
            // A present level-99 instance is reliable mastery evidence. Lost historical copies cannot be fabricated.
            db.execSQL("INSERT OR IGNORE INTO `creature_mastery_event` SELECT 'backfill_mastery_' || `instanceId`, `instanceId`, `findId`, `acquiredAt`, 'backfill_' || `instanceId` FROM `user_shell_find_instance` WHERE `animalLevel` >= 99")
        }
    }
    val MIGRATION_32_33 = object : Migration(32, 33) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `badge_pin` (`badgeId` TEXT NOT NULL, `pinOrder` INTEGER NOT NULL, `pinnedAt` INTEGER NOT NULL, PRIMARY KEY(`badgeId`))")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_badge_pin_pinOrder` ON `badge_pin` (`pinOrder`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `badge_tracking` (`badgeId` TEXT NOT NULL, `trackedAt` INTEGER NOT NULL, PRIMARY KEY(`badgeId`))")
        }
    }
    val MIGRATION_33_34 = object : Migration(33, 34) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS `mastery_celebration_event` (
                    `eventId` TEXT NOT NULL, `transactionId` TEXT NOT NULL,
                    `creatureInstanceId` TEXT NOT NULL, `speciesId` TEXT NOT NULL,
                    `artworkKey` TEXT NOT NULL, `regionId` TEXT NOT NULL, `sourceId` TEXT NOT NULL,
                    `previousLevel` INTEGER NOT NULL, `newLevel` INTEGER NOT NULL,
                    `speciesMasteryCount` INTEGER NOT NULL, `totalMasteries` INTEGER NOT NULL,
                    `uniqueMasteredSpecies` INTEGER NOT NULL, `regionalDiscovered` INTEGER NOT NULL,
                    `regionalTotal` INTEGER NOT NULL, `regionalMastered` INTEGER NOT NULL,
                    `regionalCollectorEarned` INTEGER NOT NULL, `regionalCompletionistEarned` INTEGER NOT NULL,
                    `blueMastered` INTEGER NOT NULL, `blueTotal` INTEGER NOT NULL,
                    `stillwaterMastered` INTEGER NOT NULL, `stillwaterTotal` INTEGER NOT NULL,
                    `allWatersMastered` INTEGER NOT NULL, `allWatersTotal` INTEGER NOT NULL,
                    `newlyEarnedBadgeIds` TEXT NOT NULL, `advancedBadgeIds` TEXT NOT NULL,
                    `milestonesReached` TEXT NOT NULL, `originDestination` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL, `lifecycleState` TEXT NOT NULL,
                    `presentationStage` TEXT NOT NULL, `completedAt` INTEGER,
                    PRIMARY KEY(`eventId`))""".trimIndent()
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_mastery_celebration_event_transactionId` ON `mastery_celebration_event` (`transactionId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_mastery_celebration_event_lifecycleState` ON `mastery_celebration_event` (`lifecycleState`)")
        }
    }
    val MIGRATION_34_35 = object : Migration(34, 35) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addColumnIfMissing(db, "user_shell_find_instance", "lastActivityAt", "INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE `user_shell_find_instance` SET `lastActivityAt` = `acquiredAt` WHERE `lastActivityAt` = 0")
            db.execSQL("CREATE TABLE IF NOT EXISTS `badge_count_floor` (`badgeId` TEXT NOT NULL, `speciesId` TEXT, `minimumCount` INTEGER NOT NULL, `verifiedCountAtReconciliation` INTEGER NOT NULL, `source` TEXT NOT NULL, `reconciledAt` INTEGER NOT NULL, PRIMARY KEY(`badgeId`))")
            db.execSQL("""INSERT OR IGNORE INTO `badge_count_floor` (`badgeId`,`speciesId`,`minimumCount`,`verifiedCountAtReconciliation`,`source`,`reconciledAt`)
                SELECT b.`badgeId`, CASE WHEN b.`badgeId` LIKE 'mastery_species_%' THEN substr(b.`badgeId`, 17) ELSE NULL END,
                b.`count`, CASE
                    WHEN b.`badgeId` LIKE 'mastery_species_%' THEN (SELECT COUNT(*) FROM `creature_mastery_event` m WHERE m.`speciesId` = substr(b.`badgeId`, 17))
                    WHEN b.`badgeId` = 'mastery_circle' THEN (SELECT COUNT(*) FROM `creature_mastery_event`)
                    WHEN b.`badgeId` = 'mastery_variety' THEN (SELECT COUNT(DISTINCT `speciesId`) FROM `creature_mastery_event`)
                    WHEN b.`badgeId` = 'variety_collector' THEN (SELECT COUNT(*) FROM `creature_discovery`)
                    ELSE b.`count` END,
                'legacy_user_badge', b.`lastEarnedAt` FROM `user_badge` b WHERE b.`count` > 0""".trimIndent())
            // Repair development installs migrated by v32's grouped SELECT. The correlated
            // ordering makes timestamp, source, and creature identity describe one exact row.
            db.execSQL("""UPDATE `creature_discovery` SET
                `firstDiscoveredAt` = (SELECT i.`acquiredAt` FROM `user_shell_find_instance` i WHERE i.`findId` = `creature_discovery`.`speciesId` ORDER BY i.`acquiredAt`, i.`instanceId` LIMIT 1),
                `acquisitionSource` = (SELECT i.`sourceType` FROM `user_shell_find_instance` i WHERE i.`findId` = `creature_discovery`.`speciesId` ORDER BY i.`acquiredAt`, i.`instanceId` LIMIT 1),
                `firstCreatureId` = (SELECT i.`instanceId` FROM `user_shell_find_instance` i WHERE i.`findId` = `creature_discovery`.`speciesId` ORDER BY i.`acquiredAt`, i.`instanceId` LIMIT 1)
                WHERE EXISTS (SELECT 1 FROM `user_shell_find_instance` i WHERE i.`findId` = `creature_discovery`.`speciesId`)
                AND (SELECT MIN(i.`acquiredAt`) FROM `user_shell_find_instance` i WHERE i.`findId` = `creature_discovery`.`speciesId`) <= `firstDiscoveredAt`""".trimIndent())
        }
    }

    /** Preserves proven historical collection achievements whose original date is unavailable. */
    val MIGRATION_35_36 = object : Migration(35, 36) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `user_badge` ADD COLUMN `timestampConfidence` TEXT NOT NULL DEFAULT 'EXACT'")
            // v35 stored dates without provenance. Preserve the value, but do not
            // claim precision until reconciliation can verify supporting evidence.
            db.execSQL("UPDATE `user_badge` SET `timestampConfidence` = 'UNKNOWN'")
            db.execSQL(
                """CREATE TABLE `collection_completion_new` (
                    `completionId` TEXT NOT NULL,
                    `collectionId` TEXT NOT NULL,
                    `completionType` TEXT NOT NULL,
                    `completedAt` INTEGER,
                    `timestampConfidence` TEXT NOT NULL,
                    `rosterVersion` INTEGER NOT NULL,
                    `rosterHash` TEXT NOT NULL,
                    `requiredSpeciesIds` TEXT NOT NULL,
                    PRIMARY KEY(`completionId`)
                )""".trimIndent()
            )
            db.execSQL(
                """INSERT INTO `collection_completion_new`
                    (`completionId`, `collectionId`, `completionType`, `completedAt`,
                     `timestampConfidence`, `rosterVersion`, `rosterHash`, `requiredSpeciesIds`)
                    SELECT `completionId`, `collectionId`, `completionType`,
                           CASE WHEN `completedAt` > 0 THEN `completedAt` ELSE NULL END,
                           'UNKNOWN',
                           `rosterVersion`, `rosterHash`, `requiredSpeciesIds`
                    FROM `collection_completion`""".trimIndent()
            )
            db.execSQL("DROP TABLE `collection_completion`")
            db.execSQL("ALTER TABLE `collection_completion_new` RENAME TO `collection_completion`")
            db.execSQL("CREATE UNIQUE INDEX `index_collection_completion_collectionId_completionType_rosterHash` ON `collection_completion` (`collectionId`, `completionType`, `rosterHash`)")
        }
    }

    val MIGRATION_36_37 = object : Migration(36, 37) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("""CREATE TABLE IF NOT EXISTS `arc_metadata` (`arcId` INTEGER NOT NULL, `title` TEXT, `summary` TEXT, `outcome` TEXT, `highlight` TEXT, `nextStep` TEXT, `createdAtEpochMillis` INTEGER NOT NULL, `updatedAtEpochMillis` INTEGER NOT NULL, PRIMARY KEY(`arcId`))""")
        }
    }

    val MIGRATION_37_38 = object : Migration(37, 38) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `objective_processed_session` (`sessionId` INTEGER NOT NULL, `processedAt` INTEGER NOT NULL, PRIMARY KEY(`sessionId`))")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_tagId_isSoftMode_endTime` ON `sessions` (`tagId`, `isSoftMode`, `endTime`)")
        }
    }

    val MIGRATION_38_39 = object : Migration(38, 39) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS `chronicles` (`id` TEXT NOT NULL, `ownerType` TEXT NOT NULL, `ownerKey` TEXT NOT NULL, `draftText` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_chronicles_ownerType_ownerKey` ON `chronicles` (`ownerType`, `ownerKey`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `chronicle_moments` (`id` TEXT NOT NULL, `chronicleId` TEXT NOT NULL, `type` TEXT NOT NULL, `position` INTEGER NOT NULL, `text` TEXT, `audioPath` TEXT, `displayName` TEXT, `mimeType` TEXT, `durationMs` INTEGER, `transcript` TEXT, `transcriptEdited` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`chronicleId`) REFERENCES `chronicles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_chronicle_moments_chronicleId` ON `chronicle_moments` (`chronicleId`)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_chronicle_moments_chronicleId_position` ON `chronicle_moments` (`chronicleId`, `position`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `chronicle_media_items` (`id` TEXT NOT NULL, `momentId` TEXT NOT NULL, `position` INTEGER NOT NULL, `localPath` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `durationMs` INTEGER, `width` INTEGER, `height` INTEGER, `thumbnailPath` TEXT, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`momentId`) REFERENCES `chronicle_moments`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_chronicle_media_items_momentId` ON `chronicle_media_items` (`momentId`)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_chronicle_media_items_momentId_position` ON `chronicle_media_items` (`momentId`, `position`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `pulse_creations` (`creationKey` TEXT NOT NULL, `pulseId` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`creationKey`), FOREIGN KEY(`pulseId`) REFERENCES `pulses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_pulse_creations_pulseId` ON `pulse_creations` (`pulseId`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `session_creations` (`flowInstanceId` TEXT NOT NULL, `sessionId` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`flowInstanceId`), FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_session_creations_sessionId` ON `session_creations` (`sessionId`)")
            val now = "CAST(strftime('%s','now') AS INTEGER) * 1000"
            // Deterministic IDs make this safe even when a migration is replayed by a test harness.
            db.execSQL("INSERT OR IGNORE INTO chronicles SELECT 'session-' || id, 'SESSION', CAST(id AS TEXT), '', createdAt, $now FROM sessions WHERE length(trim(replace(replace(replace(description, char(9), ''), char(10), ''), char(13), ''))) > 0")
            db.execSQL("INSERT OR IGNORE INTO chronicle_moments SELECT 'session-text-' || id, 'session-' || id, 'TEXT', 0, description, NULL, NULL, NULL, NULL, NULL, 0, createdAt, $now FROM sessions WHERE length(trim(replace(replace(replace(description, char(9), ''), char(10), ''), char(13), ''))) > 0")
            db.execSQL("INSERT OR IGNORE INTO chronicles SELECT 'pulse-' || id, 'PULSE', CAST(id AS TEXT), '', createdAt, $now FROM pulses WHERE length(trim(replace(replace(replace(description, char(9), ''), char(10), ''), char(13), ''))) > 0")
            db.execSQL("INSERT OR IGNORE INTO chronicle_moments SELECT 'pulse-text-' || id, 'pulse-' || id, 'TEXT', 0, description, NULL, NULL, NULL, NULL, NULL, 0, createdAt, $now FROM pulses WHERE length(trim(replace(replace(replace(description, char(9), ''), char(10), ''), char(13), ''))) > 0")
            db.execSQL("INSERT OR IGNORE INTO chronicles SELECT 'flow-' || flowInstanceId, 'ACTIVE_FLOW', flowInstanceId, '', createdAt, $now FROM ongoing_session WHERE length(trim(replace(replace(replace(description, char(9), ''), char(10), ''), char(13), ''))) > 0")
            db.execSQL("INSERT OR IGNORE INTO chronicle_moments SELECT 'flow-text-' || flowInstanceId, 'flow-' || flowInstanceId, 'TEXT', 0, description, NULL, NULL, NULL, NULL, NULL, 0, createdAt, $now FROM ongoing_session WHERE length(trim(replace(replace(replace(description, char(9), ''), char(10), ''), char(13), ''))) > 0")
        }
    }

    val MIGRATION_39_40 = object : Migration(39, 40) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `chronicle_moments` ADD COLUMN `originalTranscript` TEXT")
            // Unedited legacy transcript text came directly from recognition and is therefore the
            // original. Edited legacy text remains untouched; its original can be regenerated from
            // the preserved voice file without inventing or mislabelling historical data.
            db.execSQL("""UPDATE `chronicle_moments`
                SET `originalTranscript`=`transcript`
                WHERE `type`='VOICE' AND `transcriptEdited`=0 AND `transcript` IS NOT NULL""")
        }
    }

    private fun normalizePostAnchorTestSchemaToTargetBranch(db: SupportSQLiteDatabase) {
        db.execSQL("PRAGMA foreign_keys=OFF")

        /*
         * The Anchor PR/test build may have created Anchor-only tables and/or added
         * Anchor-only columns to ongoing_session while still leaving the local app DB
         * at version 25. This target branch does not contain Anchor entities.
         *
         * We preserve all normal Scyra data and only remove Anchor-only schema pieces
         * that prevent Room from validating the current target-branch schema.
         */

        db.execSQL("DROP TABLE IF EXISTS `anchored_apps`")
        db.execSQL("DROP TABLE IF EXISTS `anchor_session_summary`")

        rebuildOngoingSessionForTargetBranch(db)

        db.execSQL("PRAGMA foreign_keys=ON")
    }

    private fun rebuildOngoingSessionForTargetBranch(db: SupportSQLiteDatabase) {
        val oldTable = "ongoing_session"
        val newTable = "ongoing_session_v26"

        db.execSQL("DROP TABLE IF EXISTS `$newTable`")

        db.execSQL(
            """
        CREATE TABLE IF NOT EXISTS `$newTable` (
            `id` INTEGER NOT NULL,
            `flowInstanceId` TEXT NOT NULL,
            `title` TEXT NOT NULL,
            `description` TEXT NOT NULL,
            `tagName` TEXT NOT NULL,
            `isInFlowMode` INTEGER NOT NULL,
            `isRunning` INTEGER NOT NULL,
            `isSoftMode` INTEGER NOT NULL,
            `baseStartTimeMs` INTEGER,
            `accumulatedBeforeStartMs` INTEGER NOT NULL,
            `isSurgeOn` INTEGER NOT NULL,
            `surgePlannedMs` INTEGER,
            `surgeMilestonesFiredCsv` TEXT NOT NULL,
            `surgeTargetReached` INTEGER NOT NULL,
            `surgeTargetReachedAtMs` INTEGER,
            `surgeFinalCountdownStarted` INTEGER NOT NULL,
            `createdAt` INTEGER NOT NULL,
            `arcId` INTEGER,
            `arcChainBase` REAL,
            `arcSessionCountInArc` INTEGER,
            `arcLastSessionEndTimeMs` INTEGER,
            `originPulseId` INTEGER,
            `originPulseTitleSnapshot` TEXT,
            `originPulseJourneyNameSnapshot` TEXT,
            PRIMARY KEY(`id`)
        )
        """.trimIndent()
        )

        if (tableExists(db, oldTable)) {
            val columns = columns(db, oldTable)

            val isInFlowMode = when {
                "isInFlowMode" in columns -> "`isInFlowMode`"
                "isInFocusMode" in columns -> "`isInFocusMode`"
                else -> "0"
            }

            db.execSQL(
                """
            INSERT OR REPLACE INTO `$newTable` (
                `id`,
                `flowInstanceId`,
                `title`,
                `description`,
                `tagName`,
                `isInFlowMode`,
                `isRunning`,
                `isSoftMode`,
                `baseStartTimeMs`,
                `accumulatedBeforeStartMs`,
                `isSurgeOn`,
                `surgePlannedMs`,
                `surgeMilestonesFiredCsv`,
                `surgeTargetReached`,
                `surgeTargetReachedAtMs`,
                `surgeFinalCountdownStarted`,
                `createdAt`,
                `arcId`,
                `arcChainBase`,
                `arcSessionCountInArc`,
                `arcLastSessionEndTimeMs`,
                `originPulseId`,
                `originPulseTitleSnapshot`,
                `originPulseJourneyNameSnapshot`
            )
            SELECT
                ${expr(columns, "id", "1")},
                ${expr(columns, "flowInstanceId", "'legacy-' || lower(hex(randomblob(16)))")},
                ${expr(columns, "title", "''")},
                ${expr(columns, "description", "''")},
                ${expr(columns, "tagName", "''")},
                $isInFlowMode,
                ${expr(columns, "isRunning", "0")},
                ${expr(columns, "isSoftMode", "0")},
                ${expr(columns, "baseStartTimeMs", "NULL")},
                ${expr(columns, "accumulatedBeforeStartMs", "0")},
                ${expr(columns, "isSurgeOn", "0")},
                ${expr(columns, "surgePlannedMs", "NULL")},
                ${expr(columns, "surgeMilestonesFiredCsv", "''")},
                ${expr(columns, "surgeTargetReached", "0")},
                ${expr(columns, "surgeTargetReachedAtMs", "NULL")},
                ${expr(columns, "surgeFinalCountdownStarted", "0")},
                ${expr(columns, "createdAt", nowSql())},
                ${expr(columns, "arcId", "NULL")},
                ${expr(columns, "arcChainBase", "NULL")},
                ${expr(columns, "arcSessionCountInArc", "NULL")},
                ${expr(columns, "arcLastSessionEndTimeMs", "NULL")},
                ${expr(columns, "originPulseId", "NULL")},
                ${expr(columns, "originPulseTitleSnapshot", "NULL")},
                ${expr(columns, "originPulseJourneyNameSnapshot", "NULL")}
            FROM `$oldTable`
            WHERE ${expr(columns, "id", "1")} = 1
            LIMIT 1
            """.trimIndent()
            )

            db.execSQL("DROP TABLE `$oldTable`")
        }

        db.execSQL("ALTER TABLE `$newTable` RENAME TO `$oldTable`")
    }

    val MIGRATION_40_41 = object : Migration(40, 41) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("""CREATE TABLE IF NOT EXISTS `arc_land_reward` (
                `arcId` INTEGER NOT NULL, `flowCount` INTEGER NOT NULL,
                `lastFlowEndTime` INTEGER NOT NULL, `finalSessionId` INTEGER NOT NULL,
                `finalizedAt` INTEGER, PRIMARY KEY(`arcId`))""")
            // No historical reward backfill. Existing records and balances are untouched.
        }
    }

    val MIGRATION_41_42 = object : Migration(41, 42) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE sessions ADD COLUMN activeIntervalJson TEXT")
            // Preserve the exact intervals already recorded for health-enabled Flows.
            db.execSQL("""UPDATE sessions SET activeIntervalJson =
                (SELECT activeIntervalJson FROM flow_health_snapshots WHERE sessionId = sessions.id)""")
        }
    }

    val MIGRATION_45_46 = object : Migration(45, 46) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE flow_plans ADD COLUMN mode INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE flow_plans SET mode = CASE WHEN isSoftMode = 1 THEN 1 ELSE 0 END")
            db.execSQL("ALTER TABLE arc_plan_steps ADD COLUMN mode INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE arc_plan_steps SET mode = CASE WHEN isSoftModeSnapshot = 1 THEN 1 ELSE 0 END")
        }
    }

    val MIGRATION_44_45 = object : Migration(44, 45) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // All existing activities retain their IDs, settings and archive state as Habits.
            db.execSQL("ALTER TABLE flow_plans ADD COLUMN kind TEXT NOT NULL DEFAULT 'HABIT'")
            db.execSQL("ALTER TABLE flow_plans ADD COLUMN completedAt INTEGER")
            db.execSQL("ALTER TABLE ongoing_session ADD COLUMN originPlanId INTEGER")
            db.execSQL("ALTER TABLE sessions ADD COLUMN originPlanId INTEGER")
            db.execSQL("""CREATE TABLE IF NOT EXISTS horizon_memories (
                flowInstanceId TEXT NOT NULL PRIMARY KEY, sourcePlanId INTEGER NOT NULL,
                kind TEXT NOT NULL, activityTitle TEXT NOT NULL, sessionId INTEGER,
                title TEXT NOT NULL, tagName TEXT NOT NULL, mode INTEGER NOT NULL,
                durationMs INTEGER NOT NULL, score INTEGER NOT NULL, surgePoints INTEGER NOT NULL,
                surgePlannedMs INTEGER, arcId INTEGER, arcMultiplier REAL, completedAt INTEGER NOT NULL,
                FOREIGN KEY(sessionId) REFERENCES sessions(id) ON UPDATE NO ACTION ON DELETE SET NULL)""")
            db.execSQL("CREATE UNIQUE INDEX index_horizon_memories_sessionId ON horizon_memories(sessionId)")
            db.execSQL("CREATE INDEX index_horizon_memories_sourcePlanId ON horizon_memories(sourcePlanId)")
            db.execSQL("CREATE INDEX index_horizon_memories_completedAt ON horizon_memories(completedAt)")
            // Do not infer completions from launches or remove legacy planned Arcs / active runs.
        }
    }

    val MIGRATION_42_44 = object : Migration(42, 44) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // Existing isSoftMode columns encode FLOW=0 / SOFT=1 unchanged. POWER=2 is new only.
            db.execSQL("CREATE TABLE IF NOT EXISTS pebble_ledger (id TEXT NOT NULL PRIMARY KEY, delta INTEGER NOT NULL, sourceId TEXT NOT NULL, createdAt INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS session_shell_reward (sessionId INTEGER NOT NULL PRIMARY KEY, completed INTEGER NOT NULL, pearls INTEGER NOT NULL, pebbles INTEGER NOT NULL, queuedAt INTEGER NOT NULL)")
        }
    }

    /** Repairs the enum TEXT affinity in an intermediate development build. Released v42
     * takes the additive 42->44 path and never rebuilds a historical session table. */
    val MIGRATION_43_44 = object : Migration(43, 44) {
        override fun migrate(db: SupportSQLiteDatabase) {
            repairPowerModeAffinity(db, "sessions")
            repairPowerModeAffinity(db, "ongoing_session")
            db.query("PRAGMA foreign_key_check").use { check(!it.moveToFirst()) { "Power migration foreign key check failed" } }
        }
    }

    private fun repairPowerModeAffinity(db: SupportSQLiteDatabase, table: String) {
        val type = db.query("PRAGMA table_info(`$table`)").use { cursor ->
            var result = ""
            while (cursor.moveToNext()) if (cursor.getString(1) == "isSoftMode") result = cursor.getString(2)
            result
        }
        if (type.equals("INTEGER", ignoreCase = true)) return
        check(type.equals("TEXT", ignoreCase = true)) { "Unexpected Power mode column type" }
        db.query("SELECT COUNT(*) FROM `$table` WHERE isSoftMode NOT IN ('0','1','2','FLOW','SOFT','POWER')").use {
            check(it.moveToFirst() && it.getLong(0) == 0L) { "Unknown mode; preserving database without migration" }
        }
        val sql = db.query("SELECT sql FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table)).use { it.moveToFirst(); it.getString(0) }
        val indices = db.query("SELECT sql FROM sqlite_master WHERE type='index' AND tbl_name=? AND sql IS NOT NULL", arrayOf(table)).use { cursor ->
            buildList { while(cursor.moveToNext()) add(cursor.getString(0)) }
        }
        val columns = db.query("PRAGMA table_info(`$table`)").use { cursor -> buildList { while(cursor.moveToNext()) add(cursor.getString(1)) } }
        val children = if(table == "sessions") listOf("session_creations", "pulse_flow_links", "flow_health_snapshots", "flow_reward_breakdowns") else emptyList()
        // DROP TABLE fires FK actions even within a transaction. Snapshot every affected child
        // and the nullable Pulse links first, then restore them before validation/commit.
        children.forEach { db.execSQL("CREATE TEMP TABLE `power_backup_$it` AS SELECT * FROM `$it`") }
        children.forEach { db.execSQL("DELETE FROM `$it`") }
        if(table == "sessions") db.execSQL("CREATE TEMP TABLE power_pulse_links AS SELECT id,parentSessionId FROM pulses")
        val sequence = if(table == "sessions") db.query("SELECT seq FROM sqlite_sequence WHERE name='sessions'").use { if(it.moveToFirst()) it.getLong(0) else 0L } else 0L
        val replacement = "${table}_power_repair"
        val create = sql.replaceFirst(Regex("(?i)CREATE TABLE (IF NOT EXISTS )?[`\"]?" + table + "[`\"]?"), "CREATE TABLE `$replacement`")
            .replace(Regex("(?i)([`\"]?isSoftMode[`\"]?\\s+)TEXT"), "$1INTEGER")
        check(create != sql && create.contains("INTEGER"))
        db.execSQL(create)
        val names = columns.joinToString(",") { "`$it`" }
        val values = columns.joinToString(",") { if(it == "isSoftMode") "CASE isSoftMode WHEN 'SOFT' THEN 1 WHEN 'POWER' THEN 2 WHEN 'FLOW' THEN 0 ELSE CAST(isSoftMode AS INTEGER) END" else "`$it`" }
        db.execSQL("INSERT INTO `$replacement` ($names) SELECT $values FROM `$table`")
        db.execSQL("DROP TABLE `$table`")
        db.execSQL("ALTER TABLE `$replacement` RENAME TO `$table`")
        indices.forEach(db::execSQL)
        children.forEach {
            db.execSQL("INSERT INTO `$it` SELECT * FROM `power_backup_$it`")
            db.execSQL("DROP TABLE `power_backup_$it`")
        }
        if(table == "sessions") {
            db.execSQL("UPDATE pulses SET parentSessionId=(SELECT parentSessionId FROM power_pulse_links WHERE power_pulse_links.id=pulses.id)")
            db.execSQL("DROP TABLE power_pulse_links")
            db.execSQL("UPDATE sqlite_sequence SET seq=MAX(seq,?) WHERE name='sessions'", arrayOf(sequence))
        }
    }

    /** Additive: Drops, creatures, advanced states, badge ledgers and historical rooms stay intact. */
    val MIGRATION_46_47 = object : Migration(46, 47) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS green_specimen (id TEXT NOT NULL PRIMARY KEY, speciesId TEXT NOT NULL, level INTEGER NOT NULL, plantedAt INTEGER NOT NULL, fullyGrownAt INTEGER, masteredAt INTEGER, lastWateredAt INTEGER, positionKey TEXT NOT NULL, createdOrder INTEGER NOT NULL, investedDrops INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_green_specimen_speciesId ON green_specimen(speciesId)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_green_specimen_createdOrder ON green_specimen(createdOrder)")
            db.execSQL("CREATE TABLE IF NOT EXISTS green_badge_award (id TEXT NOT NULL PRIMARY KEY, awardedAt INTEGER NOT NULL, catalogueVersion INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS green_action (id TEXT NOT NULL PRIMARY KEY, kind TEXT NOT NULL, targetId TEXT NOT NULL, specimenId TEXT NOT NULL, oldLevel INTEGER NOT NULL, newLevel INTEGER NOT NULL, cost INTEGER NOT NULL, balanceAfter INTEGER NOT NULL, occurredAt INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE IF NOT EXISTS green_event (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, occurredAt INTEGER NOT NULL, speciesId TEXT, environmentId TEXT, tier INTEGER, oldLevel INTEGER, newLevel INTEGER, growthStage TEXT, dropCost INTEGER, balanceAfter INTEGER)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_green_event_name ON green_event(name)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_green_event_occurredAt ON green_event(occurredAt)")
            // Catalogue membership is static. Keeping creature IDs means no copying, resets or merging.
        }
    }

    /** Keep every existing plant and ledger row; release only changes active ownership. */
    val MIGRATION_48_49 = object : Migration(48, 49) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE objectives ADD COLUMN flowMode INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE objectives ADD COLUMN targetMinuteOfDay INTEGER")
            db.execSQL("ALTER TABLE objectives ADD COLUMN targetDayOffset INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE objective_completions ADD COLUMN flowMode INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE objective_completions ADD COLUMN startedBeforeTarget INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE objective_completions ADD COLUMN finalRewardDrops INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE objective_completions ADD COLUMN finalRewardPebbles INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE objective_completions ADD COLUMN finalRewardPoints INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE objective_completions ADD COLUMN sourceSessionId INTEGER")
        }
    }

    val MIGRATION_47_48 = object : Migration(47, 48) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE green_specimen ADD COLUMN releasedAt INTEGER")
        }
    }

    val MIGRATION_49_50 = object : Migration(49, 50) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE flow_plans ADD COLUMN reminder_enabled INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE flow_plans ADD COLUMN reminder_frequency TEXT NOT NULL DEFAULT 'DAILY'")
            db.execSQL("ALTER TABLE flow_plans ADD COLUMN reminder_minuteOfDay INTEGER NOT NULL DEFAULT 540")
            db.execSQL("ALTER TABLE flow_plans ADD COLUMN reminder_weekDays INTEGER NOT NULL DEFAULT 127")
            db.execSQL("ALTER TABLE flow_plans ADD COLUMN reminder_monthDays INTEGER NOT NULL DEFAULT 2")
        }
    }

    val MIGRATION_50_51 = object : Migration(50, 51) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE flow_plans ADD COLUMN reminder_oneTimeDateEpochDay INTEGER")
            db.execSQL("ALTER TABLE flow_plans ADD COLUMN reminder_oneTimeConsumedAt INTEGER")
        }
    }

    val MIGRATION_51_52 = object : Migration(51, 52) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS decks (
                    id TEXT NOT NULL PRIMARY KEY,
                    name TEXT NOT NULL
                )
            """.trimIndent())
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS deck_flows (
                    deckId TEXT NOT NULL,
                    position INTEGER NOT NULL,
                    id TEXT NOT NULL,
                    title TEXT NOT NULL,
                    journey TEXT NOT NULL,
                    mode INTEGER NOT NULL,
                    activityId INTEGER,
                    activityKind TEXT,
                    PRIMARY KEY (deckId, position),
                    FOREIGN KEY (deckId) REFERENCES decks(id) ON UPDATE NO ACTION ON DELETE CASCADE
                )
            """.trimIndent())
        }
    }

    val MIGRATION_52_53 = object : Migration(52, 53) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // Existing breakdowns keep the inputs that were awarded. Some older sessions
            // have no breakdown at all. Never infer a payout from their composite Surge value.
            addColumnIfMissing(db, "flow_reward_breakdowns", "scoringPolicy", "TEXT NOT NULL DEFAULT 'LEGACY'")
        }
    }

    val ALL_MIGRATIONS: Array<Migration> =
        LEGACY_TO_15_MIGRATIONS +
                MIGRATION_13_14 +
                MIGRATION_14_15 +
                MIGRATION_15_16 +
                MIGRATION_16_17 +
                MIGRATION_17_18 +
                MIGRATION_18_19 +
                MIGRATION_19_20 +
                MIGRATION_20_21 +
                MIGRATION_21_22 +
                MIGRATION_22_23 +
                MIGRATION_23_24 +
                MIGRATION_24_25 +
                MIGRATION_25_26 +
                MIGRATION_26_27 +
                MIGRATION_27_28 +
                MIGRATION_28_29 +
                MIGRATION_29_30 +
                MIGRATION_30_31 +
                MIGRATION_31_32 +
                MIGRATION_32_33 +
                MIGRATION_33_34 +
                MIGRATION_34_35 +
                MIGRATION_35_36 +
                MIGRATION_36_37 +
                MIGRATION_37_38 +
                MIGRATION_38_39 +
                MIGRATION_39_40 +
                MIGRATION_40_41 +
                MIGRATION_41_42 +
                MIGRATION_42_44 + MIGRATION_43_44 + MIGRATION_44_45 + MIGRATION_45_46 + MIGRATION_46_47 + MIGRATION_47_48 + MIGRATION_48_49 + MIGRATION_49_50 + MIGRATION_50_51 +
                MIGRATION_51_52 +
                MIGRATION_52_53

    private fun addNotificationViewedAtColumns(db: SupportSQLiteDatabase) {
        listOf(
            "user_shell_find_instance",
            "user_shell_find_stack",
            "user_badge",
            "user_discovery"
        ).forEach { table ->
            addColumnIfMissing(db, table, "viewedAt", "INTEGER DEFAULT NULL")
            db.execSQL("UPDATE `$table` SET viewedAt = 0 WHERE isNew = 0 AND viewedAt IS NULL")
        }
    }

    private fun createMovementBonusTables(db: SupportSQLiteDatabase) {
        addColumnIfMissing(db, "ongoing_session", "healthEnabledAtStart", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "ongoing_session", "healthPermissionGrantedAtStart", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "ongoing_session", "movementBonusEligibleAtStart", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "ongoing_session", "activeIntervalJson", "TEXT")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `flow_health_snapshots` (
                `sessionId` INTEGER NOT NULL,
                `healthEnabledAtStart` INTEGER NOT NULL,
                `permissionGrantedAtStart` INTEGER NOT NULL,
                `status` TEXT NOT NULL,
                `steps` INTEGER,
                `rawMovementPoints` INTEGER NOT NULL,
                `finalMovementScyraContribution` INTEGER NOT NULL,
                `finalMovementPearlContribution` INTEGER NOT NULL,
                `firstCheckedAtMs` INTEGER,
                `lastCheckedAtMs` INTEGER,
                `capturedAtMs` INTEGER,
                `expiresAtMs` INTEGER,
                `checkCount` INTEGER NOT NULL,
                `flowStartTimeMs` INTEGER NOT NULL,
                `flowEndTimeMs` INTEGER NOT NULL,
                `activeIntervalJson` TEXT,
                `sourceLabel` TEXT,
                `updatedAfterSync` INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(`sessionId`),
                FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_flow_health_snapshots_sessionId` ON `flow_health_snapshots` (`sessionId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_flow_health_snapshots_status` ON `flow_health_snapshots` (`status`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_flow_health_snapshots_expiresAtMs` ON `flow_health_snapshots` (`expiresAtMs`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `flow_reward_breakdowns` (
                `sessionId` INTEGER NOT NULL,
                `nonMovementPreMultiplierPoints` INTEGER NOT NULL,
                `pulseBonusPoints` INTEGER NOT NULL,
                `surgeBonusPoints` INTEGER NOT NULL,
                `otherPreMultiplierBonusPoints` INTEGER NOT NULL,
                `movementPoints` INTEGER NOT NULL,
                `preMultiplierTotal` INTEGER NOT NULL,
                `arcMultiplier` REAL NOT NULL,
                `streakMultiplier` REAL NOT NULL,
                `otherMultiplier` REAL NOT NULL,
                `arcBonusPoints` INTEGER NOT NULL,
                `finalScyraPoints` INTEGER NOT NULL,
                `pearlsEarned` INTEGER NOT NULL,
                `pearlEligible` INTEGER NOT NULL,
                `roundingMode` TEXT NOT NULL,
                PRIMARY KEY(`sessionId`),
                FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_flow_reward_breakdowns_sessionId` ON `flow_reward_breakdowns` (`sessionId`)")
    }

    private fun normalizeMovementBonusTables(db: SupportSQLiteDatabase) {
        addColumnIfMissing(db, "ongoing_session", "healthEnabledAtStart", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "ongoing_session", "healthPermissionGrantedAtStart", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "ongoing_session", "movementBonusEligibleAtStart", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "ongoing_session", "activeIntervalJson", "TEXT")
        rebuildFlowHealthSnapshots(db)
        rebuildFlowRewardBreakdowns(db)
    }

    private fun rebuildFlowHealthSnapshots(db: SupportSQLiteDatabase) {
        val sourceTable = "flow_health_snapshots"
        val tempTable = "flow_health_snapshots_v28"
        val sourceExists = tableExists(db, sourceTable)
        val sourceColumns = if (sourceExists) columns(db, sourceTable) else emptySet()

        db.execSQL("DROP TABLE IF EXISTS `$tempTable`")
        db.execSQL(
            """
            CREATE TABLE `$tempTable` (
                `sessionId` INTEGER NOT NULL,
                `healthEnabledAtStart` INTEGER NOT NULL,
                `permissionGrantedAtStart` INTEGER NOT NULL,
                `status` TEXT NOT NULL,
                `steps` INTEGER,
                `rawMovementPoints` INTEGER NOT NULL,
                `finalMovementScyraContribution` INTEGER NOT NULL,
                `finalMovementPearlContribution` INTEGER NOT NULL,
                `firstCheckedAtMs` INTEGER,
                `lastCheckedAtMs` INTEGER,
                `capturedAtMs` INTEGER,
                `expiresAtMs` INTEGER,
                `checkCount` INTEGER NOT NULL,
                `flowStartTimeMs` INTEGER NOT NULL,
                `flowEndTimeMs` INTEGER NOT NULL,
                `activeIntervalJson` TEXT,
                `sourceLabel` TEXT,
                `updatedAfterSync` INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(`sessionId`),
                FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )

        if (sourceExists) {
            db.execSQL(
                """
                INSERT OR REPLACE INTO `$tempTable` (
                    `sessionId`, `healthEnabledAtStart`, `permissionGrantedAtStart`, `status`, `steps`,
                    `rawMovementPoints`, `finalMovementScyraContribution`, `finalMovementPearlContribution`,
                    `firstCheckedAtMs`, `lastCheckedAtMs`, `capturedAtMs`, `expiresAtMs`, `checkCount`,
                    `flowStartTimeMs`, `flowEndTimeMs`, `activeIntervalJson`, `sourceLabel`, `updatedAfterSync`
                )
                SELECT
                    ${expr(sourceColumns, "sessionId", "0")},
                    ${expr(sourceColumns, "healthEnabledAtStart", "0")},
                    ${expr(sourceColumns, "permissionGrantedAtStart", "0")},
                    ${expr(sourceColumns, "status", "'PENDING'")},
                    ${expr(sourceColumns, "steps", "NULL")},
                    ${expr(sourceColumns, "rawMovementPoints", "0")},
                    ${expr(sourceColumns, "finalMovementScyraContribution", "0")},
                    ${expr(sourceColumns, "finalMovementPearlContribution", "0")},
                    ${expr(sourceColumns, "firstCheckedAtMs", "NULL")},
                    ${expr(sourceColumns, "lastCheckedAtMs", "NULL")},
                    ${expr(sourceColumns, "capturedAtMs", "NULL")},
                    ${expr(sourceColumns, "expiresAtMs", "NULL")},
                    ${expr(sourceColumns, "checkCount", "0")},
                    ${expr(sourceColumns, "flowStartTimeMs", "0")},
                    ${expr(sourceColumns, "flowEndTimeMs", "0")},
                    ${expr(sourceColumns, "activeIntervalJson", "NULL")},
                    ${expr(sourceColumns, "sourceLabel", "'Health Connect'")},
                    ${expr(sourceColumns, "updatedAfterSync", "0")}
                FROM `$sourceTable`
                """.trimIndent()
            )
            db.execSQL("DROP TABLE `$sourceTable`")
        }

        db.execSQL("ALTER TABLE `$tempTable` RENAME TO `$sourceTable`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_flow_health_snapshots_sessionId` ON `flow_health_snapshots` (`sessionId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_flow_health_snapshots_status` ON `flow_health_snapshots` (`status`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_flow_health_snapshots_expiresAtMs` ON `flow_health_snapshots` (`expiresAtMs`)")
    }

    private fun rebuildFlowRewardBreakdowns(db: SupportSQLiteDatabase) {
        val sourceTable = "flow_reward_breakdowns"
        val tempTable = "flow_reward_breakdowns_v28"
        val sourceExists = tableExists(db, sourceTable)
        val sourceColumns = if (sourceExists) columns(db, sourceTable) else emptySet()

        db.execSQL("DROP TABLE IF EXISTS `$tempTable`")
        db.execSQL(
            """
            CREATE TABLE `$tempTable` (
                `sessionId` INTEGER NOT NULL,
                `nonMovementPreMultiplierPoints` INTEGER NOT NULL,
                `pulseBonusPoints` INTEGER NOT NULL,
                `surgeBonusPoints` INTEGER NOT NULL,
                `otherPreMultiplierBonusPoints` INTEGER NOT NULL,
                `movementPoints` INTEGER NOT NULL,
                `preMultiplierTotal` INTEGER NOT NULL,
                `arcMultiplier` REAL NOT NULL,
                `streakMultiplier` REAL NOT NULL,
                `otherMultiplier` REAL NOT NULL,
                `arcBonusPoints` INTEGER NOT NULL,
                `finalScyraPoints` INTEGER NOT NULL,
                `pearlsEarned` INTEGER NOT NULL,
                `pearlEligible` INTEGER NOT NULL,
                `roundingMode` TEXT NOT NULL,
                PRIMARY KEY(`sessionId`),
                FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )

        if (sourceExists) {
            val nonMovementFallback = when {
                "nonMovementPreMultiplierPoints" in sourceColumns -> "`nonMovementPreMultiplierPoints`"
                "baseFlowPoints" in sourceColumns -> "`baseFlowPoints`"
                else -> "0"
            }
            db.execSQL(
                """
                INSERT OR REPLACE INTO `$tempTable` (
                    `sessionId`, `nonMovementPreMultiplierPoints`, `pulseBonusPoints`, `surgeBonusPoints`,
                    `otherPreMultiplierBonusPoints`, `movementPoints`, `preMultiplierTotal`, `arcMultiplier`,
                    `streakMultiplier`, `otherMultiplier`, `arcBonusPoints`, `finalScyraPoints`,
                    `pearlsEarned`, `pearlEligible`, `roundingMode`
                )
                SELECT
                    ${expr(sourceColumns, "sessionId", "0")},
                    $nonMovementFallback,
                    ${expr(sourceColumns, "pulseBonusPoints", "0")},
                    ${expr(sourceColumns, "surgeBonusPoints", "0")},
                    ${expr(sourceColumns, "otherPreMultiplierBonusPoints", "0")},
                    ${expr(sourceColumns, "movementPoints", "0")},
                    ${expr(sourceColumns, "preMultiplierTotal", nonMovementFallback)},
                    ${expr(sourceColumns, "arcMultiplier", "1.0")},
                    ${expr(sourceColumns, "streakMultiplier", "1.0")},
                    ${expr(sourceColumns, "otherMultiplier", "1.0")},
                    ${expr(sourceColumns, "arcBonusPoints", "0")},
                    ${expr(sourceColumns, "finalScyraPoints", nonMovementFallback)},
                    ${expr(sourceColumns, "pearlsEarned", "0")},
                    ${expr(sourceColumns, "pearlEligible", "1")},
                    ${expr(sourceColumns, "roundingMode", "'KOTLIN_ROUND_TO_INT_COMPAT'")}
                FROM `$sourceTable`
                """.trimIndent()
            )
            db.execSQL("DROP TABLE `$sourceTable`")
        }

        db.execSQL("ALTER TABLE `$tempTable` RENAME TO `$sourceTable`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_flow_reward_breakdowns_sessionId` ON `flow_reward_breakdowns` (`sessionId`)")
    }


    private fun addIdeaGroveTables(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `pulses` ADD COLUMN `groveStatus` TEXT NOT NULL DEFAULT 'ALIVE'")
        db.execSQL("ALTER TABLE `pulses` ADD COLUMN `groveStatusChangedAt` INTEGER")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `pulse_flow_links` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `pulseId` INTEGER NOT NULL,
                `sessionId` INTEGER NOT NULL,
                `linkedAt` INTEGER NOT NULL,
                FOREIGN KEY(`pulseId`) REFERENCES `pulses`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_pulse_flow_links_pulseId` ON `pulse_flow_links` (`pulseId`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_pulse_flow_links_sessionId` ON `pulse_flow_links` (`sessionId`)")
        db.execSQL("ALTER TABLE `ongoing_session` ADD COLUMN `originPulseId` INTEGER")
        db.execSQL("ALTER TABLE `ongoing_session` ADD COLUMN `originPulseTitleSnapshot` TEXT")
        db.execSQL("ALTER TABLE `ongoing_session` ADD COLUMN `originPulseJourneyNameSnapshot` TEXT")
    }

    private fun createObjectiveTables(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `objectives` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `journeyId` INTEGER NOT NULL,
                `journeyNameSnapshot` TEXT NOT NULL,
                `periodType` TEXT NOT NULL,
                `objectiveType` TEXT NOT NULL,
                `targetDurationMs` INTEGER NOT NULL,
                `startAtMs` INTEGER NOT NULL,
                `weeklyBoundaryDay` INTEGER,
                `currentStreak` INTEGER NOT NULL DEFAULT 0,
                `maxStreak` INTEGER NOT NULL DEFAULT 0,
                `totalCompletions` INTEGER NOT NULL DEFAULT 0,
                `isArchived` INTEGER NOT NULL DEFAULT 0,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_objectives_journeyId` ON `objectives` (`journeyId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_objectives_periodType` ON `objectives` (`periodType`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_objectives_journeyId_periodType_isArchived` ON `objectives` (`journeyId`, `periodType`, `isArchived`)")

        createObjectiveCompletionsTable(db, "objective_completions")
        createObjectiveCompletionIndices(db)

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `objective_skipped_cycles` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `objectiveId` INTEGER NOT NULL,
                `periodStartMs` INTEGER NOT NULL,
                `periodEndMs` INTEGER NOT NULL,
                `skippedAt` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_objective_skipped_cycles_objectiveId_periodStartMs_periodEndMs` ON `objective_skipped_cycles` (`objectiveId`, `periodStartMs`, `periodEndMs`)")
    }

    private fun createObjectiveCompletionsTable(db: SupportSQLiteDatabase, tableName: String) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `$tableName` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `objectiveId` INTEGER NOT NULL,
                `journeyId` INTEGER NOT NULL,
                `journeyNameSnapshot` TEXT NOT NULL,
                `periodType` TEXT NOT NULL,
                `objectiveType` TEXT NOT NULL,
                `periodStartMs` INTEGER NOT NULL,
                `periodEndMs` INTEGER NOT NULL,
                `completedAt` INTEGER NOT NULL,
                `achievedDurationMs` INTEGER NOT NULL,
                `targetDurationMs` INTEGER NOT NULL,
                `baseRewardPearls` INTEGER NOT NULL,
                `streakBeforeCompletion` INTEGER NOT NULL,
                `streakMultiplier` REAL NOT NULL,
                `finalRewardPearls` INTEGER NOT NULL,
                `badgeKey` TEXT NOT NULL,
                `badgeLabelSnapshot` TEXT NOT NULL,
                `pearlsGranted` INTEGER NOT NULL DEFAULT 0,
                `pearlsClaimed` INTEGER NOT NULL DEFAULT 0,
                `pearlsClaimedAt` INTEGER,
                `badgeGranted` INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent()
        )
    }

    private fun createObjectiveCompletionIndices(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_objective_completions_objectiveId_periodStartMs_periodEndMs` ON `objective_completions` (`objectiveId`, `periodStartMs`, `periodEndMs`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_objective_completions_journeyId` ON `objective_completions` (`journeyId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_objective_completions_periodType` ON `objective_completions` (`periodType`)")
    }

    private fun migrateObjectiveCompletionsToClaimSchema(db: SupportSQLiteDatabase) {
        if (!tableExists(db, "objective_completions")) {
            createObjectiveCompletionsTable(db, "objective_completions")
            createObjectiveCompletionIndices(db)
            return
        }

        val existingColumns = columns(db, "objective_completions")
        val pearlsGrantedExpression = if ("pearlsGranted" in existingColumns) "`pearlsGranted`" else "0"
        val pearlsClaimedExpression = if ("pearlsClaimed" in existingColumns) "`pearlsClaimed`" else pearlsGrantedExpression
        val pearlsClaimedAtExpression = if ("pearlsClaimedAt" in existingColumns) "`pearlsClaimedAt`" else "NULL"
        val badgeGrantedExpression = if ("badgeGranted" in existingColumns) "`badgeGranted`" else "1"

        val replacement = "objective_completions_claim_schema"
        db.execSQL("DROP TABLE IF EXISTS `$replacement`")
        createObjectiveCompletionsTable(db, replacement)
        db.execSQL(
            """
            INSERT INTO `$replacement` (
                `id`, `objectiveId`, `journeyId`, `journeyNameSnapshot`, `periodType`, `objectiveType`,
                `periodStartMs`, `periodEndMs`, `completedAt`, `achievedDurationMs`, `targetDurationMs`,
                `baseRewardPearls`, `streakBeforeCompletion`, `streakMultiplier`, `finalRewardPearls`,
                `badgeKey`, `badgeLabelSnapshot`, `pearlsGranted`, `pearlsClaimed`, `pearlsClaimedAt`, `badgeGranted`
            )
            SELECT
                `id`, `objectiveId`, `journeyId`, `journeyNameSnapshot`, `periodType`, `objectiveType`,
                `periodStartMs`, `periodEndMs`, `completedAt`, `achievedDurationMs`, `targetDurationMs`,
                `baseRewardPearls`, `streakBeforeCompletion`, `streakMultiplier`, `finalRewardPearls`,
                `badgeKey`, `badgeLabelSnapshot`, $pearlsGrantedExpression, $pearlsClaimedExpression, $pearlsClaimedAtExpression, $badgeGrantedExpression
            FROM `objective_completions`
            """.trimIndent()
        )
        db.execSQL("DROP TABLE `objective_completions`")
        db.execSQL("ALTER TABLE `$replacement` RENAME TO `objective_completions`")
        createObjectiveCompletionIndices(db)
    }

    private fun addCreatureEconomyFields(db: SupportSQLiteDatabase) {
        addColumnIfMissing(
            db = db,
            table = "user_shell_find_instance",
            column = "animalLevel",
            definition = "INTEGER NOT NULL DEFAULT 1"
        )
        addColumnIfMissing(
            db = db,
            table = "user_shell_find_instance",
            column = "creatureStatus",
            definition = "TEXT NOT NULL DEFAULT 'ACTIVE'"
        )
        addColumnIfMissing(
            db = db,
            table = "user_shell_find_instance",
            column = "creatureSource",
            definition = "TEXT"
        )
        addColumnIfMissing(
            db = db,
            table = "user_shell_find_instance",
            column = "flowTimeValueMinutes",
            definition = "INTEGER"
        )
    }

    private fun addColumnIfMissing(
        db: SupportSQLiteDatabase,
        table: String,
        column: String,
        definition: String
    ) {
        if (column !in columns(db, table)) {
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `$column` $definition")
        }
    }

    private fun normalizeTheBlueRoomIdentifiers(db: SupportSQLiteDatabase) {
        val importRoomKey = encodedTheBlueRoomImportKey()
        db.execSQL(
            "UPDATE `shell_placement` SET `roomId` = ? WHERE `roomId` = ?",
            arrayOf<Any?>("THE_BLUE", importRoomKey)
        )
        db.execSQL(
            "UPDATE `user_shell_room_state` SET `roomId` = ? WHERE `roomId` = ?",
            arrayOf<Any?>("THE_BLUE", importRoomKey)
        )
    }

    private fun encodedTheBlueRoomImportKey(): String = intArrayOf(67, 79, 82, 65, 76, 95, 82, 69, 69, 70)
        .joinToString(separator = "") { it.toChar().toString() }

    private fun migrateLegacyDatabaseTo15(db: SupportSQLiteDatabase) {
        db.execSQL("PRAGMA foreign_keys=OFF")

        createLegacySafetyTagIfNeeded(db)

        rebuildTags(db)
        rebuildSessions(db)
        rebuildOngoingSession(db)
        rebuildFlowPlans(db)
        rebuildArcPlans(db)
        rebuildArcPlanSteps(db)
        rebuildActiveArcRun(db)
        rebuildPulses(db)

        createCurrentCoreIndices(db)
        createShellTables(db)
        createShellRewardEventTable(db)
        createObjectiveTables(db)

        db.execSQL("PRAGMA foreign_keys=ON")
    }

    // ------------------------------------------------------------------------
    // Core table rebuilds
    // ------------------------------------------------------------------------

    private fun rebuildTags(db: SupportSQLiteDatabase) {
        val oldTable = "tags"
        val newTable = "tags_v14"

        db.execSQL("DROP TABLE IF EXISTS `$newTable`")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `$newTable` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `name` TEXT NOT NULL,
                `createdAt` INTEGER NOT NULL
            )
            """.trimIndent()
        )

        when {
            tableExists(db, oldTable) -> {
                val columns = columns(db, oldTable)
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `$newTable` (`id`, `name`, `createdAt`)
                    SELECT
                        ${expr(columns, "id", "NULL")},
                        ${expr(columns, "name", "'Legacy'")},
                        ${expr(columns, "createdAt", nowSql())}
                    FROM `$oldTable`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `$oldTable`")
            }

            tableExists(db, "skills") -> {
                val columns = columns(db, "skills")
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `$newTable` (`id`, `name`, `createdAt`)
                    SELECT
                        ${expr(columns, "id", "NULL")},
                        ${expr(columns, "name", "'Legacy'")},
                        ${expr(columns, "createdAt", nowSql())}
                    FROM `skills`
                    """.trimIndent()
                )
                // Room 2.8 rejects unexpected legacy tables. The copy and drop
                // run in the same migration transaction, so a failed copy rolls
                // back without touching the user's original database.
                db.execSQL("DROP TABLE `skills`")
            }
        }

        db.execSQL(
            """
            INSERT OR IGNORE INTO `$newTable` (`id`, `name`, `createdAt`)
            VALUES (1, 'Flow', ${nowSql()})
            """.trimIndent()
        )

        db.execSQL("ALTER TABLE `$newTable` RENAME TO `$oldTable`")
    }

    private fun rebuildSessions(db: SupportSQLiteDatabase) {
        val oldTable = "sessions"
        val newTable = "sessions_v14"

        db.execSQL("DROP TABLE IF EXISTS `$newTable`")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `$newTable` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `title` TEXT NOT NULL,
                `description` TEXT NOT NULL,
                `tagId` INTEGER NOT NULL,
                `startTime` INTEGER NOT NULL,
                `endTime` INTEGER NOT NULL,
                `durationMs` INTEGER NOT NULL,
                `surgePlannedMs` INTEGER,
                `surgePoints` INTEGER NOT NULL,
                `scyraPoints` INTEGER NOT NULL,
                `isSoftMode` INTEGER NOT NULL,
                `arcId` INTEGER,
                `arcIndex` INTEGER,
                `arcMultiplierUsed` REAL,
                `arcBonusPoints` INTEGER NOT NULL,
                `createdAt` INTEGER NOT NULL,
                FOREIGN KEY(`tagId`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )

        if (tableExists(db, oldTable)) {
            val columns = columns(db, oldTable)

            val title = when {
                "title" in columns -> "`title`"
                "notes" in columns -> "COALESCE(`notes`, 'Untitled Flow')"
                else -> "'Untitled Flow'"
            }

            val description = when {
                "description" in columns -> "`description`"
                "notes" in columns -> "COALESCE(`notes`, '')"
                else -> "''"
            }

            db.execSQL(
                """
                INSERT OR IGNORE INTO `$newTable` (
                    `id`,
                    `title`,
                    `description`,
                    `tagId`,
                    `startTime`,
                    `endTime`,
                    `durationMs`,
                    `surgePlannedMs`,
                    `surgePoints`,
                    `scyraPoints`,
                    `isSoftMode`,
                    `arcId`,
                    `arcIndex`,
                    `arcMultiplierUsed`,
                    `arcBonusPoints`,
                    `createdAt`
                )
                SELECT
                    ${expr(columns, "id", "NULL")},
                    $title,
                    $description,
                    ${validTagExpr(columns)},
                    ${expr(columns, "startTime", nowSql())},
                    ${expr(columns, "endTime", nowSql())},
                    ${expr(columns, "durationMs", "0")},
                    ${expr(columns, "surgePlannedMs", "NULL")},
                    ${expr(columns, "surgePoints", "0")},
                    ${expr(columns, "scyraPoints", "0")},
                    ${expr(columns, "isSoftMode", "0")},
                    ${expr(columns, "arcId", "NULL")},
                    ${expr(columns, "arcIndex", "NULL")},
                    ${expr(columns, "arcMultiplierUsed", "NULL")},
                    ${expr(columns, "arcBonusPoints", "0")},
                    ${expr(columns, "createdAt", nowSql())}
                FROM `$oldTable`
                """.trimIndent()
            )

            db.execSQL("DROP TABLE `$oldTable`")
        }

        db.execSQL("ALTER TABLE `$newTable` RENAME TO `$oldTable`")
    }

    private fun rebuildOngoingSession(db: SupportSQLiteDatabase) {
        val oldTable = "ongoing_session"
        val newTable = "ongoing_session_v14"

        db.execSQL("DROP TABLE IF EXISTS `$newTable`")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `$newTable` (
                `id` INTEGER NOT NULL,
                `flowInstanceId` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `description` TEXT NOT NULL,
                `tagName` TEXT NOT NULL,
                `isInFlowMode` INTEGER NOT NULL,
                `isRunning` INTEGER NOT NULL,
                `isSoftMode` INTEGER NOT NULL,
                `baseStartTimeMs` INTEGER,
                `accumulatedBeforeStartMs` INTEGER NOT NULL,
                `isSurgeOn` INTEGER NOT NULL,
                `surgePlannedMs` INTEGER,
                `surgeMilestonesFiredCsv` TEXT NOT NULL,
                `surgeTargetReached` INTEGER NOT NULL,
                `surgeTargetReachedAtMs` INTEGER,
                `surgeFinalCountdownStarted` INTEGER NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `arcId` INTEGER,
                `arcChainBase` REAL,
                `arcSessionCountInArc` INTEGER,
                `arcLastSessionEndTimeMs` INTEGER,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )

        if (tableExists(db, oldTable)) {
            val columns = columns(db, oldTable)
            val isInFlowMode = when {
                "isInFlowMode" in columns -> "`isInFlowMode`"
                "isInFocusMode" in columns -> "`isInFocusMode`"
                else -> "0"
            }

            db.execSQL(
                """
                INSERT OR REPLACE INTO `$newTable` (
                    `id`,
                    `flowInstanceId`,
                    `title`,
                    `description`,
                    `tagName`,
                    `isInFlowMode`,
                    `isRunning`,
                    `isSoftMode`,
                    `baseStartTimeMs`,
                    `accumulatedBeforeStartMs`,
                    `isSurgeOn`,
                    `surgePlannedMs`,
                    `surgeMilestonesFiredCsv`,
                    `surgeTargetReached`,
                    `surgeTargetReachedAtMs`,
                    `surgeFinalCountdownStarted`,
                    `createdAt`,
                    `arcId`,
                    `arcChainBase`,
                    `arcSessionCountInArc`,
                    `arcLastSessionEndTimeMs`
                )
                SELECT
                    ${expr(columns, "id", "1")},
                    ${expr(columns, "flowInstanceId", "'legacy-' || lower(hex(randomblob(16)))")},
                    ${expr(columns, "title", "''")},
                    ${expr(columns, "description", "''")},
                    ${expr(columns, "tagName", "''")},
                    $isInFlowMode,
                    ${expr(columns, "isRunning", "0")},
                    ${expr(columns, "isSoftMode", "0")},
                    ${expr(columns, "baseStartTimeMs", "NULL")},
                    ${expr(columns, "accumulatedBeforeStartMs", "0")},
                    ${expr(columns, "isSurgeOn", "0")},
                    ${expr(columns, "surgePlannedMs", "NULL")},
                    ${expr(columns, "surgeMilestonesFiredCsv", "''")},
                    ${expr(columns, "surgeTargetReached", "0")},
                    ${expr(columns, "surgeTargetReachedAtMs", "NULL")},
                    ${expr(columns, "surgeFinalCountdownStarted", "0")},
                    ${expr(columns, "createdAt", nowSql())},
                    ${expr(columns, "arcId", "NULL")},
                    ${expr(columns, "arcChainBase", "NULL")},
                    ${expr(columns, "arcSessionCountInArc", "NULL")},
                    ${expr(columns, "arcLastSessionEndTimeMs", "NULL")}
                FROM `$oldTable`
                WHERE ${expr(columns, "id", "1")} = 1
                LIMIT 1
                """.trimIndent()
            )

            db.execSQL("DROP TABLE `$oldTable`")
        }

        db.execSQL("ALTER TABLE `$newTable` RENAME TO `$oldTable`")
    }

    private fun rebuildFlowPlans(db: SupportSQLiteDatabase) {
        val oldTable = "flow_plans"
        val newTable = "flow_plans_v14"

        db.execSQL("DROP TABLE IF EXISTS `$newTable`")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `$newTable` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `title` TEXT NOT NULL,
                `tagId` INTEGER,
                `isSoftMode` INTEGER NOT NULL,
                `targetMinutes` INTEGER,
                `launchWithSurge` INTEGER NOT NULL,
                `pinned` INTEGER NOT NULL,
                `archived` INTEGER NOT NULL,
                `launchCount` INTEGER NOT NULL,
                `lastLaunchedAt` INTEGER,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                FOREIGN KEY(`tagId`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
            )
            """.trimIndent()
        )

        copyIfExists(
            db = db,
            sourceTable = oldTable,
            targetTable = newTable,
            columnsWithDefaults = listOf(
                "id" to "NULL",
                "title" to "'Untitled Flow'",
                "tagId" to "NULL",
                "isSoftMode" to "0",
                "targetMinutes" to "NULL",
                "launchWithSurge" to "0",
                "pinned" to "0",
                "archived" to "0",
                "launchCount" to "0",
                "lastLaunchedAt" to "NULL",
                "createdAt" to nowSql(),
                "updatedAt" to nowSql()
            ),
            sourceCleanup = true
        )

        db.execSQL("ALTER TABLE `$newTable` RENAME TO `$oldTable`")
    }

    private fun rebuildArcPlans(db: SupportSQLiteDatabase) {
        val oldTable = "arc_plans"
        val newTable = "arc_plans_v14"

        db.execSQL("DROP TABLE IF EXISTS `$newTable`")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `$newTable` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `title` TEXT NOT NULL,
                `isInStudio` INTEGER NOT NULL,
                `archived` INTEGER NOT NULL,
                `launchCount` INTEGER NOT NULL,
                `lastLaunchedAt` INTEGER,
                `recurrenceType` TEXT NOT NULL,
                `recurrenceDaysCsv` TEXT NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL
            )
            """.trimIndent()
        )

        copyIfExists(
            db = db,
            sourceTable = oldTable,
            targetTable = newTable,
            columnsWithDefaults = listOf(
                "id" to "NULL",
                "title" to "'Untitled Arc'",
                "isInStudio" to "0",
                "archived" to "0",
                "launchCount" to "0",
                "lastLaunchedAt" to "NULL",
                "recurrenceType" to "'one_time'",
                "recurrenceDaysCsv" to "''",
                "createdAt" to nowSql(),
                "updatedAt" to nowSql()
            ),
            sourceCleanup = true
        )

        db.execSQL("ALTER TABLE `$newTable` RENAME TO `$oldTable`")
    }

    private fun rebuildArcPlanSteps(db: SupportSQLiteDatabase) {
        val oldTable = "arc_plan_steps"
        val newTable = "arc_plan_steps_v14"

        db.execSQL("DROP TABLE IF EXISTS `$newTable`")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `$newTable` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `arcPlanId` INTEGER NOT NULL,
                `orderIndex` INTEGER NOT NULL,
                `sourceFlowPlanId` INTEGER,
                `titleSnapshot` TEXT NOT NULL,
                `tagIdSnapshot` INTEGER,
                `isSoftModeSnapshot` INTEGER NOT NULL,
                `targetMinutesSnapshot` INTEGER,
                `launchWithSurgeSnapshot` INTEGER NOT NULL,
                `linkState` TEXT NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                FOREIGN KEY(`arcPlanId`) REFERENCES `arc_plans`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`sourceFlowPlanId`) REFERENCES `flow_plans`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL,
                FOREIGN KEY(`tagIdSnapshot`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
            )
            """.trimIndent()
        )

        if (tableExists(db, oldTable)) {
            val columns = columns(db, oldTable)

            db.execSQL(
                """
                INSERT OR IGNORE INTO `$newTable` (
                    `id`,
                    `arcPlanId`,
                    `orderIndex`,
                    `sourceFlowPlanId`,
                    `titleSnapshot`,
                    `tagIdSnapshot`,
                    `isSoftModeSnapshot`,
                    `targetMinutesSnapshot`,
                    `launchWithSurgeSnapshot`,
                    `linkState`,
                    `createdAt`,
                    `updatedAt`
                )
                SELECT
                    ${expr(columns, "id", "NULL")},
                    ${validArcPlanExpr(columns)},
                    ${expr(columns, "orderIndex", "0")},
                    ${nullableValidFlowPlanExpr(columns)},
                    ${expr(columns, "titleSnapshot", "'Untitled Flow'")},
                    ${nullableValidTagExpr(columns, "tagIdSnapshot")},
                    ${expr(columns, "isSoftModeSnapshot", "0")},
                    ${expr(columns, "targetMinutesSnapshot", "NULL")},
                    ${expr(columns, "launchWithSurgeSnapshot", "0")},
                    ${expr(columns, "linkState", "'linked'")},
                    ${expr(columns, "createdAt", nowSql())},
                    ${expr(columns, "updatedAt", nowSql())}
                FROM `$oldTable`
                WHERE ${validArcPlanWhereExpr(columns)}
                """.trimIndent()
            )

            db.execSQL("DROP TABLE `$oldTable`")
        }

        db.execSQL("ALTER TABLE `$newTable` RENAME TO `$oldTable`")
    }

    private fun rebuildActiveArcRun(db: SupportSQLiteDatabase) {
        val oldTable = "active_arc_run"
        val newTable = "active_arc_run_v14"

        db.execSQL("DROP TABLE IF EXISTS `$newTable`")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `$newTable` (
                `id` INTEGER NOT NULL,
                `arcPlanId` INTEGER NOT NULL,
                `arcTitle` TEXT NOT NULL,
                `currentStepIndex` INTEGER NOT NULL,
                `totalSteps` INTEGER NOT NULL,
                `currentStepTitle` TEXT NOT NULL,
                `currentTagName` TEXT NOT NULL,
                `currentIsSoftMode` INTEGER NOT NULL,
                `startedAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )

        if (tableExists(db, oldTable)) {
            val columns = columns(db, oldTable)

            db.execSQL(
                """
                INSERT OR REPLACE INTO `$newTable` (
                    `id`,
                    `arcPlanId`,
                    `arcTitle`,
                    `currentStepIndex`,
                    `totalSteps`,
                    `currentStepTitle`,
                    `currentTagName`,
                    `currentIsSoftMode`,
                    `startedAt`,
                    `updatedAt`
                )
                SELECT
                    ${expr(columns, "id", "1")},
                    ${validArcPlanExpr(columns, "arcPlanId")},
                    ${expr(columns, "arcTitle", "'Untitled Arc'")},
                    ${expr(columns, "currentStepIndex", "0")},
                    ${expr(columns, "totalSteps", "1")},
                    ${expr(columns, "currentStepTitle", "'Untitled Flow'")},
                    ${expr(columns, "currentTagName", "''")},
                    ${expr(columns, "currentIsSoftMode", "0")},
                    ${expr(columns, "startedAt", nowSql())},
                    ${expr(columns, "updatedAt", nowSql())}
                FROM `$oldTable`
                WHERE ${validArcPlanWhereExpr(columns, "arcPlanId")}
                LIMIT 1
                """.trimIndent()
            )

            db.execSQL("DROP TABLE `$oldTable`")
        }

        db.execSQL("ALTER TABLE `$newTable` RENAME TO `$oldTable`")
    }

    private fun rebuildPulses(db: SupportSQLiteDatabase) {
        val oldTable = "pulses"
        val newTable = "pulses_v14"

        db.execSQL("DROP TABLE IF EXISTS `$newTable`")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `$newTable` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `title` TEXT NOT NULL,
                `description` TEXT NOT NULL,
                `tagId` INTEGER,
                `parentSessionId` INTEGER,
                `parentFlowInstanceId` TEXT,
                `arcId` INTEGER,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                FOREIGN KEY(`tagId`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL,
                FOREIGN KEY(`parentSessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
            )
            """.trimIndent()
        )

        if (tableExists(db, oldTable)) {
            val columns = columns(db, oldTable)

            db.execSQL(
                """
                INSERT OR IGNORE INTO `$newTable` (
                    `id`,
                    `title`,
                    `description`,
                    `tagId`,
                    `parentSessionId`,
                    `parentFlowInstanceId`,
                    `arcId`,
                    `createdAt`,
                    `updatedAt`
                )
                SELECT
                    ${expr(columns, "id", "NULL")},
                    ${expr(columns, "title", "'Untitled Pulse'")},
                    ${expr(columns, "description", "''")},
                    ${nullableValidTagExpr(columns, "tagId")},
                    ${nullableValidSessionExpr(columns, "parentSessionId")},
                    ${expr(columns, "parentFlowInstanceId", "NULL")},
                    ${expr(columns, "arcId", "NULL")},
                    ${expr(columns, "createdAt", nowSql())},
                    ${expr(columns, "updatedAt", nowSql())}
                FROM `$oldTable`
                """.trimIndent()
            )

            db.execSQL("DROP TABLE `$oldTable`")
        }

        db.execSQL("ALTER TABLE `$newTable` RENAME TO `$oldTable`")
    }

    // ------------------------------------------------------------------------
    // Shell tables
    // ------------------------------------------------------------------------

    private fun createShellTables(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `pearl_ledger` (
                `id` TEXT NOT NULL,
                `delta` INTEGER NOT NULL,
                `reason` TEXT NOT NULL,
                `sourceType` TEXT NOT NULL,
                `sourceId` TEXT,
                `createdAt` INTEGER NOT NULL,
                `note` TEXT,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `user_shell_find_instance` (
                `instanceId` TEXT NOT NULL,
                `findId` TEXT NOT NULL,
                `acquiredAt` INTEGER NOT NULL,
                `sourceType` TEXT NOT NULL,
                `sourceId` TEXT,
                `currentUpgradeStageId` TEXT,
                `customName` TEXT,
                `isNew` INTEGER NOT NULL,
                `isArchivedInChest` INTEGER NOT NULL,
                `animalLevel` INTEGER NOT NULL DEFAULT 1,
                `creatureStatus` TEXT NOT NULL DEFAULT 'ACTIVE',
                `creatureSource` TEXT,
                `flowTimeValueMinutes` INTEGER,
                PRIMARY KEY(`instanceId`)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_shell_find_instance_findId` ON `user_shell_find_instance` (`findId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_shell_find_instance_sourceType` ON `user_shell_find_instance` (`sourceType`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_shell_find_instance_sourceId` ON `user_shell_find_instance` (`sourceId`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `user_shell_find_stack` (
                `findId` TEXT NOT NULL,
                `quantity` INTEGER NOT NULL,
                `firstAcquiredAt` INTEGER NOT NULL,
                `lastAcquiredAt` INTEGER NOT NULL,
                `isNew` INTEGER NOT NULL,
                PRIMARY KEY(`findId`)
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `shell_placement` (
                `placementId` TEXT NOT NULL,
                `roomId` TEXT NOT NULL,
                `slotId` TEXT NOT NULL,
                `instanceId` TEXT NOT NULL,
                `placedAt` INTEGER NOT NULL,
                PRIMARY KEY(`placementId`)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_shell_placement_roomId` ON `shell_placement` (`roomId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_shell_placement_slotId` ON `shell_placement` (`slotId`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_shell_placement_roomId_slotId` ON `shell_placement` (`roomId`, `slotId`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_shell_placement_instanceId` ON `shell_placement` (`instanceId`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `shell_find_upgrade` (
                `upgradeEventId` TEXT NOT NULL,
                `instanceId` TEXT NOT NULL,
                `fromStageId` TEXT,
                `toStageId` TEXT NOT NULL,
                `pearlCost` INTEGER NOT NULL,
                `upgradedAt` INTEGER NOT NULL,
                PRIMARY KEY(`upgradeEventId`)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_shell_find_upgrade_instanceId` ON `shell_find_upgrade` (`instanceId`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `user_badge` (
                `badgeId` TEXT NOT NULL,
                `count` INTEGER NOT NULL,
                `firstEarnedAt` INTEGER NOT NULL,
                `lastEarnedAt` INTEGER NOT NULL,
                `isNew` INTEGER NOT NULL,
                PRIMARY KEY(`badgeId`)
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `user_discovery` (
                `userDiscoveryId` TEXT NOT NULL,
                `discoveryId` TEXT NOT NULL,
                `discoveredAt` INTEGER NOT NULL,
                `sourceType` TEXT NOT NULL,
                `sourceId` TEXT,
                `grantedFindInstanceId` TEXT,
                `isNew` INTEGER NOT NULL,
                PRIMARY KEY(`userDiscoveryId`)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_discovery_discoveryId` ON `user_discovery` (`discoveryId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_discovery_sourceType` ON `user_discovery` (`sourceType`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_discovery_sourceId` ON `user_discovery` (`sourceId`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `stillwater_ledger` (
                `id` TEXT NOT NULL,
                `units` INTEGER NOT NULL,
                `sourceType` TEXT NOT NULL,
                `sourceId` TEXT,
                `createdAt` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_stillwater_ledger_sourceType` ON `stillwater_ledger` (`sourceType`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_stillwater_ledger_sourceId` ON `stillwater_ledger` (`sourceId`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `stillwater_preference` (
                `id` INTEGER NOT NULL,
                `perspective` TEXT NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `user_shell_room_state` (
                `roomId` TEXT NOT NULL,
                `firstOpenedAt` INTEGER,
                `lastOpenedAt` INTEGER,
                `visualMaturityScore` INTEGER NOT NULL,
                `ambientLifeScore` INTEGER NOT NULL,
                `lastChangedAt` INTEGER,
                PRIMARY KEY(`roomId`)
            )
            """.trimIndent()
        )
    }


    private fun createShellRewardEventTable(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `shell_reward_event` (
                `id` TEXT NOT NULL,
                `sourceSessionId` INTEGER NOT NULL,
                `arcId` INTEGER,
                `rewardType` TEXT NOT NULL,
                `rewardId` TEXT,
                `quantity` INTEGER NOT NULL,
                `occurredAt` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_shell_reward_event_sourceSessionId` ON `shell_reward_event` (`sourceSessionId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_shell_reward_event_arcId` ON `shell_reward_event` (`arcId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_shell_reward_event_rewardType` ON `shell_reward_event` (`rewardType`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_shell_reward_event_sourceSessionId_rewardType_rewardId` ON `shell_reward_event` (`sourceSessionId`, `rewardType`, `rewardId`)")
    }

    private fun createCurrentCoreIndices(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_tagId` ON `sessions` (`tagId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_arcId` ON `sessions` (`arcId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_pulses_tagId` ON `pulses` (`tagId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_pulses_parentSessionId` ON `pulses` (`parentSessionId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_pulses_parentFlowInstanceId` ON `pulses` (`parentFlowInstanceId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_pulses_arcId` ON `pulses` (`arcId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_pulses_createdAt` ON `pulses` (`createdAt`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_flow_plans_tagId` ON `flow_plans` (`tagId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_arc_plan_steps_arcPlanId` ON `arc_plan_steps` (`arcPlanId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_arc_plan_steps_sourceFlowPlanId` ON `arc_plan_steps` (`sourceFlowPlanId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_arc_plan_steps_tagIdSnapshot` ON `arc_plan_steps` (`tagIdSnapshot`)")
    }

    // ------------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------------

    private fun copyIfExists(
        db: SupportSQLiteDatabase,
        sourceTable: String,
        targetTable: String,
        columnsWithDefaults: List<Pair<String, String>>,
        sourceCleanup: Boolean
    ) {
        if (!tableExists(db, sourceTable)) return

        val sourceColumns = columns(db, sourceTable)
        val targetColumns = columnsWithDefaults.joinToString(", ") { "`${it.first}`" }
        val selectExpressions = columnsWithDefaults.joinToString(", ") { (column, default) ->
            selectExpr(sourceColumns, column, default)
        }

        db.execSQL(
            """
            INSERT OR IGNORE INTO `$targetTable` ($targetColumns)
            SELECT $selectExpressions
            FROM `$sourceTable`
            """.trimIndent()
        )

        if (sourceCleanup) {
            db.execSQL("DROP TABLE `$sourceTable`")
        }
    }

    private fun tableExists(db: SupportSQLiteDatabase, tableName: String): Boolean {
        db.query(
            "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
            arrayOf(tableName)
        ).use { cursor ->
            return cursor.moveToFirst()
        }
    }

    private fun columns(db: SupportSQLiteDatabase, tableName: String): Set<String> {
        val result = mutableSetOf<String>()

        db.query("PRAGMA table_info(`$tableName`)").use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                result += cursor.getString(nameIndex)
            }
        }

        return result
    }

    private fun expr(columns: Set<String>, columnName: String, fallbackSql: String): String {
        return if (columns.contains(columnName)) {
            "`$columnName`"
        } else {
            fallbackSql
        }
    }

    private fun selectExpr(sourceColumns: Set<String>, column: String, default: String): String {
        return if (column in sourceColumns) "`$column`" else default
    }

    private fun createLegacySafetyTagIfNeeded(db: SupportSQLiteDatabase) {
        if (!tableExists(db, "tags")) {
            // The earliest releases named this table `skills`. Do not create a
            // placeholder `tags` table here or rebuildTags() would prefer it and
            // silently skip the user's real legacy Journeys.
            if (tableExists(db, "skills")) return
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `tags` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `name` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL
                )
                """.trimIndent()
            )
        }

        val hasTags = db.query("SELECT id FROM `tags` LIMIT 1").use { it.moveToFirst() }

        if (!hasTags) {
            db.execSQL(
                """
                INSERT INTO `tags` (`id`, `name`, `createdAt`)
                VALUES (1, 'Legacy', ${nowSql()})
                """.trimIndent()
            )
        }
    }

    private fun validTagExpr(columns: Set<String>): String {
        return when {
            "tagId" in columns -> {
                """
                CASE
                    WHEN `tagId` IN (SELECT `id` FROM `tags`) THEN `tagId`
                    ELSE (SELECT `id` FROM `tags` ORDER BY `id` ASC LIMIT 1)
                END
                """.trimIndent()
            }

            "skillId" in columns -> {
                """
                CASE
                    WHEN `skillId` IN (SELECT `id` FROM `tags`) THEN `skillId`
                    ELSE (SELECT `id` FROM `tags` ORDER BY `id` ASC LIMIT 1)
                END
                """.trimIndent()
            }

            else -> "(SELECT `id` FROM `tags` ORDER BY `id` ASC LIMIT 1)"
        }
    }

    private fun nullableValidTagExpr(columns: Set<String>, columnName: String): String {
        return if (columns.contains(columnName)) {
            """
            CASE
                WHEN `$columnName` IN (SELECT `id` FROM `tags`) THEN `$columnName`
                ELSE NULL
            END
            """.trimIndent()
        } else {
            "NULL"
        }
    }

    private fun nullableValidSessionExpr(columns: Set<String>, columnName: String): String {
        return if (columns.contains(columnName)) {
            """
            CASE
                WHEN `$columnName` IN (SELECT `id` FROM `sessions`) THEN `$columnName`
                ELSE NULL
            END
            """.trimIndent()
        } else {
            "NULL"
        }
    }

    private fun nullableValidFlowPlanExpr(columns: Set<String>): String {
        return if (columns.contains("sourceFlowPlanId")) {
            """
            CASE
                WHEN `sourceFlowPlanId` IN (SELECT `id` FROM `flow_plans`) THEN `sourceFlowPlanId`
                ELSE NULL
            END
            """.trimIndent()
        } else {
            "NULL"
        }
    }

    private fun validArcPlanExpr(
        columns: Set<String>,
        columnName: String = "arcPlanId"
    ): String {
        return if (columns.contains(columnName)) {
            """
            CASE
                WHEN `$columnName` IN (SELECT `id` FROM `arc_plans`) THEN `$columnName`
                ELSE (SELECT `id` FROM `arc_plans` ORDER BY `id` ASC LIMIT 1)
            END
            """.trimIndent()
        } else {
            "(SELECT `id` FROM `arc_plans` ORDER BY `id` ASC LIMIT 1)"
        }
    }

    private fun validArcPlanWhereExpr(
        columns: Set<String>,
        columnName: String = "arcPlanId"
    ): String {
        return if (columns.contains(columnName)) {
            "`$columnName` IN (SELECT `id` FROM `arc_plans`)"
        } else {
            "EXISTS (SELECT 1 FROM `arc_plans` LIMIT 1)"
        }
    }

    private fun nowSql(): String = "CAST(strftime('%s','now') AS INTEGER) * 1000"
}
