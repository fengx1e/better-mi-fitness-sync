package com.bettermifitness.sync.di

import com.bettermifitness.sync.data.MiRegionDiscovery
import com.bettermifitness.sync.data.MiSessionManager
import com.bettermifitness.sync.data.preferences.CredentialsPort
import com.bettermifitness.sync.data.preferences.CredentialsStore
import com.bettermifitness.sync.data.preferences.SyncPreferences
import com.bettermifitness.sync.data.preferences.SyncPreferencesPort
import com.bettermifitness.sync.data.preferences.SyncSessionPort
import com.bettermifitness.sync.data.preferences.TokenStore
import com.bettermifitness.sync.data.repository.HealthRepository
import com.bettermifitness.sync.data.repository.HealthSyncRunner
import com.bettermifitness.sync.diagnostic.DiagnosticHistoryStore
import com.bettermifitness.sync.diagnostic.DiagnosticInspector
import com.bettermifitness.sync.diagnostic.HealthDiagnosticStore
import com.bettermifitness.sync.health.HealthAvailability
import com.bettermifitness.sync.health.HealthPermissionRequester
import com.bettermifitness.sync.health.HealthSampleWriter
import com.bettermifitness.sync.health.HealthStore
import com.bettermifitness.sync.health.HealthWriter
import com.bettermifitness.sync.hub.HubAggregator
import com.bettermifitness.sync.hub.HubLocalStore
import com.bettermifitness.sync.hub.SiteSyncBridge
import com.bettermifitness.sync.sync.SyncCoordinator
import com.bettermifitness.sync.ui.dashboard.HealthDashboardViewModel
import com.bettermifitness.sync.ui.debug.DebugViewModel
import com.bettermifitness.sync.ui.home.HomeViewModel
import com.bettermifitness.sync.ui.hub.SiteHubViewModel
import com.bettermifitness.sync.ui.login.LoginViewModel
import com.bettermifitness.sync.ui.settings.SettingsViewModel
import com.bettermifitness.sync.ui.sync.SyncViewModel
import com.bettermifitness.sync.ui.viewer.HealthDataViewerViewModel
import com.mifitness.miclient.auth.MiAuth
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

/**
 * Shared Koin graph for Android and iOS.
 * Platform-only factories (DataStore path, HealthWriter instance) live in [platformModule].
 */
fun commonAppModule(): Module = module {
    single { CredentialsStore(get()) }
    single<CredentialsPort> { get<CredentialsStore>() }
    single { SyncPreferences(get()) }
    single<SyncPreferencesPort> { get<SyncPreferences>() }
    single { TokenStore(get(), get(), get()) }

    single { MiAuth() }
    single { MiSessionManager(credentialsStore = get(), miAuth = get()) }
    single<SyncSessionPort> { get<MiSessionManager>() }
    single { MiRegionDiscovery() }

    // Platform module registers HealthWriter; bind ISP ports to the same instance.
    single<HealthStore> { get<HealthWriter>() }
    single<HealthSampleWriter> { get<HealthWriter>() }
    single<com.bettermifitness.sync.health.HealthWeightReader> { get<HealthWriter>() }
    single<HealthAvailability> { get<HealthWriter>() }
    single<HealthPermissionRequester> { get<HealthWriter>() }

    single { DiagnosticHistoryStore() }
    single { HubAggregator(get<HubLocalStore>(), get<SiteSyncBridge>()) }
    single { HealthRepository(get(), get<HealthStore>(), get<DiagnosticHistoryStore>(), get<HubAggregator>()) }
    single<HealthSyncRunner> { get<HealthRepository>() }
    single {
        DiagnosticInspector(
            session = get(),
            diagnosticStore = get<HealthDiagnosticStore>(),
            historyStore = get(),
        )
    }
    single {
        SyncCoordinator(
            session = get<SyncSessionPort>(),
            credentials = get<CredentialsPort>(),
            syncPreferences = get<SyncPreferencesPort>(),
            healthAvailability = get<HealthAvailability>(),
            healthPermissions = get<HealthPermissionRequester>(),
            repository = get<HealthSyncRunner>(),
        )
    }

    factory { params ->
        LoginViewModel(
            miAuth = get(),
            sessionManager = get(),
            credentialsStore = get(),
            regionDiscovery = get(),
            renewing = params.getOrNull<Boolean>() ?: false,
        )
    }
    viewModelOf(::HomeViewModel)
    viewModelOf(::HealthDashboardViewModel)
    viewModelOf(::SyncViewModel)
    viewModelOf(::SettingsViewModel)
    viewModelOf(::HealthDataViewerViewModel)
    viewModelOf(::DebugViewModel)
    viewModelOf(::SiteHubViewModel)
}
