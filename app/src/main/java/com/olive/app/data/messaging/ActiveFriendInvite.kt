// Reads the signed in account's current friend invite without creating one.
package com.olive.app.data.messaging

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await

/** Matches the link the server returns when it creates an invite. */
private const val INVITE_LINK = "https://yourolivebranch.ca/get/?invite="

/**
 * Finds an invite that can still be used. This is one small read, so it avoids waiting for a server function.
 *
 * @param uid The account expected to be signed in.
 * @param now The current time in milliseconds.
 * @return The invite, or null when there is none or it was claimed, revoked, or expired.
 */
internal suspend fun activeFriendInvite(uid: String, now: Long = System.currentTimeMillis()): FriendInvite? {
    val signedIn = { FirebaseAuth.getInstance().currentUser?.uid == uid }
    check(signedIn()) { "Sign in again to reconnect this account." }
    val row = FirebaseFirestore.getInstance().collection("friendInviteOwners").document(uid).get(Source.SERVER).await()
    check(signedIn()) { "Your account changed. Open Invite again." }
    val code = row.getString("code").orEmpty()
    val expiresAt = row.getLong("expiresAt") ?: 0L
    val used = row.getString("claimedBy").orEmpty().isNotBlank() || (row.getLong("revokedAt") ?: 0L) > 0L
    return if (code.isBlank() || used || expiresAt <= now) null else FriendInvite(code, INVITE_LINK + code, expiresAt)
}
