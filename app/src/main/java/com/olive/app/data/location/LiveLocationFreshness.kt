// Decides when a position may still be called live. An old dot that says "live" sends help to the wrong place.
package com.olive.app.data.location

import kotlin.math.abs

/** A position older than this, or further ahead of this phone's clock, is only a last known one. */
internal const val LIVE_POSITION_MILLIS = 2 * 60_000L

/** True when the phone still reports itself as sharing and its position is recent. */
internal fun isPositionLive(active: Boolean, updatedAt: Long, now: Long): Boolean =
    active && updatedAt > 0 && abs(now - updatedAt) <= LIVE_POSITION_MILLIS

/** The same point, no longer shown as live. */
internal fun MapLocationPoint.asLastKnown(): MapLocationPoint =
    if (lastKnown && !live) this else copy(live = false, lastKnown = true)

/** Takes "live" away from a point that has become too old. Only new data can make a point live again. */
internal fun MapLocationPoint.withFreshness(now: Long): MapLocationPoint =
    if (isPositionLive(live && !lastKnown, updatedAt, now)) this else asLastKnown()

/** Returns the same list when nothing changed, so the map is not redrawn for nothing. */
internal fun List<MapLocationPoint>.withFreshness(now: Long): List<MapLocationPoint> =
    map { it.withFreshness(now) }.let { if (it == this) this else it }
