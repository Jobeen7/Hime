// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.clipboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F13d 剪贴板建议超时：单位为秒（源码为准），默认 3 秒，0 = 不显示，负数 = 永不超时。 */
class ClipboardSuggestionTimeoutTest {

    @Test
    fun defaultsAreSecondsNotMinutes() {
        assertEquals(3, ClipboardSuggestionTimeout.DEFAULT_TIMEOUT_SECONDS)
        assertEquals(0, ClipboardSuggestionTimeout.MIN_TIMEOUT_SECONDS)
        assertEquals(300, ClipboardSuggestionTimeout.MAX_TIMEOUT_SECONDS)
        assertEquals(5000L, ClipboardSuggestionTimeout.timeoutMillis(5))
    }

    @Test
    fun neverTimeoutSentinelIsMinusOne() {
        assertEquals(-1, ClipboardSuggestionTimeout.NEVER_TIMEOUT_SECONDS)
    }

    @Test
    fun keepsNegativeSentinelForNeverTimeout() {
        assertEquals(-1000L, ClipboardSuggestionTimeout.timeoutMillis(-1))
    }

    @Test
    fun zeroDisablesSuggestionsIncludingFutureTimestamps() {
        assertFalse(ClipboardSuggestionTimeout.isSuggestionFresh(1000L, 1000L, 0))
        assertFalse(ClipboardSuggestionTimeout.isSuggestionFresh(2000L, 1000L, 0))
    }

    @Test
    fun restoresOnlyUnexpiredSuggestionsForPositiveTimeout() {
        assertTrue(ClipboardSuggestionTimeout.isSuggestionFresh(1000L, 3999L, 3))
        assertFalse(ClipboardSuggestionTimeout.isSuggestionFresh(1000L, 4000L, 3))
        assertFalse(ClipboardSuggestionTimeout.isSuggestionFresh(1000L, 5000L, 3))
    }

    @Test
    fun negativeTimeoutRestoresSuggestionsRegardlessOfAge() {
        assertTrue(ClipboardSuggestionTimeout.isSuggestionFresh(1000L, Long.MAX_VALUE, -1))
    }

    @Test
    fun remainingMillisCountsDownToZero() {
        assertEquals(2000L, ClipboardSuggestionTimeout.remainingMillis(1000L, 2000L, 3))
        assertEquals(1L, ClipboardSuggestionTimeout.remainingMillis(1000L, 3999L, 3))
        assertEquals(0L, ClipboardSuggestionTimeout.remainingMillis(1000L, 4000L, 3))
        assertEquals(0L, ClipboardSuggestionTimeout.remainingMillis(1000L, 5000L, 3))
    }

    @Test
    fun remainingMillisZeroWhenDisabledAndInfiniteWhenNeverTimeout() {
        assertEquals(0L, ClipboardSuggestionTimeout.remainingMillis(1000L, 1000L, 0))
        assertEquals(Long.MAX_VALUE, ClipboardSuggestionTimeout.remainingMillis(1000L, 1000L, -1))
    }
}
