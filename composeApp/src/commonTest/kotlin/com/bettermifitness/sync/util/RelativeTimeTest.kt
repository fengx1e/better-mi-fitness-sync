package com.bettermifitness.sync.util

import com.bettermifitness.sync.i18n.L10n
import kotlin.test.Test
import kotlin.test.assertEquals

class RelativeTimeTest {

    @Test
    fun format_nullIsNever() {
        assertEquals(L10n.text(L10n.homeNever), RelativeTime.format(null))
        assertEquals("—", RelativeTime.format(null, neverLabel = "—"))
    }

    @Test
    fun format_emptyIsNever() {
        assertEquals(L10n.text(L10n.homeNever), RelativeTime.format(""))
    }

    @Test
    fun format_invalidIsUnknown() {
        assertEquals(L10n.text(L10n.timeUnknown), RelativeTime.format("not-an-instant"))
    }
}
