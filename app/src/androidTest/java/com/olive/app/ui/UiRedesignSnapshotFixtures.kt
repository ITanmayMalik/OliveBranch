package com.olive.app.ui

import com.olive.app.data.messaging.VoipCall
import com.olive.app.data.messaging.VoipMedia
import com.olive.app.data.messaging.VoipParticipant
import com.olive.app.data.messaging.VoipParticipantStatus
import com.olive.app.ui.session.EmergencyAlert

/** Synthetic data for the offline redesign snapshots. */
internal fun syntheticCall(media: VoipMedia) = VoipCall(
    callId = "snapshot-call-1",
    name = "Safe Contact",
    callerId = "caller-1",
    participants = listOf(
        VoipParticipant("caller-1", VoipParticipantStatus.ACCEPTED),
        VoipParticipant("user-2", VoipParticipantStatus.ACCEPTED),
    ),
    media = media,
)

internal val syntheticAlerts = listOf(
    EmergencyAlert("snapshot-alert-open", "user-1", "Sample Person", createdAt = 1_798_000_000_000L, mediaId = ""),
    EmergencyAlert(
        "snapshot-alert-resolved", "user-2", "Example User",
        createdAt = 1_797_900_000_000L, mediaId = "snapshot-media", resolvedAt = 1_797_903_600_000L,
    ),
)
