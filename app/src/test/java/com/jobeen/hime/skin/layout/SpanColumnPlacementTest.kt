package com.jobeen.hime.skin.layout

import org.junit.Assert.assertEquals
import org.junit.Test

class SpanColumnPlacementTest {
    @Test fun absoluteColumnsReserveMiddleAndRightSpans() {
        assertEquals(listOf(1, 2), SpanColumnPlacement.columns(
            listOf(.2f, .3f),
            listOf(SpanColumnPlacement.Span(.25f, 0, .2f), SpanColumnPlacement.Span(.25f, 0, .75f)),
        ))
    }

    @Test fun spansCoveringAnOtherwiseEmptyRowStayOrdered() {
        assertEquals(listOf(0, 0, 0), SpanColumnPlacement.columns(
            emptyList(),
            listOf(SpanColumnPlacement.Span(.2f, 0, 0f), SpanColumnPlacement.Span(.5f, 0, .2f),
                SpanColumnPlacement.Span(.3f, 0, .7f)),
        ))
    }

    @Test fun invalidAbsolutePositionPreservesLegacyColumn() {
        assertEquals(listOf(0, 2), SpanColumnPlacement.columns(
            listOf(.4f, .4f),
            listOf(SpanColumnPlacement.Span(.1f, 0, Float.NaN), SpanColumnPlacement.Span(.1f, 2, null)),
        ))
    }
}
