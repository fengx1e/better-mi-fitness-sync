package com.bettermifitness.sync.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.bettermifitness.sync.data.MiSessionManager
import com.bettermifitness.sync.data.preferences.TokenStore
import com.bettermifitness.sync.ui.components.GlassDockItem
import com.bettermifitness.sync.ui.components.LiquidGlassBackdrop
import com.bettermifitness.sync.ui.components.LiquidGlassDock
import com.bettermifitness.sync.ui.dashboard.HealthDashboardScreen
import com.bettermifitness.sync.ui.dashboard.HealthDashboardViewModel
import com.bettermifitness.sync.ui.dashboard.HealthDetailScreen
import com.bettermifitness.sync.ui.debug.DebugScreen
import com.bettermifitness.sync.ui.home.HomeViewModel
import com.bettermifitness.sync.ui.hub.SiteHubScreen
import com.bettermifitness.sync.ui.hub.SiteHubViewModel
import com.bettermifitness.sync.ui.hub.SyncHubTabScreen
import com.bettermifitness.sync.ui.icons.AppIcons
import com.bettermifitness.sync.ui.login.LoginScreen
import com.bettermifitness.sync.ui.settings.SettingsScreen
import com.bettermifitness.sync.ui.settings.SettingsViewModel
import com.bettermifitness.sync.ui.sync.SyncScreen
import com.bettermifitness.sync.ui.viewer.HealthDataViewerScreen
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.compose.viewmodel.sharedKoinViewModel
import org.koin.core.parameter.parametersOf

private object Routes {
    const val HOME = "home"
    const val RENEW = "renew"
    const val SETTINGS = "settings"
    const val SYNC = "sync"
    const val HEALTH_DATA = "health_data"
    const val DEBUG = "debug"
    const val DEBUG_WITH_DATE = "debug/{date}"
    const val SITE_HUB = "site_hub"
    const val DETAIL = "detail/{section}"
    const val DETAIL_ITEM = "detail/{section}/{itemId}"
}

private object MainTabs {
    const val OVERVIEW = "overview"
    const val SYNC = "sync_hub"
    const val PROFILE = "profile"
}

// Login is not in NavHost, so Back from Home cannot pop to Login.
// Only logout sets LoggedOut.
private enum class AuthBootstrap {
    Loading,
    LoggedOut,
    LoggedIn,
}

@Composable
fun NavGraph() {
    val tokenStore = koinInject<TokenStore>()
    val sessionManager = koinInject<MiSessionManager>()
    val lifecycleOwner = LocalLifecycleOwner.current

    var auth by remember {
        mutableStateOf(
            if (sessionManager.isActive) AuthBootstrap.LoggedIn else AuthBootstrap.Loading,
        )
    }

    // Cold start: load saved credentials once.
    LaunchedEffect(Unit) {
        if (auth == AuthBootstrap.LoggedIn && sessionManager.isActive) return@LaunchedEffect
        auth = restoreAuth(sessionManager, tokenStore)
    }

    // Coming back to the app: keep LoggedIn if session is still active.
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (sessionManager.isActive) {
                if (auth != AuthBootstrap.LoggedIn) auth = AuthBootstrap.LoggedIn
                return@repeatOnLifecycle
            }
            if (auth == AuthBootstrap.LoggedIn) {
                auth = restoreAuth(sessionManager, tokenStore)
            }
        }
    }

    when (auth) {
        AuthBootstrap.Loading -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        }

        AuthBootstrap.LoggedOut -> {
            LoginScreen(
                onLoginSuccess = { auth = AuthBootstrap.LoggedIn },
            )
        }

        AuthBootstrap.LoggedIn -> {
            val navController = rememberNavController()
            NavHost(
                navController = navController,
                startDestination = Routes.HOME,
            ) {
                composable(Routes.HOME) { entry ->
                    MainLiquidGlassShell(
                        entry = entry,
                        navController = navController,
                        onOpenSync = { navController.navigate(Routes.SYNC) },
                        onOpenSiteHub = { navController.navigate(Routes.SITE_HUB) },
                        onOpenHealthData = { navController.navigate(Routes.HEALTH_DATA) },
                        onOpenDebug = { navController.navigate(Routes.DEBUG) },
                        onOpenDetail = { section, itemId ->
                            if (itemId.isNullOrBlank()) {
                                navController.navigate("detail/$section")
                            } else {
                                navController.navigate("detail/$section/$itemId")
                            }
                        },
                        onLogout = { auth = AuthBootstrap.LoggedOut },
                    )
                }
                composable(Routes.RENEW) { entry ->
                    val dashboard: HealthDashboardViewModel = entry.sharedKoinViewModel(navController)
                    LoginScreen(
                        viewModel = koinViewModel(viewModelStoreOwner = entry) { parametersOf(true) },
                        onCancelRenewal = { navController.popBackStack() },
                        onLoginSuccess = {
                            dashboard.onLoginRestored()
                            navController.popBackStack()
                        },
                    )
                }
                composable(Routes.SETTINGS) { entry ->
                    SettingsScreen(
                        viewModel = entry.sharedKoinViewModel(navController),
                        onBack = { navController.popBackStack() },
                        onLogout = { auth = AuthBootstrap.LoggedOut },
                        showBackButton = true,
                        onOpenDebug = { navController.navigate(Routes.DEBUG) },
                        onOpenHealthData = { navController.navigate(Routes.HEALTH_DATA) },
                    )
                }
                composable(Routes.SYNC) { entry ->
                    SyncScreen(
                        viewModel = entry.sharedKoinViewModel(navController),
                        onBack = { navController.popBackStack() },
                    )
                }
                composable(Routes.HEALTH_DATA) { entry ->
                    HealthDataViewerScreen(
                        viewModel = entry.sharedKoinViewModel(navController),
                        onBack = { navController.popBackStack() },
                        onOpenDebug = { date -> navController.navigate("debug/$date") },
                    )
                }
                composable(Routes.DEBUG) { entry ->
                    DebugScreen(
                        viewModel = entry.sharedKoinViewModel(navController),
                        initialDate = null,
                        onBack = { navController.popBackStack() },
                    )
                }
                composable(Routes.DEBUG_WITH_DATE) { entry ->
                    val dateArg = entry.arguments?.getString("date")
                    DebugScreen(
                        viewModel = entry.sharedKoinViewModel(navController),
                        initialDate = dateArg,
                        onBack = { navController.popBackStack() },
                    )
                }
                composable(Routes.SITE_HUB) { entry ->
                    SiteHubScreen(
                        viewModel = entry.sharedKoinViewModel(navController),
                        onBack = { navController.popBackStack() },
                    )
                }
                composable(Routes.DETAIL) { entry ->
                    val section = entry.arguments?.getString("section").orEmpty()
                    HealthDetailScreen(
                        section = section,
                        itemId = null,
                        viewModel = entry.sharedKoinViewModel(navController),
                        onBack = { navController.popBackStack() },
                    )
                }
                composable(Routes.DETAIL_ITEM) { entry ->
                    val section = entry.arguments?.getString("section").orEmpty()
                    val itemId = entry.arguments?.getString("itemId")
                    HealthDetailScreen(
                        section = section,
                        itemId = itemId,
                        viewModel = entry.sharedKoinViewModel(navController),
                        onBack = { navController.popBackStack() },
                    )
                }
            }
        }
    }
}

@Composable
private fun MainLiquidGlassShell(
    entry: NavBackStackEntry,
    navController: NavHostController,
    onOpenSync: () -> Unit,
    onOpenSiteHub: () -> Unit,
    onOpenHealthData: () -> Unit,
    onOpenDebug: () -> Unit,
    onOpenDetail: (String, String?) -> Unit,
    onLogout: () -> Unit,
) {
    val homeViewModel: HomeViewModel = entry.sharedKoinViewModel(navController)
    val dashboardViewModel: HealthDashboardViewModel = entry.sharedKoinViewModel(navController)
    val siteHubViewModel: SiteHubViewModel = entry.sharedKoinViewModel(navController)
    val settingsViewModel: SettingsViewModel = entry.sharedKoinViewModel(navController)

    val homeState by homeViewModel.uiState.collectAsState()
    val needsReLogin by koinInject<MiSessionManager>().needsReLogin.collectAsState()
    val onReLogin: (() -> Unit)? = if (needsReLogin) {
        { navController.navigate(Routes.RENEW) { launchSingleTop = true } }
    } else null
    var selectedTab by rememberSaveable { mutableStateOf(MainTabs.OVERVIEW) }

    LaunchedEffect(Unit) {
        homeViewModel.loadProfile()
        homeViewModel.refreshHealthReadiness()
    }
    LaunchedEffect(homeState.loggedOut) {
        if (homeState.loggedOut) {
            homeViewModel.consumeLoggedOut()
            onLogout()
        }
    }

    val dockItems = remember {
        listOf(
            GlassDockItem(id = MainTabs.OVERVIEW, label = "概览", icon = AppIcons.MonitorHeart),
            GlassDockItem(id = MainTabs.SYNC, label = "同步", icon = AppIcons.Sync),
            GlassDockItem(id = MainTabs.PROFILE, label = "我的", icon = AppIcons.Settings),
        )
    }
    val dockBottomPadding = PaddingValues(bottom = 12.dp)
    val tabs = rememberSaveableStateHolder()

    LiquidGlassBackdrop {
        Column(
            modifier = Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Measure the dock with its actual font scale and system insets, outside the scroll area.
            Box(Modifier.weight(1f).widthIn(max = 680.dp).fillMaxWidth()) {
                tabs.SaveableStateProvider(selectedTab) {
                    when (selectedTab) {
                        MainTabs.OVERVIEW -> HealthDashboardScreen(
                            viewModel = dashboardViewModel,
                            onReLogin = onReLogin,
                            bottomPadding = dockBottomPadding,
                            onOpenSiteHub = onOpenSiteHub,
                            onOpenDetailedCompare = onOpenHealthData,
                            onOpenDetail = onOpenDetail,
                        )

                        MainTabs.SYNC -> SyncHubTabScreen(
                            homeViewModel = homeViewModel,
                            onReLogin = onReLogin,
                            siteHubViewModel = siteHubViewModel,
                            bottomPadding = dockBottomPadding,
                            onOpenAdvancedSync = onOpenSync,
                            onOpenSiteHubConfig = onOpenSiteHub,
                            onOpenHealthCompare = onOpenHealthData,
                        )

                        MainTabs.PROFILE -> SettingsScreen(
                            viewModel = settingsViewModel,
                            onBack = {},
                            onLogout = onLogout,
                            showBackButton = false,
                            bottomPadding = dockBottomPadding,
                            profileName = homeState.profile?.result?.name,
                            onReLogin = onReLogin,
                            onOpenDebug = onOpenDebug,
                            onOpenHealthData = onOpenHealthData,
                        )
                    }
                }
            }
            LiquidGlassDock(
                items = dockItems,
                selectedId = selectedTab,
                onSelect = { selectedTab = it },
                modifier = Modifier.widthIn(max = 680.dp),
            )
        }
    }
}

private suspend fun restoreAuth(
    sessionManager: MiSessionManager,
    tokenStore: TokenStore,
): AuthBootstrap {
    if (sessionManager.isActive) return AuthBootstrap.LoggedIn

    val credentials = tokenStore.loadCredentials()
    return if (credentials != null &&
        credentials.serviceToken.isNotBlank() &&
        credentials.userId.isNotBlank() &&
        credentials.ssecurity.isNotBlank()
    ) {
        sessionManager.activate(credentials)
        AuthBootstrap.LoggedIn
    } else {
        AuthBootstrap.LoggedOut
    }
}
