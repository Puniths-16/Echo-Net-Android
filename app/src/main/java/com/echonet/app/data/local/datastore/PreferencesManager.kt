package com.echonet.app.data.local.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.echonet.app.data.local.ai.AiMode
import com.echonet.app.data.model.NetworkMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "echo_net_prefs")

data class PersistedResponderState(
    val isVerifiedRescueTeam: Boolean = false,
    val responderLabel: String = "",
    val credentialId: String = "",
    val activatedAt: Long? = null
)

@Singleton
class PreferencesManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val NETWORK_MODE = stringPreferencesKey("echo_net_mode")
        val IS_GATEWAY = booleanPreferencesKey("echo_net_gateway")
        val DTN_QUEUE = stringPreferencesKey("echo_net_dtn")
        val AI_MODE = stringPreferencesKey("echo_net_ai_mode")
        val ACTIVE_MODEL_ID = stringPreferencesKey("echo_net_active_model_id")
        val IMPORTED_MODEL_PATH = stringPreferencesKey("echo_net_imported_model_path")
        val RESPONDER_VERIFIED = booleanPreferencesKey("echo_net_responder_verified")
        val RESPONDER_LABEL = stringPreferencesKey("echo_net_responder_label")
        val RESPONDER_CREDENTIAL_ID = stringPreferencesKey("echo_net_responder_cred_id")
        val RESPONDER_ACTIVATED_AT = longPreferencesKey("echo_net_responder_activated_at")
    }

    val networkMode: Flow<NetworkMode> = context.dataStore.data.map { prefs ->
        val modeStr = prefs[Keys.NETWORK_MODE] ?: NetworkMode.PEACETIME.name
        try { NetworkMode.valueOf(modeStr) } catch (_: Exception) { NetworkMode.PEACETIME }
    }

    val isGateway: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.IS_GATEWAY] ?: false
    }

    val dtnQueueJson: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[Keys.DTN_QUEUE] ?: "[]"
    }

    suspend fun setNetworkMode(mode: NetworkMode) {
        context.dataStore.edit { it[Keys.NETWORK_MODE] = mode.name }
    }

    suspend fun setGateway(value: Boolean) {
        context.dataStore.edit { it[Keys.IS_GATEWAY] = value }
    }

    suspend fun setDtnQueue(json: String) {
        context.dataStore.edit { it[Keys.DTN_QUEUE] = json }
    }

    // ── Responder Role Persistence ────────────────────────────────────

    val responderState: Flow<PersistedResponderState> = context.dataStore.data.map { prefs ->
        PersistedResponderState(
            isVerifiedRescueTeam = prefs[Keys.RESPONDER_VERIFIED] ?: false,
            responderLabel = prefs[Keys.RESPONDER_LABEL] ?: "",
            credentialId = prefs[Keys.RESPONDER_CREDENTIAL_ID] ?: "",
            activatedAt = prefs[Keys.RESPONDER_ACTIVATED_AT]
        )
    }

    suspend fun setResponderState(state: PersistedResponderState) {
        context.dataStore.edit { prefs ->
            prefs[Keys.RESPONDER_VERIFIED] = state.isVerifiedRescueTeam
            prefs[Keys.RESPONDER_LABEL] = state.responderLabel
            prefs[Keys.RESPONDER_CREDENTIAL_ID] = state.credentialId
            if (state.activatedAt != null) {
                prefs[Keys.RESPONDER_ACTIVATED_AT] = state.activatedAt
            } else {
                prefs.remove(Keys.RESPONDER_ACTIVATED_AT)
            }
        }
    }

    // ── AI Mode & Model Path Persistence ─────────────────────────────

    val aiMode: Flow<AiMode> = context.dataStore.data.map { prefs ->
        val modeStr = prefs[Keys.AI_MODE] ?: AiMode.NORMAL.name
        try { AiMode.valueOf(modeStr) } catch (_: Exception) { AiMode.NORMAL }
    }

    val activeModelId: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[Keys.ACTIVE_MODEL_ID]
    }

    val importedModelPath: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[Keys.IMPORTED_MODEL_PATH]
    }

    suspend fun setAiMode(mode: AiMode) {
        context.dataStore.edit { it[Keys.AI_MODE] = mode.name }
    }

    suspend fun setActiveModelId(modelId: String?) {
        context.dataStore.edit {
            if (modelId != null) {
                it[Keys.ACTIVE_MODEL_ID] = modelId
            } else {
                it.remove(Keys.ACTIVE_MODEL_ID)
            }
        }
    }

    suspend fun setImportedModelPath(path: String?) {
        context.dataStore.edit {
            if (path != null) {
                it[Keys.IMPORTED_MODEL_PATH] = path
            } else {
                it.remove(Keys.IMPORTED_MODEL_PATH)
            }
        }
    }
}
