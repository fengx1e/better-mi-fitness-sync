package com.bettermifitness.sync.di

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.bettermifitness.sync.diagnostic.HealthDiagnosticStore
import com.bettermifitness.sync.diagnostic.IosHealthDiagnosticStore
import com.bettermifitness.sync.health.HealthWriter
import com.bettermifitness.sync.hub.HubLocalStore
import com.bettermifitness.sync.hub.IosHubLocalStore
import com.bettermifitness.sync.hub.IosSiteSyncBridge
import com.bettermifitness.sync.hub.SiteSyncBridge
import kotlinx.cinterop.ExperimentalForeignApi
import okio.Path.Companion.toPath
import org.koin.core.module.Module
import org.koin.dsl.module
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask

@OptIn(ExperimentalForeignApi::class)
actual fun platformModule(): Module = module {
    single<DataStore<Preferences>> {
        PreferenceDataStoreFactory.createWithPath(
            produceFile = {
                val directory = NSFileManager.defaultManager.URLForDirectory(
                    directory = NSDocumentDirectory,
                    inDomain = NSUserDomainMask,
                    appropriateForURL = null,
                    create = false,
                    error = null,
                )!!
                "${directory.path}/mi_fitness_prefs.preferences_pb".toPath()
            },
        )
    }
    single { HealthWriter() }
    single<HealthDiagnosticStore> { IosHealthDiagnosticStore() }
    single<HubLocalStore> { IosHubLocalStore() }
    single<SiteSyncBridge> { IosSiteSyncBridge() }
}
