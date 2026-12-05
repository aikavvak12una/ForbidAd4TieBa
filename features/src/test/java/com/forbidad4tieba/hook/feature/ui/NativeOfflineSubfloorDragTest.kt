package com.forbidad4tieba.hook.feature.ui

import org.junit.Assert.*
import org.junit.Test

class NativeOfflineSubfloorDragTest {
    @Test fun downwardDragAtTopDismissesAndShortOrCancelledDragsDoNot() {
        val drag = NativeOfflineSubfloorDrag(8f, 80f)
        drag.begin(10f, 10f)
        assertFalse(drag.move(10f, 15f, true))
        assertTrue(drag.move(10f, 40f, true))
        assertEquals(30f, drag.distance, 0f)
        assertFalse(drag.end())
        drag.begin(10f, 10f)
        assertTrue(drag.move(10f, 110f, true))
        assertTrue(drag.end())
        drag.begin(10f, 10f)
        assertTrue(drag.move(10f, 110f, true))
        drag.cancel()
        assertFalse(drag.end())
    }

    @Test fun scrollingToTopRebasesTheDismissGestureAndHorizontalOrUpwardInputStaysWithContent() {
        val drag = NativeOfflineSubfloorDrag(8f, 80f)
        drag.begin(0f, 0f)
        assertFalse(drag.move(0f, 100f, false))
        assertTrue(drag.move(0f, 130f, true))
        assertEquals(30f, drag.distance, 0f)
        assertFalse(drag.end())
        drag.begin(0f, 0f)
        assertFalse(drag.move(40f, 10f, true))
        assertFalse(drag.move(40f, 150f, true))
        assertFalse(drag.end())
        drag.begin(0f, 100f)
        assertFalse(drag.move(0f, 50f, true))
        assertFalse(drag.move(0f, 250f, true))
        assertFalse(drag.end())
    }
}
