package com.echonet.app

import com.echonet.app.data.local.db.dao.MessageDao
import com.echonet.app.data.local.db.dao.ThreadDao
import com.echonet.app.data.local.db.entity.MessageEntity
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.model.Message
import com.echonet.app.data.model.MessageStatus
import com.echonet.app.data.model.MessageType
import com.echonet.app.data.repository.MessagesRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class MessageSecurityTruthfulnessTest {

    private val messageDao: MessageDao = mockk(relaxed = true)
    private val threadDao: ThreadDao = mockk(relaxed = true)
    private val identityManager: IdentityManager = mockk(relaxed = true)
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        every { threadDao.getAllThreads() } returns flowOf(emptyList())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun testMessageEntityDefaultsEncryptedToFalse() {
        val entity = MessageEntity(
            id = UUID.randomUUID().toString(),
            threadId = "thread-1",
            fromId = "sender-1",
            fromName = "Sender",
            content = "Plain text emergency payload"
        )

        // Truthfulness rule (AGENTS.md §6, §11): Do not claim encrypted unless genuinely encrypted
        assertFalse("MessageEntity must default encrypted to false", entity.encrypted)
        assertEquals(MessageType.TEXT, entity.type)
        assertEquals(MessageStatus.SENT, entity.status)
    }

    @Test
    fun testDomainMessageModelDefaultsEncryptedToFalse() {
        val model = Message(
            threadId = "thread-2",
            fromId = "sender-2",
            fromName = "Sender",
            content = "Plain emergency alert"
        )

        assertFalse("Domain Message must default encrypted to false", model.encrypted)
    }

    @Test
    fun testMessagesRepositoryUsesRealDeviceIdAndTruthfulEncryptionStatus() = runTest {
        val genuineDeviceId = UUID.randomUUID().toString()
        coEvery { identityManager.getDeviceId() } returns genuineDeviceId

        val repository = MessagesRepository(
            messageDao = messageDao,
            threadDao = threadDao,
            identityManager = identityManager
        )

        val slot = slot<MessageEntity>()
        coEvery { messageDao.insert(capture(slot)) } returns Unit

        repository.sendMessage("thread-100", "Critical update")
        testScheduler.advanceUntilIdle()

        coVerify(timeout = 2000, exactly = 1) { messageDao.insert(capture(slot)) }

        val captured = slot.captured
        // Decoupled from hardcoded mock "node-self"
        assertEquals(genuineDeviceId, captured.fromId)
        assertNotEquals("node-self", captured.fromId)

        // Truthful encryption assertion: unencrypted link must not claim to be encrypted
        assertFalse(captured.encrypted)
        assertEquals("Critical update", captured.content)
    }
}
