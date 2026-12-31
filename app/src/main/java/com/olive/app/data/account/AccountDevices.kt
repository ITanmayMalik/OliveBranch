// All account roles: the devices on an account, and how this phone names itself to the server.
package com.olive.app.data.account

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import com.google.firebase.functions.FirebaseFunctionsException
import com.olive.app.data.messaging.VoipPushTokenRegistration
import com.olive.app.data.network.persistentInstallationId
import com.olive.app.notification.LocalNotificationEventHandler
import com.olive.app.security.KeyManager
import java.util.Locale

/**
 * One phone or browser on the account.
 *
 * @param id One-way ID made by the server. It cannot be used to act as that device.
 * @param keyOnly Whether only a chat key is known, without a recorded sign-in.
 * @param platform "APP", "WEB" or blank when unknown.
 * @param warn Whether this phone still has to ask the person about the device.
 */
data class AccountDevice(
    val id: String,
    val name: String = "",
    val platform: String = "",
    val keyOnly: Boolean = false,
    val firstSeenAt: Long? = null,
    val lastSeenAt: Long? = null,
    val thisDevice: Boolean = false,
    val warn: Boolean = false,
)

/** Every session was ended but this phone could not sign in again, so it must ask for the password. */
class DeviceSignedOutException(val removed: Boolean, cause: Throwable) : Exception(cause)

/** This phone is signed in, but the server did not confirm that the removal finished. */
class DeviceRemovalUnfinishedException(cause: Throwable) : Exception(cause)

/**
 * Checks whether the server refused this session because it was ended.
 *
 * @receiver Failure of a server call.
 */
internal fun Throwable.sessionEnded(): Boolean =
    generateSequence(this) { it.cause }.take(8)
        .any {
            // A failed App Check is also UNAUTHENTICATED, with only that word as its message.
            it is FirebaseFunctionsException && it.code == FirebaseFunctionsException.Code.UNAUTHENTICATED &&
                it.message?.equals("Unauthenticated", ignoreCase = true) != true
        }

/** Reads the device list from the server's answer. */
internal fun parseAccountDevices(value: Any?): List<AccountDevice> =
    ((value as? Map<*, *>)?.get("devices") as? List<*>).orEmpty().mapNotNull { row ->
        val item = row as? Map<*, *> ?: return@mapNotNull null
        AccountDevice(
            id = item["id"] as? String ?: return@mapNotNull null,
            name = item["name"] as? String ?: "",
            platform = item["platform"] as? String ?: "",
            keyOnly = item["kind"] == "key",
            firstSeenAt = (item["firstSeenAt"] as? Number)?.toLong(),
            lastSeenAt = (item["lastSeenAt"] as? Number)?.toLong(),
            thisDevice = item["thisDevice"] == true,
            warn = item["warn"] == true,
        )
    }

internal object ThisDevice {
    private const val PREFERENCES = "olive_device_signin"
    private const val RECONNECT_KEY = "reconnect_account"

    /** Private ID of this installation. Other devices never see it. */
    fun signInId(context: Context): String = persistentInstallationId(context, PREFERENCES, "signin_device_id")

    /** Phone model only, never the name its owner gave it. */
    fun name(manufacturer: String = Build.MANUFACTURER.orEmpty(), model: String = Build.MODEL.orEmpty()): String {
        val maker = manufacturer.trim().replaceFirstChar { it.titlecase(Locale.ROOT) }
        val full = if (model.startsWith(manufacturer, ignoreCase = true)) model.trim() else "$maker ${model.trim()}"
        return full.trim().take(40)
    }

    /**
     * Lets the server link this sign-in with the chat key and push registrations of the same phone.
     * It never makes a chat key: two callers making one at the same time would leave the wrong key published.
     */
    fun details(context: Context): Map<String, String> = buildMap {
        put("name", name())
        runCatching { KeyManager.getPublicKey()?.let { put("messageDeviceId", KeyManager.deviceId(it)) } }
        put("notificationDeviceId", LocalNotificationEventHandler.deviceId(context))
        put("callDeviceId", VoipPushTokenRegistration.deviceId(context))
    }

    /**
     * Set just before every session is ended and cleared once this phone is signed in again. While it is set the
     * phone keeps its data and asks for the password, also after a restart.
     */
    fun setReconnectNeeded(context: Context, uid: String?) =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit(commit = true) {
            if (uid == null) remove(RECONNECT_KEY) else putString(RECONNECT_KEY, uid)
        }

    fun reconnectNeeded(context: Context, uid: String): Boolean =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getString(RECONNECT_KEY, null) == uid
}
