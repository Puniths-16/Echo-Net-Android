package com.echonet.app.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.echonet.app.data.local.db.dao.*
import com.echonet.app.data.local.db.entity.*

@Database(
    entities = [
        MessageEntity::class,
        ThreadEntity::class,
        DTNPacketEntity::class,
        MeshNodeEntity::class,
        PeerIdentityEntity::class,
        AiMessageEntity::class,
        ForwardingEventEntity::class,
        ResearchLogEntity::class
    ],
    version = 4,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun messageDao(): MessageDao
    abstract fun threadDao(): ThreadDao
    abstract fun dtnPacketDao(): DTNPacketDao
    abstract fun meshNodeDao(): MeshNodeDao
    abstract fun peerIdentityDao(): PeerIdentityDao
    abstract fun aiMessageDao(): AiMessageDao
    abstract fun forwardingEventDao(): ForwardingEventDao
    abstract fun researchLogDao(): ResearchLogDao

    companion object {
        const val DATABASE_NAME = "echo_net_db"

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `peer_identities` ADD COLUMN `trustState` TEXT NOT NULL DEFAULT 'UNVERIFIED'")
                db.execSQL("UPDATE `peer_identities` SET `trustState` = 'VERIFIED' WHERE `trusted` = 1")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Add state column to mesh_nodes
                db.execSQL("ALTER TABLE `mesh_nodes` ADD COLUMN `state` TEXT NOT NULL DEFAULT 'UNKNOWN'")

                // 2. Recreate dtn_packets with aligned schema while preserving existing data
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `dtn_packets_new` (
                        `packetId` TEXT NOT NULL,
                        `sourceNodeId` TEXT NOT NULL,
                        `destinationNodeId` TEXT NOT NULL,
                        `messageType` TEXT NOT NULL,
                        `priority` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `ttl` INTEGER NOT NULL,
                        `expiresAt` INTEGER NOT NULL,
                        `hopCount` INTEGER NOT NULL,
                        `maxHopCount` INTEGER NOT NULL,
                        `ackRequired` INTEGER NOT NULL,
                        `retryCount` INTEGER NOT NULL,
                        `maxRetries` INTEGER NOT NULL,
                        `payload` TEXT NOT NULL,
                        `nonce` TEXT NOT NULL,
                        `protocolVersion` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        PRIMARY KEY(`packetId`)
                    )
                """.trimIndent())

                // Copy existing rows from dtn_packets to dtn_packets_new with priority mapping
                // Legacy: 1=SOS -> 1(SOS), 2=VOICE -> 5(NORMAL), 3=TEXT -> 5(NORMAL), 4=MEDIA -> 5(NORMAL)
                db.execSQL("""
                    INSERT INTO `dtn_packets_new` (
                        `packetId`, `sourceNodeId`, `destinationNodeId`, `messageType`,
                        `priority`, `createdAt`, `ttl`, `expiresAt`, `hopCount`,
                        `maxHopCount`, `ackRequired`, `retryCount`, `maxRetries`,
                        `payload`, `nonce`, `protocolVersion`, `status`
                    )
                    SELECT
                        `id`,
                        `sourceId`,
                        `destination`,
                        'TEXT',
                        CASE 
                            WHEN `priority` = 1 THEN 1
                            WHEN `priority` = 2 THEN 5
                            WHEN `priority` = 3 THEN 5
                            WHEN `priority` = 4 THEN 5
                            ELSE 5
                        END,
                        `createdAt`,
                        `ttl`,
                        `expiresAt`,
                        `hopCount`,
                        10,
                        0,
                        `retries`,
                        `maxRetries`,
                        `payload`,
                        `nonce`,
                        1,
                        `status`
                    FROM `dtn_packets`
                """.trimIndent())

                db.execSQL("DROP TABLE `dtn_packets`")
                db.execSQL("ALTER TABLE `dtn_packets_new` RENAME TO `dtn_packets`")

                // 3. Create forwarding_events table
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `forwarding_events` (
                        `eventId` TEXT NOT NULL,
                        `packetId` TEXT NOT NULL,
                        `nodeId` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL,
                        `eventType` TEXT NOT NULL,
                        `fromNodeId` TEXT NOT NULL,
                        `toNodeId` TEXT NOT NULL,
                        `hopCount` INTEGER NOT NULL,
                        `priority` INTEGER NOT NULL,
                        `linkQuality` REAL NOT NULL,
                        `queueLoad` INTEGER NOT NULL,
                        `decisionScore` REAL NOT NULL,
                        `success` INTEGER NOT NULL,
                        `failureReason` TEXT,
                        PRIMARY KEY(`eventId`)
                    )
                """.trimIndent())

                // 4. Create research_logs table
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `research_logs` (
                        `logId` TEXT NOT NULL,
                        `eventType` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL,
                        `nodeId` TEXT NOT NULL,
                        `packetId` TEXT,
                        `details` TEXT NOT NULL,
                        PRIMARY KEY(`logId`)
                    )
                """.trimIndent())
            }
        }
    }
}
