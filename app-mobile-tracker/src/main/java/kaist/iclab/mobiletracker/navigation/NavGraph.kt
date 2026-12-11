package kaist.iclab.mobiletracker.navigation

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.integerResource
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import kaist.iclab.mobiletracker.R
import kaist.iclab.mobiletracker.ui.components.ComingSoonScreen
import kaist.iclab.mobiletracker.ui.components.ServerUnreachableDialog
import kaist.iclab.mobiletracker.ui.screens.data.DataScreen
import kaist.iclab.mobiletracker.ui.screens.home.HomeScreen
import kaist.iclab.mobiletracker.ui.screens.login.ChangePasswordScreen
import kaist.iclab.mobiletracker.ui.screens.login.LoginScreen
import kaist.iclab.mobiletracker.ui.screens.onboarding.OnboardingScreen
import kaist.iclab.mobiletracker.ui.screens.sensor.SensorDetailScreen
import kaist.iclab.mobiletracker.ui.screens.settings.SettingsScreen
import kaist.iclab.mobiletracker.ui.screens.settings.about.AboutSettingsScreen
import kaist.iclab.mobiletracker.ui.screens.settings.account.AccountSettingsScreen
import kaist.iclab.mobiletracker.ui.screens.settings.account.CampaignSettings.CampaignSettingsScreen
import kaist.iclab.mobiletracker.ui.screens.settings.language.LanguageScreen
import kaist.iclab.mobiletracker.ui.screens.settings.permission.PermissionSettingsScreen
import kaist.iclab.mobiletracker.ui.screens.settings.sensor.PhoneSensorConfigSettingsScreen
import kaist.iclab.mobiletracker.ui.screens.settings.server.ServerConnectionScreen
import kaist.iclab.mobiletracker.ui.screens.settings.sync.ServerSyncSettingsScreen
import kaist.iclab.mobiletracker.utils.AppToast
import kaist.iclab.mobiletracker.viewmodels.auth.AuthUiEvent
import kaist.iclab.mobiletracker.viewmodels.auth.AuthViewModel
import kaist.iclab.mobiletracker.viewmodels.data.SensorDetailViewModel
import kaist.iclab.tracker.permission.AndroidPermissionManager

/**
 * Navigation graph for the app.
 */
@Composable
fun NavGraph(
    navController: NavHostController,
    authViewModel: AuthViewModel,
    startDestination: String = Screen.Login.route,
    permissionManager: AndroidPermissionManager
) {
    val userState by authViewModel.userState.collectAsState()
    val userProfile by authViewModel.userProfile.collectAsState()
    val serverUnreachable by authViewModel.serverUnreachable.collectAsState()
    val needsPasswordReset by authViewModel.needsPasswordReset.collectAsState()
    val context = LocalContext.current
    val activity = context as? Activity

    // Track previous error message to prevent duplicate toasts
    var previousErrorMessage by remember { mutableStateOf(userState.message) }

    // Show toast when authentication error occurs via UserState
    LaunchedEffect(userState.message) {
        val currentMessage = userState.message
        // Only show toast if there's a new error message and user is not logged in
        if (currentMessage != null &&
            currentMessage != previousErrorMessage &&
            !userState.isLoggedIn
        ) {
            AppToast.show(context, currentMessage, AppToast.Duration.LONG)
        }
        previousErrorMessage = currentMessage
    }

    // Collect UI events from AuthViewModel (profile errors, etc.)
    LaunchedEffect(Unit) {
        authViewModel.uiEvent.collect { event ->
            when (event) {
                is AuthUiEvent.ShowError -> {
                    AppToast.show(context, event.messageResId, AppToast.Duration.LONG)
                }
            }
        }
    }

    serverUnreachable?.let { state ->
        ServerUnreachableDialog(
            hasCachedConfig = state.hasCachedConfig,
            onRetry = authViewModel::retryConnection,
            onExit = { activity?.finishAffinity() },
            onContinueOffline = authViewModel::continueOffline
        )
    }

    val animationDuration =
        integerResource(android.R.integer.config_mediumAnimTime).takeIf { it > 0 } ?: 400

    // Handle language change by recreating activity
    val onLanguageChanged: () -> Unit = {
        activity?.recreate()
    }

    // Navigate based on authentication state and profile
    LaunchedEffect(userState.isLoggedIn, userProfile, needsPasswordReset) {
        val currentRoute = navController.currentDestination?.route

        if (userState.isLoggedIn) {
            // Wait for profile to be loaded before deciding navigation
            val profile = userProfile ?: return@LaunchedEffect

            // An initial password has to be replaced before anything else, wherever the user is.
            if (needsPasswordReset) {
                if (currentRoute != Screen.ChangePassword.route) {
                    navController.navigate(Screen.ChangePassword.route) {
                        popUpTo(0) { inclusive = true }
                    }
                }
                return@LaunchedEffect
            }

            // Check if user needs onboarding (show when HAS NO campaign)
            val needsOnboarding = profile.campaignId == null

            // Joining a campaign sets the profile's campaign midway through onboarding; the
            // onboarding screen leaves for Home itself once its permission and sync steps are done.
            when (currentRoute) {
                // Just signed in, or just replaced the initial password
                Screen.Login.route, Screen.ChangePassword.route -> {
                    val target = if (needsOnboarding) Screen.Onboarding else Screen.Home
                    navController.navigate(target.route) {
                        popUpTo(0) { inclusive = true }
                    }
                }
            }
        } else {
            // Navigate to Login when user logs out
            if (currentRoute != Screen.Login.route) {
                navController.navigate(Screen.Login.route) {
                    popUpTo(0) { inclusive = true }
                }
            }
        }
    }


    NavHost(
        navController = navController,
        startDestination = startDestination,
        // Use system default slide transitions with system animation duration
        // Respects user's animation speed settings (Developer Options > Animation duration scale)
        enterTransition = {
            slideInHorizontally(
                initialOffsetX = { it },
                animationSpec = tween(animationDuration)
            ) + fadeIn(animationSpec = tween(animationDuration))
        },
        exitTransition = {
            slideOutHorizontally(
                targetOffsetX = { -it },
                animationSpec = tween(animationDuration)
            ) + fadeOut(animationSpec = tween(animationDuration))
        },
        popEnterTransition = {
            slideInHorizontally(
                initialOffsetX = { -it },
                animationSpec = tween(animationDuration)
            ) + fadeIn(animationSpec = tween(animationDuration))
        },
        popExitTransition = {
            slideOutHorizontally(
                targetOffsetX = { it },
                animationSpec = tween(animationDuration)
            ) + fadeOut(animationSpec = tween(animationDuration))
        }
    ) {
        composable(route = Screen.Login.route) {
            LoginScreen(
                onNavigateToLanguage = {
                    navController.navigate(Screen.Language.route)
                },
                onNavigateToServerConnection = {
                    navController.navigate(Screen.ServerConnection.route)
                },
                onSignInWithEmail = { email, password ->
                    authViewModel.loginWithEmail(email, password)
                },
                errorMessage = userState.message
            )
        }

        composable(route = Screen.ChangePassword.route) {
            BackHandler {
                activity?.finish()
            }
            val passwordChangeError by authViewModel.passwordChangeError.collectAsState()
            ChangePasswordScreen(
                onChangePassword = authViewModel::changePassword,
                onLogout = authViewModel::logout,
                errorMessage = passwordChangeError,
                onClearError = authViewModel::clearPasswordChangeError
            )
        }

        composable(route = Screen.Onboarding.route) {
            OnboardingScreen(
                onOnboardingComplete = {
                    navController.navigate(Screen.Home.route) {
                        popUpTo(Screen.Onboarding.route) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onLogout = {
                    authViewModel.logout()
                }
            )
        }

        // Main tabs - each has BackHandler to close app when back is pressed
        composable(route = Screen.Home.route) {
            BackHandler {
                activity?.finish()
            }
            HomeScreen()
        }

        composable(route = Screen.Data.route) {
            BackHandler {
                activity?.finish()
            }
            DataScreen(navController = navController)
        }

        composable(route = Screen.Sync.route) {
            BackHandler {
                activity?.finish()
            }
            ComingSoonScreen(title = stringResource(R.string.nav_sync))
        }

        composable(route = Screen.Devices.route) {
            BackHandler {
                activity?.finish()
            }
            ComingSoonScreen(title = stringResource(R.string.nav_devices))
        }

        composable(route = Screen.Setting.route) {
            BackHandler {
                activity?.finish()
            }
            SettingsScreen(navController = navController)
        }

        // Settings sub-screens
        composable(route = Screen.PhoneSensor.route) {
            PhoneSensorConfigSettingsScreen(navController = navController)
        }

        composable(route = Screen.Language.route) {
            LanguageScreen(
                navController = navController,
                onLanguageChanged = onLanguageChanged
            )
        }

        composable(route = Screen.Account.route) {
            AccountSettingsScreen(
                navController = navController,
                authViewModel = authViewModel
            )
        }

        composable(route = Screen.Campaign.route) {
            CampaignSettingsScreen(navController = navController)
        }

        composable(route = Screen.Permission.route) {
            PermissionSettingsScreen(
                navController = navController,
                permissionManager = permissionManager
            )
        }

        composable(route = Screen.ServerSync.route) {
            ServerSyncSettingsScreen(navController = navController)
        }

        composable(route = Screen.ServerConnection.route) {
            ServerConnectionScreen(navController = navController)
        }


        composable(route = Screen.About.route) {
            AboutSettingsScreen(navController = navController)
        }

        composable(
            route = Screen.SensorDetail.route,
            arguments = listOf(
                androidx.navigation.navArgument("sensorId") {
                    type = androidx.navigation.NavType.StringType
                }
            )
        ) { backStackEntry ->
            val sensorId = backStackEntry.arguments?.getString("sensorId") ?: ""
            val viewModel: SensorDetailViewModel = org.koin.androidx.compose.koinViewModel(
                parameters = { org.koin.core.parameter.parametersOf(sensorId) }
            )
            SensorDetailScreen(
                viewModel = viewModel,
                onNavigateBack = { navController.popBackStack() }
            )
        }
    }
}
