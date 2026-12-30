// Stops this phone from sending its location to people who are no longer connected.
package com.olive.app.location

import android.content.Context

internal object EndedConnections {
    /** Ends every kind of location sharing with one person. Sharing with other people goes on. */
    fun stopSharing(context: Context, uid: String, contact: String) =
        AlwaysLocationSharing.stop(context, uid, contact, AlwaysLocationSharing.on(context, uid)[contact].orEmpty())

    /**
     * Ends sharing with everyone who is not in the list. The other side may have ended the connection.
     *
     * @param friends The current contacts, confirmed by the server and not from an old copy on this phone.
     */
    fun keepOnly(context: Context, uid: String, friends: Set<String>) {
        val timed = LiveLocationController.saved(context)?.takeIf { it.ownerUid == uid }?.contacts.orEmpty()
        ((AlwaysLocationSharing.on(context, uid).keys + timed) - friends).forEach { stopSharing(context, uid, it) }
    }
}
