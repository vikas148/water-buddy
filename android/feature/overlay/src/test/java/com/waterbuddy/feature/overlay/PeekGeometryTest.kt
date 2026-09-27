package com.waterbuddy.feature.overlay

import com.waterbuddy.core.model.PeekEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PeekGeometryTest {
    private val w = 1080
    private val h = 2200
    private val pet = 150
    private val gap = 10

    private fun layout(edge: PeekEdge, anchor: Float, tucked: Boolean, content: Pair<Int, Int>? = null) =
        PeekGeometry.layout(edge, w, h, pet, anchor, tucked, content, gap)

    /** The pet's rectangle on the screen. */
    private fun PeekLayout.petOnScreen() = pet.copy(x = window.x + pet.x, y = window.y + pet.y)

    @Test
    fun tuckedOnTheRightShowsOnlyTheFaceAgainstTheEdge() {
        val l = layout(PeekEdge.RIGHT, anchor = 0f, tucked = true)
        assertEquals(PxRect(w - 105, 0, 105, pet), l.window)
        assertEquals(0, l.pet.x) // the rest of the pet is past the window's right side, clipped
        assertNull(l.content)
    }

    @Test
    fun tuckedOnTheLeftHidesTheLeftPart() {
        val l = layout(PeekEdge.LEFT, anchor = 1f, tucked = true)
        assertEquals(PxRect(0, h - pet, 105, pet), l.window)
        assertEquals(105 - pet, l.pet.x)
    }

    @Test
    fun tuckedAtTheBottomShowsTheTopOfTheHead() {
        val l = layout(PeekEdge.BOTTOM, anchor = 0.5f, tucked = true)
        assertEquals(h - 83, l.window.y)
        assertEquals(83, l.window.h)
        assertEquals((w - pet) / 2, l.window.x)
        assertEquals(0, l.pet.y)
    }

    @Test
    fun theMenuOpensTowardTheMiddleAndThePetStaysPut() {
        val tucked = layout(PeekEdge.RIGHT, anchor = 0.3f, tucked = true)
        val menu = layout(PeekEdge.RIGHT, anchor = 0.3f, tucked = false, content = 500 to 560)

        val petOnScreen = menu.petOnScreen()
        assertEquals(tucked.window.y, petOnScreen.y)
        assertEquals(w - pet, petOnScreen.x)
        val content = menu.content!!
        assertEquals(w - pet - gap - 500, menu.window.x + content.x)
        assertEquals(w, menu.window.right)
    }

    @Test
    fun nearTheBottomTheMenuGrowsUpward() {
        val l = layout(PeekEdge.LEFT, anchor = 1f, tucked = false, content = 500 to 560)
        assertEquals(h, l.window.bottom)
        assertEquals(h - 560, l.window.y)
        assertEquals(h - pet, l.petOnScreen().y)
    }

    @Test
    fun onTheBottomEdgeTheBubbleSitsAboveAndStaysOnScreen() {
        val l = layout(PeekEdge.BOTTOM, anchor = 1f, tucked = false, content = 420 to 200)
        val content = l.content!!
        assertEquals(w - 420, l.window.x + content.x) // pushed back inside the right side
        assertEquals(h - pet - gap - 200, l.window.y + content.y)
        assertEquals(h - pet, l.petOnScreen().y)
        assertTrue(l.window.right <= w)
    }

    @Test
    fun droppingNearTheBottomOrASideSnapsThere() {
        assertEquals(PeekEdge.BOTTOM, PeekGeometry.edgeFor(100, 2000, w, h))
        assertEquals(PeekEdge.RIGHT, PeekGeometry.edgeFor(900, 800, w, h))
        assertEquals(PeekEdge.LEFT, PeekGeometry.edgeFor(200, 800, w, h))
    }

    @Test
    fun anchorKeepsThePetWhereItWasDropped() {
        val dropped = PxRect(0, 1025, pet, pet)
        val anchor = PeekGeometry.anchorFor(PeekEdge.LEFT, dropped, w, h)
        assertEquals(0.5f, anchor, 0.001f)
        assertEquals(1025, layout(PeekEdge.LEFT, anchor, tucked = true).window.y)
    }
}
