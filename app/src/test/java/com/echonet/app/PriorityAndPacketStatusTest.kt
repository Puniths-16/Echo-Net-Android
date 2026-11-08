package com.echonet.app

import com.echonet.app.data.local.db.Converters
import com.echonet.app.data.local.db.entity.DTNPacketEntity
import com.echonet.app.data.model.DTNPacket
import com.echonet.app.data.model.NodeState
import com.echonet.app.data.model.PacketStatus
import com.echonet.app.data.model.Priority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PriorityAndPacketStatusTest {

    private lateinit var converters: Converters

    @Before
    fun setUp() {
        converters = Converters()
    }

    @Test
    fun testPriorityValuesAndOrdering() {
        // Assert explicit numeric values
        assertEquals(0, Priority.CRITICAL_SOS.value)
        assertEquals(1, Priority.SOS.value)
        assertEquals(2, Priority.MEDICAL.value)
        assertEquals(3, Priority.HELP.value)
        assertEquals(4, Priority.INFORMATION.value)
        assertEquals(5, Priority.NORMAL.value)

        // Lower numeric value means higher priority
        assertTrue(Priority.CRITICAL_SOS.value < Priority.SOS.value)
        assertTrue(Priority.SOS.value < Priority.MEDICAL.value)
        assertTrue(Priority.MEDICAL.value < Priority.HELP.value)
        assertTrue(Priority.HELP.value < Priority.INFORMATION.value)
        assertTrue(Priority.INFORMATION.value < Priority.NORMAL.value)

        val unsorted = listOf(
            Priority.NORMAL,
            Priority.CRITICAL_SOS,
            Priority.HELP,
            Priority.INFORMATION,
            Priority.SOS,
            Priority.MEDICAL
        )
        val sorted = unsorted.sortedBy { it.value }

        assertEquals(
            listOf(
                Priority.CRITICAL_SOS,
                Priority.SOS,
                Priority.MEDICAL,
                Priority.HELP,
                Priority.INFORMATION,
                Priority.NORMAL
            ),
            sorted
        )
    }

    @Test
    fun testPriorityConvertersAndFallback() {
        // Roundtrip each priority
        Priority.entries.forEach { priority ->
            val intVal = converters.fromPriority(priority)
            assertEquals(priority.value, intVal)
            val decoded = converters.toPriority(intVal)
            assertEquals(priority, decoded)
        }

        // Out-of-bounds / legacy integer fallback
        assertEquals(Priority.NORMAL, converters.toPriority(-1))
        assertEquals(Priority.NORMAL, converters.toPriority(99))
    }

    @Test
    fun testPacketStatusLifecycleAndFallback() {
        // Verify all 12 expected statuses exist
        val expectedStatuses = setOf(
            PacketStatus.CREATION,
            PacketStatus.QUEUED,
            PacketStatus.STORED,
            PacketStatus.FORWARDING,
            PacketStatus.RELAYED,
            PacketStatus.DELIVERED,
            PacketStatus.ACKNOWLEDGED,
            PacketStatus.EXPIRED,
            PacketStatus.CANCELLED,
            PacketStatus.FAILED,
            PacketStatus.UNKNOWN,
            PacketStatus.RETRYING
        )
        assertEquals(12, PacketStatus.entries.size)
        assertEquals(expectedStatuses, PacketStatus.entries.toSet())

        // Roundtrip each status
        PacketStatus.entries.forEach { status ->
            val strVal = converters.fromPacketStatus(status)
            val decoded = converters.toPacketStatus(strVal)
            assertEquals(status, decoded)
        }

        // Unknown status fallback
        assertEquals(PacketStatus.QUEUED, converters.toPacketStatus("UNKNOWN_NON_EXISTENT_STATUS"))
    }

    @Test
    fun testMessageStatusLifecycleAndFallback() {
        val expectedStatuses = setOf(
            com.echonet.app.data.model.MessageStatus.SENT,
            com.echonet.app.data.model.MessageStatus.QUEUED,
            com.echonet.app.data.model.MessageStatus.RELAYED,
            com.echonet.app.data.model.MessageStatus.DELIVERED,
            com.echonet.app.data.model.MessageStatus.EXPIRED,
            com.echonet.app.data.model.MessageStatus.CANCELLED,
            com.echonet.app.data.model.MessageStatus.FAILED
        )
        assertEquals(expectedStatuses, com.echonet.app.data.model.MessageStatus.entries.toSet())

        com.echonet.app.data.model.MessageStatus.entries.forEach { status ->
            val strVal = converters.fromMessageStatus(status)
            val decoded = converters.toMessageStatus(strVal)
            assertEquals(status, decoded)
        }

        assertEquals(com.echonet.app.data.model.MessageStatus.QUEUED, converters.toMessageStatus("INVALID_MESSAGE_STATUS"))
    }

    @Test
    fun testPriorityAliasInfo() {
        assertEquals(Priority.INFORMATION, Priority.INFO)
        assertEquals(4, Priority.INFO.value)
    }

    @Test
    fun testNodeStateLifecycleAndFallback() {
        val expectedStates = setOf(
            NodeState.UNKNOWN,
            NodeState.DISCOVERED,
            NodeState.CONNECTING,
            NodeState.CONNECTED,
            NodeState.ONLINE,
            NodeState.DEGRADED,
            NodeState.OFFLINE
        )
        assertEquals(expectedStates, NodeState.entries.toSet())

        NodeState.entries.forEach { state ->
            val strVal = converters.fromNodeState(state)
            val decoded = converters.toNodeState(strVal)
            assertEquals(state, decoded)
        }

        assertEquals(NodeState.UNKNOWN, converters.toNodeState("NOT_A_REAL_STATE"))
    }

    @Test
    fun testDTNPacketBackwardCompatibilityProperties() {
        val packet = DTNPacket(
            packetId = "pkt-123",
            sourceNodeId = "node-A",
            destinationNodeId = "node-B",
            priority = Priority.CRITICAL_SOS,
            retryCount = 2,
            payload = "Emergency alert"
        )

        assertEquals("pkt-123", packet.id)
        assertEquals("node-B", packet.destination)
        assertEquals(2, packet.retries)

        val entity = DTNPacketEntity(
            packetId = "pkt-456",
            sourceNodeId = "node-C",
            destinationNodeId = "node-D",
            priority = Priority.SOS,
            retryCount = 1,
            payload = "Medical request"
        )

        assertEquals("pkt-456", entity.id)
        assertEquals("node-C", entity.sourceId)
        assertEquals("node-D", entity.destination)
        assertEquals(1, entity.retries)
    }
}
