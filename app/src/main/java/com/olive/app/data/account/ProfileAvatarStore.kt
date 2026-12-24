// Keeps the look a person picks for their own profile on this phone.
package com.olive.app.data.account

import android.content.Context
import com.olive.app.security.EncryptedVault
import com.olive.app.security.JsonVault
import org.json.JSONObject

/** A chosen avatar. Null values mean the automatic colour and the initials. */
internal data class ProfileAvatar(val colour: Int? = null, val symbol: String? = null)

/**
 * Saves the avatar for each account in its own encrypted file. It is never uploaded.
 *
 * @param vault Encrypted file that holds the avatars.
 */
internal class ProfileAvatarStore(private val vault: JsonVault) {
    constructor(context: Context) : this(EncryptedVault(context.applicationContext, "profile-avatar"))

    /**
     * Reads the avatar saved for one account, or the automatic one when nothing was chosen.
     *
     * @param uid Account whose avatar is read.
     */
    fun read(uid: String): ProfileAvatar {
        val saved = vault.read().optJSONObject(uid) ?: return ProfileAvatar()
        return ProfileAvatar(
            colour = if (saved.has("colour")) saved.optInt("colour").takeIf { it >= 0 } else null,
            symbol = saved.optString("symbol").takeIf(String::isNotBlank),
        )
    }

    /**
     * Replaces the avatar saved for one account without touching any other account.
     *
     * @param uid Account whose avatar is saved.
     * @param avatar Colour and symbol to keep.
     */
    fun save(uid: String, avatar: ProfileAvatar) {
        require(uid.isNotBlank())
        vault.update { root ->
            root.put(uid, JSONObject().apply {
                avatar.colour?.let { put("colour", it) }
                avatar.symbol?.let { put("symbol", it) }
            })
        }
    }
}
