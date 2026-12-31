// Allowed live location sharing periods.
package com.olive.app.ui.users.user.location

import com.olive.app.BuildConfig

// User location sharing, validates the selected sharing period and converts it to milliseconds.

internal object ShareDurationPolicy {
    const val TEST_DURATION_MILLISECONDS = 10_000L
    const val MAX_CUSTOM_HOURS = 72L
    private const val MILLISECONDS_PER_HOUR = 60L * 60L * 1_000L

    /**
     * The ten second share is for testing only, so people never see it in a released app.
     *
     * @param debugBuild Whether this is a development build.
     */
    fun offersTestDuration(debugBuild: Boolean = BuildConfig.DEBUG): Boolean = debugBuild

    /**
     * Converts an allowed number of hours to milliseconds. Values outside the supported range are rejected.
     *
     * @return The computed milliseconds for hours number, or `null` if unavailable.
     */
    fun millisecondsForHours(hours: Long): Long? =
        hours.takeIf { it in 1..MAX_CUSTOM_HOURS }?.times(MILLISECONDS_PER_HOUR)

    /**
     * Reads custom hours from the field and rejects text, zero, negative values, and overflow.
     *
     * @return The computed custom duration milliseconds number, or `null` if unavailable.
     */
    fun customDurationMilliseconds(value: String): Long? =
        value.toLongOrNull()?.let(::millisecondsForHours)
}
