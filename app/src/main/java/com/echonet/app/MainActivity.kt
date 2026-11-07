package com.echonet.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.navigation.EchoNetNavigation
import com.echonet.app.ui.theme.Background
import com.echonet.app.ui.theme.EchoNetTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var identityManager: IdentityManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            EchoNetTheme {
                val isOnboardingComplete by identityManager.isOnboardingComplete.collectAsState(initial = null)

                when (isOnboardingComplete) {
                    null -> {
                        // Loading state — show dark background while checking
                        Box(modifier = Modifier.fillMaxSize().background(Background))
                    }
                    else -> {
                        EchoNetNavigation(
                            startWithOnboarding = isOnboardingComplete == false
                        )
                    }
                }
            }
        }
    }
}
