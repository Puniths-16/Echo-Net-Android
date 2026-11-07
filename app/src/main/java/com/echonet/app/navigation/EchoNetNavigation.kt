package com.echonet.app.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.echonet.app.R
import com.echonet.app.ui.screens.ai.AiAidScreen
import com.echonet.app.ui.screens.ai.AiModelsScreen
import com.echonet.app.ui.screens.chat.ChatScreen
import com.echonet.app.ui.screens.messages.MessagesScreen
import com.echonet.app.ui.screens.network.NetworkScreen
import com.echonet.app.ui.screens.onboarding.OnboardingScreen
import com.echonet.app.ui.screens.sos.SosScreen
import com.echonet.app.ui.screens.status.StatusScreen
import com.echonet.app.ui.theme.*

sealed class Screen(val route: String, val stringId: Int, val iconOutline: ImageVector, val iconFilled: ImageVector) {
    object Status : Screen("status", R.string.tab_status, Icons.Outlined.Shield, Icons.Filled.Shield)
    object Messages : Screen("messages", R.string.tab_messages, Icons.Outlined.ChatBubbleOutline, Icons.Filled.ChatBubble)
    object Sos : Screen("sos", R.string.tab_sos, Icons.Outlined.Warning, Icons.Filled.Warning)
    object Network : Screen("network", R.string.tab_network, Icons.Outlined.Sensors, Icons.Filled.Sensors)
    object AiAid : Screen("ai", R.string.tab_ai, Icons.Outlined.Psychology, Icons.Filled.Psychology)
}

val bottomNavItems = listOf(
    Screen.Status,
    Screen.Messages,
    Screen.Sos,
    Screen.Network,
    Screen.AiAid
)

@Composable
fun EchoNetNavigation(
    startWithOnboarding: Boolean
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    val showBottomBar = currentDestination?.route in bottomNavItems.map { it.route }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .padding(bottom = 16.dp)
                ) {
                    androidx.compose.foundation.layout.Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .glassmorphism(androidx.compose.foundation.shape.RoundedCornerShape(32.dp))
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        bottomNavItems.forEach { screen ->
                            val isSelected = currentDestination?.hierarchy?.any { it.route == screen.route } == true
                            val selectedColor = if (screen == Screen.Sos) Crisis else Accent

                            androidx.compose.foundation.layout.Column(
                                modifier = Modifier
                                    .pressFeedback {
                                        navController.navigate(screen.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                    .padding(8.dp),
                                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = if (isSelected) screen.iconFilled else screen.iconOutline,
                                    contentDescription = stringResource(screen.stringId),
                                    tint = if (isSelected) selectedColor else MutedForeground
                                )
                                androidx.compose.foundation.layout.Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = stringResource(screen.stringId),
                                    color = if (isSelected) selectedColor else MutedForeground,
                                    style = MaterialTheme.typography.labelSmall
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
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        ) {
            // Onboarding
            composable("onboarding") {
                OnboardingScreen(
                    onComplete = {
                        navController.navigate(Screen.Status.route) {
                            popUpTo("onboarding") { inclusive = true }
                        }
                    }
                )
            }

            // Main tabs
            composable(Screen.Status.route) { StatusScreen() }
            composable(Screen.Messages.route) { MessagesScreen(navController) }
            composable(Screen.Sos.route) { SosScreen() }
            composable(Screen.Network.route) { NetworkScreen() }
            composable(Screen.AiAid.route) {
                AiAidScreen(
                    onNavigateToModels = { navController.navigate("ai_models") }
                )
            }

            // AI Models manager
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

            // Chat detail
            composable(
                route = "chat/{threadId}",
                arguments = listOf(navArgument("threadId") { type = NavType.StringType }),
                enterTransition = {
                    slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Left, animationSpec = tween(300))
                },
                popExitTransition = {
                    slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Right, animationSpec = tween(300))
                }
            ) { backStackEntry ->
                ChatScreen(
                    onNavigateBack = { navController.popBackStack() }
                )
            }
        }
    }
}
