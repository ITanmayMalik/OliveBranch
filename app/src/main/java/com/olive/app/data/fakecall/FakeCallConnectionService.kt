// Gives Android's own call screen a pretend call. There is no line, network or microphone behind it.
package com.olive.app.data.fakecall

import android.os.Handler
import android.os.Looper
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager

class FakeCallConnectionService : ConnectionService() {
    /** Answers Android's request for the call it was just told about. */
    override fun onCreateIncomingConnection(
        connectionManagerPhoneAccount: PhoneAccountHandle?, request: ConnectionRequest?,
    ): Connection {
        val address = request?.address
        // Cancelled before ringing: this is only the check that the account is on, or an incomplete request.
        if (request?.extras?.getBoolean(FakeCallTelecom.EXTRA_CHECK) == true ||
            address?.scheme != PhoneAccount.SCHEME_TEL
        ) return Connection.createCanceledConnection()
        return FakeCallConnection().apply {
            setAddress(address, TelecomManager.PRESENTATION_ALLOWED)
            request.extras?.getString(FakeCallTelecom.EXTRA_NAME)?.takeIf(String::isNotBlank)
                ?.let { setCallerDisplayName(it, TelecomManager.PRESENTATION_ALLOWED) }
            startRinging()
        }
    }

    /** Android turned the call away before it rang, for example during an emergency call. */
    override fun onCreateIncomingConnectionFailed(
        connectionManagerPhoneAccount: PhoneAccountHandle?, request: ConnectionRequest?,
    ) {
        if (request?.extras?.getBoolean(FakeCallTelecom.EXTRA_CHECK) == true) return
        FakeCallStore.saveFailure(this, FakeCallFailure.Refused)
    }

    /** This account never places calls. */
    override fun onCreateOutgoingConnection(
        connectionManagerPhoneAccount: PhoneAccountHandle?, request: ConnectionRequest?,
    ): Connection = Connection.createFailedConnection(DisconnectCause(DisconnectCause.ERROR))
}

/** One pretend call. Every way of ending it goes through [end], which runs once. */
internal class FakeCallConnection : Connection() {
    private val handler = Handler(Looper.getMainLooper())
    private val giveUp = Runnable { end(DisconnectCause.MISSED) }
    private var ended = false

    init {
        // The last capability makes Android hand "reply with a message" to this class instead of texting the number.
        connectionCapabilities = CAPABILITY_MUTE or CAPABILITY_HOLD or CAPABILITY_SUPPORT_HOLD or
            CAPABILITY_CAN_SEND_RESPONSE_VIA_CONNECTION
        setAudioModeIsVoip(true)
    }

    fun startRinging() {
        setRinging()
        handler.postDelayed(giveUp, RING_MILLIS)
    }

    override fun onAnswer() {
        if (ended) return
        handler.removeCallbacks(giveUp)
        setActive()
    }

    override fun onAnswer(videoState: Int) = onAnswer()

    override fun onHold() = setOnHold()

    override fun onUnhold() = setActive()

    override fun onDisconnect() = end(DisconnectCause.LOCAL)

    override fun onAbort() = end(DisconnectCause.CANCELED)

    override fun onReject() = end(DisconnectCause.REJECTED)

    override fun onReject(rejectReason: Int) = end(DisconnectCause.REJECTED)

    override fun onReject(replyMessage: String?) = end(DisconnectCause.REJECTED)

    private fun end(cause: Int) {
        if (ended) return
        ended = true
        handler.removeCallbacks(giveUp)
        setDisconnected(DisconnectCause(cause))
        destroy()
    }

    internal companion object {
        /** About as long as a real caller waits. */
        const val RING_MILLIS = 40_000L
    }
}
