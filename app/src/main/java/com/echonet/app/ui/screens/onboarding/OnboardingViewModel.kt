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

    // Regex: Letters, numbers, spaces, underscore, or hyphen. Min 3, max 16 characters.
    private val nodeNameRegex = Regex("^[A-Za-z0-9 _-]{3,16}$")

    fun updateNodeName(name: String) {
        // Preserve exact user casing and spaces up to 16 chars
        val limited = name.take(16)
        val trimmed = limited.trim()

        // Validate
        val error = when {
            limited.isEmpty() -> null
            trimmed.length < 3 -> "Minimum 3 characters required"
            !trimmed.matches(Regex("^[A-Za-z0-9 _-]+$")) -> "Use letters, numbers, spaces, _ or -"
            trimmed.startsWith("-") || trimmed.endsWith("-") -> "Cannot start or end with hyphen"
            else -> null
        }
        val isValid = trimmed.length in 3..16 &&
                trimmed.matches(nodeNameRegex) &&
                !trimmed.startsWith("-") &&
                !trimmed.endsWith("-")

        _state.update {
            it.copy(
                nodeName = limited,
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

        val name = _state.value.nodeName.trim()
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
