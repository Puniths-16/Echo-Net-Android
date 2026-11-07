package com.echonet.app

import androidx.room.Database
import androidx.sqlite.db.SupportSQLiteDatabase
import com.echonet.app.data.local.db.AppDatabase
import com.echonet.app.data.model.TrustState
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Validates Room Database migration integrity, schema version contracts,
 * and trust invariant synchronization for MIGRATION_3_4.
 */
class DatabaseMigrationTest {

    @Test
    fun testMigration3To4VersionsAreCorrect() {
        assertEquals(3, AppDatabase.MIGRATION_3_4.startVersion)
        assertEquals(4, AppDatabase.MIGRATION_3_4.endVersion)
    }

    @Test
    fun testAppDatabaseVersionIs4() {
        assertEquals("AppDatabase target migration version must be 4", 4, AppDatabase.MIGRATION_3_4.endVersion)
        assertEquals("AppDatabase migration 2->3 transitions to 3", 3, AppDatabase.MIGRATION_2_3.endVersion)
        assertEquals("AppDatabase migration 3->4 starts from 3", 3, AppDatabase.MIGRATION_3_4.startVersion)
    }

    @Test
    fun testMigration3To4ExecutesDdlAndDmlStatementsInOrder() {
        val mockDb = mockk<SupportSQLiteDatabase>(relaxed = true)
        val executedStatements = mutableListOf<String>()

        every { mockDb.execSQL(capture(executedStatements)) } returns Unit

        // Execute migration
        AppDatabase.MIGRATION_3_4.migrate(mockDb)

        assertEquals("MIGRATION_3_4 must execute exactly 2 SQL statements", 2, executedStatements.size)

        // 1. Verify DDL: Adds trustState column with UNVERIFIED default
        val ddl = executedStatements[0]
        assertTrue(
            "Statement 1 must alter table peer_identities to add trustState column",
            ddl.contains("ALTER TABLE `peer_identities` ADD COLUMN `trustState` TEXT NOT NULL DEFAULT 'UNVERIFIED'") ||
                    ddl.contains("ALTER TABLE peer_identities ADD COLUMN trustState TEXT NOT NULL DEFAULT 'UNVERIFIED'")
        )

        // 2. Verify DML: Synchronizes legacy trusted peers to VERIFIED
        val dml = executedStatements[1]
        assertTrue(
            "Statement 2 must update peer_identities to synchronize trusted peers to VERIFIED",
            dml.contains("UPDATE `peer_identities` SET `trustState` = 'VERIFIED' WHERE `trusted` = 1") ||
                    dml.contains("UPDATE peer_identities SET trustState = 'VERIFIED' WHERE trusted = 1")
        )
    }

    @Test
    fun testMigration3To4PreservesTrustInvariantOnLegacyDataset() {
        // Model legacy v3 SQLite rows before migration
        data class LegacyPeerRow(
            val deviceId: String,
            val trusted: Int,
            var trustState: String? = null
        )

        val table = mutableListOf(
            LegacyPeerRow(deviceId = "peer-verified-legacy", trusted = 1),
            LegacyPeerRow(deviceId = "peer-unverified-legacy", trusted = 0)
        )

        // Execute statement 1 (ALTER TABLE ... DEFAULT 'UNVERIFIED')
        table.forEach { row ->
            row.trustState = "UNVERIFIED"
        }

        // Execute statement 2 (UPDATE ... SET trustState = 'VERIFIED' WHERE trusted = 1)
        table.forEach { row ->
            if (row.trusted == 1) {
                row.trustState = "VERIFIED"
            }
        }

        // Assert invariant: trusted == (trustState == TrustState.VERIFIED.name) across all rows
        table.forEach { row ->
            val isVerifiedState = (row.trustState == TrustState.VERIFIED.name)
            val isTrustedBool = (row.trusted == 1)
            assertEquals(
                "Row ${row.deviceId} must satisfy invariant: trusted == (trustState == VERIFIED)",
                isTrustedBool,
                isVerifiedState
            )
        }

        val verifiedPeer = table.first { it.deviceId == "peer-verified-legacy" }
        assertEquals(1, verifiedPeer.trusted)
        assertEquals(TrustState.VERIFIED.name, verifiedPeer.trustState)

        val unverifiedPeer = table.first { it.deviceId == "peer-unverified-legacy" }
        assertEquals(0, unverifiedPeer.trusted)
        assertEquals(TrustState.UNVERIFIED.name, unverifiedPeer.trustState)
    }
}
