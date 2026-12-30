// Location sharing end times follow the server's clock, because the phone's own clock can be wrong.
package com.olive.app.data.location

import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener

/** The server's time, worked out from the difference that the Realtime Database reports. */
internal object ServerClock {
    private var watched: FirebaseDatabase? = null

    /** How far the server is ahead of this phone. It stays zero until the first connection. */
    @Volatile
    var offsetMillis = 0L
        private set

    /** Follows the difference for as long as the app runs. Repeated calls do nothing. */
    @Synchronized
    fun watch(database: FirebaseDatabase) {
        if (watched === database) return
        watched = database
        database.reference.child(".info/serverTimeOffset").addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                (snapshot.value as? Number)?.let { offsetMillis = it.toLong() }
            }

            override fun onCancelled(error: DatabaseError) = Unit
        })
    }

    /** The current time on the server. */
    fun now() = System.currentTimeMillis() + offsetMillis

    /** The same moment on this phone's own clock. */
    fun toDevice(serverTime: Long) = serverTime - offsetMillis
}
