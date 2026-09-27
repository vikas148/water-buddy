package com.waterbuddy.feature.overlay

import com.waterbuddy.core.model.PeekEdge
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A rectangle in pixels. */
internal data class PxRect(val x: Int, val y: Int, val w: Int, val h: Int) {
    val right: Int get() = x + w
    val bottom: Int get() = y + h
    val centerX: Int get() = x + w / 2
    val centerY: Int get() = y + h / 2
}

/**
 * Where the overlay window goes ([window], in screen pixels) and where the pet and its
 * bubble or menu sit inside it (relative to the window). The pet may reach past the window
 * when tucked away: the window clips it, so it looks hidden behind the screen edge.
 */
internal data class PeekLayout(val window: PxRect, val pet: PxRect, val content: PxRect?)

/** Pure layout maths for the peeking pet, kept apart from the service so it can be tested. */
internal object PeekGeometry {
    /** Share of the pet that shows while tucked: a side view of the face, or the top of the head. */
    const val SIDE_VISIBLE = 0.7f
    const val BOTTOM_VISIBLE = 0.55f

    /** Dropping the pet below this share of the screen height puts it on the bottom edge. */
    private const val BOTTOM_ZONE = 0.82f

    /**
     * @param anchor 0..1 along the edge: top to bottom for the side edges, left to right for the bottom.
     * @param tucked only part of the pet shows; otherwise it is fully out.
     * @param content size of the bubble or menu shown next to the pet (toward the middle of the screen).
     */
    fun layout(
        edge: PeekEdge,
        screenW: Int,
        screenH: Int,
        pet: Int,
        anchor: Float,
        tucked: Boolean,
        content: Pair<Int, Int>?,
        gap: Int,
    ): PeekLayout {
        val a = anchor.coerceIn(0f, 1f)
        return when (edge) {
            PeekEdge.LEFT, PeekEdge.RIGHT -> side(edge == PeekEdge.RIGHT, screenW, screenH, pet, a, tucked, content, gap)
            PeekEdge.BOTTOM -> bottom(screenW, screenH, pet, a, tucked, content, gap)
        }
    }

    private fun side(right: Boolean, screenW: Int, screenH: Int, pet: Int, anchor: Float, tucked: Boolean, content: Pair<Int, Int>?, gap: Int): PeekLayout {
        val petY = ((screenH - pet) * anchor).roundToInt()
        if (tucked) {
            val visible = (pet * SIDE_VISIBLE).roundToInt()
            return PeekLayout(
                window = PxRect(if (right) screenW - visible else 0, petY, visible, pet),
                pet = PxRect(if (right) 0 else visible - pet, 0, pet, pet),
                content = null,
            )
        }
        val petRect = PxRect(if (right) screenW - pet else 0, petY, pet, pet)
        val (cw, ch) = content ?: return PeekLayout(petRect, petRect.copy(x = 0, y = 0), null)
        val contentX = (if (right) petRect.x - gap - cw else petRect.right + gap).coerceIn(0, max(0, screenW - cw))
        // Level with the pet's top, or its bottom if that would run off the screen.
        val contentY = (if (petY + ch <= screenH) petY else petRect.bottom - ch).coerceIn(0, max(0, screenH - ch))
        return union(petRect, PxRect(contentX, contentY, cw, ch))
    }

    private fun bottom(screenW: Int, screenH: Int, pet: Int, anchor: Float, tucked: Boolean, content: Pair<Int, Int>?, gap: Int): PeekLayout {
        val petX = ((screenW - pet) * anchor).roundToInt()
        if (tucked) {
            val visible = (pet * BOTTOM_VISIBLE).roundToInt()
            return PeekLayout(
                window = PxRect(petX, screenH - visible, pet, visible),
                pet = PxRect(0, 0, pet, pet),
                content = null,
            )
        }
        val petRect = PxRect(petX, screenH - pet, pet, pet)
        val (cw, ch) = content ?: return PeekLayout(petRect, petRect.copy(x = 0, y = 0), null)
        val contentX = (petRect.centerX - cw / 2).coerceIn(0, max(0, screenW - cw))
        val contentY = max(0, petRect.y - gap - ch)
        return union(petRect, PxRect(contentX, contentY, cw, ch))
    }

    private fun union(pet: PxRect, content: PxRect): PeekLayout {
        val left = min(pet.x, content.x)
        val top = min(pet.y, content.y)
        val window = PxRect(left, top, max(pet.right, content.right) - left, max(pet.bottom, content.bottom) - top)
        return PeekLayout(
            window = window,
            pet = pet.copy(x = pet.x - left, y = pet.y - top),
            content = content.copy(x = content.x - left, y = content.y - top),
        )
    }

    /** The edge a pet dropped with its centre at ([x], [y]) snaps to. */
    fun edgeFor(x: Int, y: Int, screenW: Int, screenH: Int): PeekEdge = when {
        y > screenH * BOTTOM_ZONE -> PeekEdge.BOTTOM
        x > screenW / 2 -> PeekEdge.RIGHT
        else -> PeekEdge.LEFT
    }

    /** The anchor that keeps a pet at [petOnScreen] where it is along [edge]. */
    fun anchorFor(edge: PeekEdge, petOnScreen: PxRect, screenW: Int, screenH: Int): Float {
        val (pos, room) = when (edge) {
            PeekEdge.BOTTOM -> petOnScreen.x to screenW - petOnScreen.w
            else -> petOnScreen.y to screenH - petOnScreen.h
        }
        return if (room <= 0) 0f else (pos.toFloat() / room).coerceIn(0f, 1f)
    }
}
