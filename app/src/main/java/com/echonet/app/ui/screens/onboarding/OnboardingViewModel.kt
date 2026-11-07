package com.echonet.app.ui.screens.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.model.DeviceIdentity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class OnboardingState(
    val currentStep: Int = 0,
    val nodeName: String = "",
    val nodeNameError: String? = null,
    val isNodeNameValid: Boolean = false,
    val isInitializing: Boolean = false,
    val identity: DeviceIdentity? = null,
    val isComplete: Boolean = false,
    val error: String? = null
)

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val identityManager: IdentityManager
) : ViewModel() {

    private val _state = MutableStateFlow(OnboardingState())
    val state = _state.asStateFlow()

    // Regex: A-Z, 0-9, hyphen only. Min 3, max 12 characters.
    private val nodeNameRegex = Regex("^[A-Z0-9-]{3,12}$")

    fun updateNodeName(name: String) {
        // Auto-uppercase and limit to 12 chars
        val filtered = name.uppercase().take(12)

        // Validate
        val error = when {
            filtered.isEmpty() -> null // Don't show error on empty (user is still typing)
            filtered.length < 3 -> "Minimum 3 characters required"
            !filtered.matches(Regex("^[A-Z0-9-]+$")) -> "Only A-Z, 0-9, and hyphen (-) allowed"
            filtered.startsWith("-") || filtered.endsWith("-") -> "Cannot start or end with hyphen"
            else -> null
        }
        val isValid = filtered.isNotEmpty() && filtered.matches(nodeNameRegex) &&
                !filtered.startsWith("-") && !filtered.endsWith("-")

        _state.update {
            it.copy(
                nodeName = filtered,
                nodeNameError = error,
                isNodeNameValid = isValid
            )
        }
    }

    fun nextStep() {
        _state.update { it.copy(currentStep = it.currentStep + 1) }
    }

    fun previousStep() {
        _state.update { it.copy(currentStep = (it.currentStep - 1).coerceAtLeast(0)) }
    }

    fun initializeIdentity() {
        // Guard: must have valid name
        if (!_state.value.isNodeNameValid) return
        // Guard: prevent duplicate generation
        if (_state.value.identity != null) return
        if (_state.value.isInitializing) return

        val name = _state.value.nodeName
        _state.update { it.copy(isInitializing = true, error = null) }

        viewModelScope.launch {
            try {
                val identity = identityManager.initializeIdentity(name)
                _state.update {
                    it.copy(
                        isInitializing = false,
                        identity = identity,
                        currentStep = it.currentStep + 1
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isInitializing = false,
                        error = "Failed to generate identity: ${e.message}"
                    )
                }
            }
        }
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            identityManager.completeOnboarding()
            _state.update { it.copy(isComplete = true) }
        }
    }
}
