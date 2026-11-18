package com.echonet.app.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.echonet.app.R
import com.echonet.app.data.local.identity.ResponderSession
import com.echonet.app.data.local.mesh.RescueMeshEvent
import com.echonet.app.data.repository.NetworkRepository
import com.echonet.app.ui.components.EchoNetCard
import com.echonet.app.ui.screens.ai.AiAidScreen
import com.echonet.app.ui.screens.ai.AiModelsScreen
import com.echonet.app.ui.screens.chat.ChatScreen
import com.echonet.app.ui.screens.messages.MessagesScreen
import com.echonet.app.ui.screens.network.NetworkScreen
import com.echonet.app.ui.screens.onboarding.OnboardingScreen
import com.echonet.app.ui.screens.rescue.RescueInboxScreen
import com.echonet.app.ui.screens.sos.SosScreen
import com.echonet.app.ui.screens.status.StatusScreen
import com.echonet.app.ui.theme.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed class Screen(
    val route: String,
    val stringId: Int,
    val iconOutline: ImageVector,
    val iconFilled: ImageVector
) {
    object Status : Screen("status", R.string.tab_status, Icons.Outlined.Shield, Icons.Filled.Shield)
    object Messages : Screen("messages", R.string.tab_messages, Icons.Outlined.ChatBubbleOutline, Icons.Filled.ChatBubble)
    object Sos : Screen("sos", R.string.tab_sos, Icons.Outlined.Warning, Icons.Filled.Warning)
    object Rescue : Screen("rescue_inbox", R.string.tab_rescue, Icons.Outlined.LocalPolice, Icons.Filled.LocalPolice)
    object Network : Screen("network", R.string.tab_network, Icons.Outlined.Sensors, Icons.Filled.Sensors)
    object AiAid : Screen("ai", R.string.tab_ai, Icons.Outlined.Psychology, Icons.Filled.Psychology)
}

@HiltViewModel
class NavigationStateViewModel @Inject constructor(
    networkRepository: NetworkRepository
) : ViewModel() {
    val responderSession: StateFlow<ResponderSession> = networkRepository.responderSession

    private val _activeBannerEvent = MutableStateFlow<RescueMeshEvent?>(null)
    val activeBannerEvent: StateFlow<RescueMeshEvent?> = _activeBannerEvent.asStateFlow()

    init {
        viewModelScope.launch {
            networkRepository.rescueEvents.collect { event ->
                _activeBannerEvent.value = event
                delay(6500)
                if (_activeBannerEvent.value == event) {
                    _activeBannerEvent.value = null
                }
            }
        }
    }

    fun dismissBanner() {
        _activeBannerEvent.value = null
    }
}

@Composable
fun EchoNetNavigation(
    startWithOnboarding: Boolean,
    navStateViewModel: NavigationStateViewModel = hiltViewModel()
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    val responderSession by navStateViewModel.responderSession.collectAsState()
    val activeBanner by navStateViewModel.activeBannerEvent.collectAsState()

    val navItems = remember(responderSession.isVerifiedRescueTeam) {
        buildList {
            add(Screen.Status)
            add(Screen.Messages)
            add(Screen.Sos)
            if (responderSession.isVerifiedRescueTeam) {
                add(Screen.Rescue)
            }
            add(Screen.Network)
            add(Screen.AiAid)
        }
    }

    val showBottomBar = currentDestination?.route in navItems.map { it.route }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (showBottomBar) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .glassmorphism(
                                    shape = RoundedCornerShape(30.dp),
                                    backgroundColor = CardGlassStrong
                                )
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            navItems.forEach { screen ->
                                val isSelected = currentDestination?.hierarchy?.any { it.route == screen.route } == true
                                val selectedColor = when (screen) {
                                    Screen.Sos -> Crisis
                                    Screen.Rescue -> RescueCyan
                                    else -> Accent
                                }

                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                        .testTag("nav_tab_${screen.route}")
                                        .background(
                                            if (isSelected) selectedColor.copy(alpha = 0.14f) else Color.Transparent,
                                            RoundedCornerShape(22.dp)
                                        )
                                        .pressFeedback {
                                            navController.navigate(screen.route) {
                                                popUpTo(navController.graph.findStartDestination().id) {
                                                    saveState = true
                                                }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        }
                                        .padding(vertical = 6.dp, horizontal = 2.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = if (isSelected) screen.iconFilled else screen.iconOutline,
                                        contentDescription = stringResource(screen.stringId),
                                        tint = if (isSelected) selectedColor else MutedForeground,
                                        modifier = Modifier.size(21.dp)
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = stringResource(screen.stringId),
                                        color = if (isSelected) selectedColor else MutedForeground,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = if (startWithOnboarding) "onboarding" else Screen.Status.route,
                modifier = Modifier
                    .fillMaxSize()
                    .consumeWindowInsets(innerPadding)
            ) {
                composable("onboarding") {
                    OnboardingScreen(
                        onComplete = {
                            navController.navigate(Screen.Status.route) {
                                popUpTo("onboarding") { inclusive = true }
                            }
                        }
                    )
                }

                composable(Screen.Status.route) {
                    StatusScreen(
                        onNavigateToChat = { threadId -> navController.navigate("chat/$threadId") },
                        onNavigateToRescueInbox = { navController.navigate(Screen.Rescue.route) }
                    )
                }
                composable(Screen.Messages.route) {
                    MessagesScreen(navController)
                }
                composable(Screen.Sos.route) {
                    SosScreen(
                        onNavigateToChat = { threadId -> navController.navigate("chat/$threadId") }
                    )
                }
                composable(Screen.Rescue.route) {
                    RescueInboxScreen(
                        onNavigateToChat = { threadId -> navController.navigate("chat/$threadId") }
                    )
                }
                composable(Screen.Network.route) {
                    NetworkScreen(
                        onNavigateToChat = { threadId -> navController.navigate("chat/$threadId") }
                    )
                }
                composable(Screen.AiAid.route) {
                    AiAidScreen(
                        onNavigateToModels = { navController.navigate("ai_models") },
                        onEscalateToSos = {
                            navController.navigate(Screen.Sos.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    )
                }

                composable(
                    route = "ai_models",
                    enterTransition = {
                        slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Left, animationSpec = tween(300))
                    },
                    popExitTransition = {
                        slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Right, animationSpec = tween(300))
                    }
                ) {
                    AiModelsScreen(
                        onNavigateBack = { navController.popBackStack() }
                    )
                }

                composable(
                    route = "chat/{threadId}",
                    arguments = listOf(navArgument("threadId") { type = NavType.StringType }),
                    enterTransition = {
                        slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Left, animationSpec = tween(300))
                    },
                    popExitTransition = {
                        slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Right, animationSpec = tween(300))
                    }
                ) {
                    ChatScreen(
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }
        }

        // Global Frosted Rescue / SOS Live Event Banner
        AnimatedVisibility(
            visible = activeBanner != null && currentDestination?.route != "onboarding",
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            activeBanner?.let { banner ->
                val (bannerColor, title, body, targetRoute) = when (banner) {
                    is RescueMeshEvent.IncomingSos -> listOf(
                        SosRed,
                        "SOS ALERT • ${banner.category}",
                        "From ${banner.senderName} — tap to open Rescue Dispatch",
                        Screen.Rescue.route
                    )
                    is RescueMeshEvent.IncomingCitizenHelp -> listOf(
                        RescueCyan,
                        "CITIZEN HELP • ${banner.senderName}",
                        banner.preview,
                        Screen.Rescue.route
                    )
                    is RescueMeshEvent.VerifiedRescueAck -> listOf(
                        Accent,
                        "RESCUE ACK VERIFIED",
                        "Confirmed by ${banner.responderName}",
                        Screen.Sos.route
                    )
                }
                val accent = bannerColor as Color
                EchoNetCard(
                    accentTint = accent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            navStateViewModel.dismissBanner()
                            navController.navigate(targetRoute as String) {
                                launchSingleTop = true
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title as String,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = accent
                            )
                            Text(
                                text = body as String,
                                style = MaterialTheme.typography.bodySmall,
                                color = Foreground,
                                maxLines = 2
                            )
                        }
                        IconButton(onClick = { navStateViewModel.dismissBanner() }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Dismiss alert", tint = MutedForeground)
                        }
                    }
                }
            }
        }
    }
}
