package com.bettermifitness.sync.sync

import com.bettermifitness.sync.i18n.L10n
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SyncOutcomeLabelsTest {

    @Test
    fun titles_forKnownStatuses() {
        assertEquals(L10n.text(L10n.outcomeUpToDate), SyncOutcomeLabels.title(SyncOutcome.STATUS_SUCCESS))
        assertEquals(L10n.text(L10n.outcomeAlmostDone), SyncOutcomeLabels.title(SyncOutcome.STATUS_PARTIAL_SUCCESS))
        assertEquals(L10n.text(L10n.outcomePleaseSignIn), SyncOutcomeLabels.title(SyncOutcome.STATUS_NOT_LOGGED_IN))
        assertEquals(L10n.text(L10n.outcomeNotSynced), SyncOutcomeLabels.title(null))
    }

    @Test
    fun detail_prefersMessage() {
        assertEquals(
            "3 ok, 1 failed",
            SyncOutcomeLabels.detail(SyncOutcome.STATUS_PARTIAL_SUCCESS, "3 ok, 1 failed"),
        )
        assertEquals(
            L10n.text(L10n.outcomeFailedDetail),
            SyncOutcomeLabels.detail(SyncOutcome.STATUS_FAILED, null),
        )
        assertEquals(
            L10n.text(L10n.outcomeSuccessDetail),
            SyncOutcomeLabels.detail(SyncOutcome.STATUS_SUCCESS, null),
        )
    }

    @Test
    fun severityFlags() {
        assertTrue(SyncOutcomeLabels.isError(SyncOutcome.STATUS_FAILED))
        assertTrue(SyncOutcomeLabels.isWarning(SyncOutcome.STATUS_PARTIAL_SUCCESS))
        // Skipped is neutral: a no-op run must never render as a partial sync.
        assertFalse(SyncOutcomeLabels.isWarning(SyncOutcome.STATUS_SKIPPED))
        assertFalse(SyncOutcomeLabels.isError(SyncOutcome.STATUS_SUCCESS))
    }
}
