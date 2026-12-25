// Removes the colour and symbol avatar that older versions kept on the phone.
package com.olive.app.data.account

import android.content.Context
import com.olive.app.security.EncryptedVault

/**
 * Deletes the old avatar file. It held no personal details, so a failure is harmless and can be ignored.
 *
 * @param context Context used to find the app's private files.
 */
internal fun clearRetiredProfileAvatar(context: Context) {
    runCatching { EncryptedVault(context.applicationContext, "profile-avatar").clear() }
}
