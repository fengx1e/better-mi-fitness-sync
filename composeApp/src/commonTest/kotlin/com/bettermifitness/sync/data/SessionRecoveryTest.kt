package com.bettermifitness.sync.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.bettermifitness.sync.data.preferences.CredentialsStore
import com.mifitness.miclient.auth.MiAuthException
import com.mifitness.miclient.auth.MiCredentials
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest

class SessionRecoveryTest {
    private val data = object : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    }
    private val store = CredentialsStore(data)
    private val old = MiCredentials("fixture", "session", "old", "expired", "lab", "cn")
    private val fresh = old.copy(serviceToken = "fresh", passToken = "rotated")

    @Test
    fun confirmedExpiryPreservesSettingsUntilSameUserRenews() = runTest {
        val auto = stringPreferencesKey("auto_sync")
        val days = intPreferencesKey("sync_range_days")
        val metrics = stringSetPreferencesKey("enabled_metrics")
        data.edit {
            it[auto] = "true"
            it[days] = 30
            it[metrics] = setOf("heart_rate", "sleep")
        }
        store.saveCredentials(old)
        val session = MiSessionManager(store) { _, _ ->
            throw MiAuthException("rejected", MiAuthException.Kind.InvalidCredential, businessCode = 70016)
        }
        try {
            assertTrue(session.ensureActive())
            assertFalse(session.needsReLogin.value)
            val before = data.data.value
            assertIs<SessionRefreshResult.NeedsReLogin>(session.refreshSessionDetailed())
            assertTrue(session.needsReLogin.value)
            assertTrue(session.isActive)
            assertEquals(before, data.data.value)
            assertFalse(session.renewLogin(fresh.copy(userId = "other", deviceId = "other-device")))
            assertEquals(before, data.data.value)
            assertTrue(session.needsReLogin.value)
            assertTrue(session.renewLogin(fresh))
            assertFalse(session.needsReLogin.value)
            assertEquals(fresh, store.loadCredentials())
            assertEquals("true", data.data.value[auto])
            assertEquals(30, data.data.value[days])
            assertEquals(setOf("heart_rate", "sleep"), data.data.value[metrics])
        } finally {
            session.clear()
        }
    }

    @Test
    fun transientAndVerificationFailuresDoNotForceLogin() = runTest {
        store.saveCredentials(old)
        for (kind in listOf(MiAuthException.Kind.Generic, MiAuthException.Kind.StsFailed, MiAuthException.Kind.NeedsVerification)) {
            val session = MiSessionManager(store) { _, _ -> throw MiAuthException("test", kind) }
            try {
                assertTrue(session.ensureActive())
                assertFalse(session.refreshSessionDetailed().isSuccess)
                assertFalse(session.needsReLogin.value)
                assertEquals(old, store.loadCredentials())
            } finally {
                session.clear()
            }
        }
    }

    @Test
    fun expiredLegacySessionAndLogout() = runTest {
        store.saveCredentials(old.copy(passToken = ""))
        val session = MiSessionManager(store) { _, _ -> error("No network needed") }
        assertTrue(session.ensureActive())
        assertIs<SessionRefreshResult.NeedsReLogin>(session.refreshSessionDetailed())
        assertTrue(session.needsReLogin.value)
        store.clearCredentials()
        session.clear()
        assertFalse(session.needsReLogin.value)
        assertFalse(session.renewLogin(fresh))
        assertFalse(store.renewCredentials(fresh))
        assertNull(store.loadCredentials())
    }

    @Test
    fun invalidReplacementCannotDamageTheStoredAccount() = runTest {
        store.saveCredentials(old)
        for (invalid in listOf(fresh.copy(serviceToken = ""), fresh.copy(ssecurity = ""),
            fresh.copy(userId = ""), fresh.copy(deviceId = ""), fresh.copy(passToken = ""))) {
            assertFalse(store.renewCredentials(invalid))
            assertEquals(old, store.loadCredentials())
        }
    }

    @Test
    fun successfulBackgroundRefreshAfterLogoutCannotRestoreAnAccount() = runTest {
        store.saveCredentials(old)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val session = MiSessionManager(store) { _, _ ->
            started.complete(Unit)
            release.await()
            fresh
        }
        assertTrue(session.ensureActive())
        val refresh = async { session.refreshSessionDetailed() }
        started.await()
        store.clearCredentials()
        session.clear()
        release.complete(Unit)
        assertFalse(refresh.await().isSuccess)
        assertFalse(session.isActive)
        assertFalse(session.needsReLogin.value)
        assertNull(store.loadCredentials())
    }

    @Test
    fun backgroundRotationStillSucceedsForTheOriginalAccount() = runTest {
        store.saveCredentials(old)
        val session = MiSessionManager(store) { _, rotated ->
            rotated(fresh.passToken)
            fresh
        }
        try {
            assertTrue(session.ensureActive())
            assertTrue(session.refreshSessionDetailed().isSuccess)
            assertFalse(session.needsReLogin.value)
            assertEquals(fresh, store.loadCredentials())
        } finally {
            session.clear()
        }
    }

    @Test
    fun delayedRefreshCannotOverrideRenewal() = runTest {
        store.saveCredentials(old)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val session = MiSessionManager(store) { _, _ ->
            started.complete(Unit)
            release.await()
            throw MiAuthException("expired", MiAuthException.Kind.InvalidCredential)
        }
        try {
            assertTrue(session.ensureActive())
            val refresh = async { session.refreshSessionDetailed() }
            started.await()
            val renewal = async { session.renewLogin(fresh) }
            release.complete(Unit)
            assertIs<SessionRefreshResult.NeedsReLogin>(refresh.await())
            assertTrue(renewal.await())
            assertFalse(session.needsReLogin.value)
            assertEquals(fresh, store.loadCredentials())
        } finally {
            session.clear()
        }
    }
}
