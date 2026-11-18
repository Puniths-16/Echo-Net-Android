package com.echonet.app.data.local.mesh.ble

import com.echonet.app.data.local.db.dao.MeshNodeDao
import com.echonet.app.data.local.db.dao.ResearchLogDao
import com.echonet.app.data.local.db.entity.MeshNodeEntity
import com.echonet.app.data.local.db.entity.ResearchLogEntity
import com.echonet.app.data.model.NodeState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Periodically evaluates peer lastSeen timestamps and ages peers truthfully:
 * - < 30s: Active (retains CONNECTED or DISCOVERED)
 * - 30s - 60s: Stale (DEGRADED)
 * - >= 60s: Inactive (OFFLINE)
 * - >= 300s (5 min): Eligible for purge
 *
 * Truthfulness guarantee: Does not fabricate distance, RSSI, or telemetry during state transitions.
 */
@Singleton
class BlePeerAgingEngine @Inject constructor(
    private val meshNodeDao: MeshNodeDao,
    private val researchLogDao: ResearchLogDao
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var agingJob: Job? = null

    fun start() {
        if (agingJob != null) return
        agingJob = scope.launch {
            while (isActive) {
                delay(EVALUATION_INTERVAL_MS)
                performAging(System.currentTimeMillis())
            }
        }
    }

    fun stop() {
        agingJob?.cancel()
        agingJob = null
    }

    suspend fun performAging(currentTime: Long) {
        val nodes = try {
            meshNodeDao.getAllNodes().first()
        } catch (_: Exception) {
            emptyList()
        }

        for (node in nodes) {
            val elapsed = currentTime - node.lastSeen
            if (node.state != NodeState.CONNECTED && elapsed >= PURGE_THRESHOLD_MS) {
                meshNodeDao.deleteById(node.id)
                researchLogDao.insert(
                    ResearchLogEntity(
                        eventType = "PEER_PURGED",
                        nodeId = node.id,
                        details = "Purged unreachable node ${node.id} after ${elapsed}ms"
                    )
                )
                continue
            }
            val newState = evaluateNodeState(node.state, node.lastSeen, currentTime)
            if (newState != node.state) {
                val updated = node.copy(state = newState)
                meshNodeDao.upsert(updated)
                researchLogDao.insert(
                    ResearchLogEntity(
                        eventType = "PEER_AGED",
                        nodeId = node.id,
                        details = "Node ${node.id} aged from ${node.state} to $newState (lastSeen=${node.lastSeen}, elapsed=${elapsed}ms)"
                    )
                )
            }
        }
    }

    companion object {
        const val EVALUATION_INTERVAL_MS = 10_000L
        const val STALE_THRESHOLD_MS = 30_000L     // 30s -> DEGRADED
        const val OFFLINE_THRESHOLD_MS = 60_000L   // 60s -> OFFLINE
        const val PURGE_THRESHOLD_MS = 300_000L    // 5 mins -> eligible for purge

        fun evaluateNodeState(
            currentState: NodeState,
            lastSeen: Long,
            currentTime: Long
        ): NodeState {
            val elapsed = currentTime - lastSeen
            return when {
                elapsed < STALE_THRESHOLD_MS -> {
                    // Node recently seen; retain CONNECTED if active, otherwise DISCOVERED
                    if (currentState == NodeState.CONNECTED) NodeState.CONNECTED else NodeState.DISCOVERED
                }
                elapsed < OFFLINE_THRESHOLD_MS -> {
                    // Stale node: transition to DEGRADED without fabricating RSSI
                    NodeState.DEGRADED
                }
                else -> {
                    // Gone offline
                    NodeState.OFFLINE
                }
            }
        }
    }
}
