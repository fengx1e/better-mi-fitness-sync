package com.bettermifitness.sync.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.bettermifitness.sync.diagnostic.AndroidHealthDiagnosticStore
import com.bettermifitness.sync.diagnostic.HealthDiagnosticStore
import com.bettermifitness.sync.health.HealthWriter
import com.bettermifitness.sync.hub.AndroidHubLocalStore
import com.bettermifitness.sync.hub.AndroidSiteSyncBridge
import com.bettermifitness.sync.hub.HubLocalStore
import com.bettermifitness.sync.hub.SiteSyncBridge
import okio.Path.Companion.toPath
import org.koin.core.module.Module
import org.koin.dsl.module

private lateinit var appContext: Context

/** Must be called before [initKoin] on Android. */
fun provideAndroidContext(context: Context) {
    appContext = context.applicationContext
}

/** Application context set by [provideAndroidContext]. */
fun androidAppContext(): Context = appContext

actual fun platformModule(): Module = module {
    single<DataStore<Preferences>> {
        PreferenceDataStoreFactory.createWithPath(
            produceFile = {
                appContext.filesDir
                    .resolve("mi_fitness_prefs.preferences_pb")
                    .absolutePath
                    .toPath()
            },
        )
    }
    single { HealthWriter(appContext) }
    single<HealthDiagnosticStore> { AndroidHealthDiagnosticStore(appContext) }
    single<HubLocalStore> { AndroidHubLocalStore(appContext) }
    single<SiteSyncBridge> { AndroidSiteSyncBridge(appContext) }
}
