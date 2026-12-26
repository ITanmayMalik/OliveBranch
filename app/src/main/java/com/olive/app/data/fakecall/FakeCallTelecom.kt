// Asks Android Telecom to show its own incoming call screen. Nothing here can place a call.
package com.olive.app.data.fakecall

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import com.olive.app.R

/** Whether the system call screen can be used right now. */
internal enum class FakeCallSetup { Ready, NeedsEnabling, NoTelecom, NoPhoneApp }

internal object FakeCallTelecom {
    private const val ACCOUNT_ID = "mobile"
    internal const val EXTRA_NAME = "line_name"
    internal const val EXTRA_CHECK = "line_check"

    /**
     * The account claims only this made-up scheme. If it claimed "tel", Android could offer it as a way to place
     * real calls, and a call for help would then go nowhere.
     */
    internal const val UNUSED_SCHEME = "x-line"

    // Feature names, written out because the constants need newer Android versions than this app supports.
    private val callFeatures = listOf(
        "android.software.telecom", "android.software.connectionservice", PackageManager.FEATURE_TELEPHONY,
    )

    internal fun handle(context: Context) =
        PhoneAccountHandle(ComponentName(context, FakeCallConnectionService::class.java), ACCOUNT_ID)

    /** The name Android shows for the calling account. It never names the app. */
    fun accountLabel(context: Context): String = context.getString(R.string.fb_fakecall_account)

    /** Null when Telecom or a phone app is missing, with the reason in [setup]. */
    private fun manager(context: Context): TelecomManager? =
        if (callFeatures.none(context.packageManager::hasSystemFeature)) null
        else context.getSystemService(TelecomManager::class.java)

    /** Checks each requirement in turn. May bind the connection service for a moment, but never rings. */
    fun setup(context: Context): FakeCallSetup {
        val telecom = manager(context) ?: return FakeCallSetup.NoTelecom
        if (telecom.defaultDialerPackage.isNullOrBlank()) return FakeCallSetup.NoPhoneApp
        if (!FakeCallStore.registered(context)) return FakeCallSetup.NeedsEnabling
        val enabled = readEnabled(context, telecom)
        FakeCallStore.saveEnabled(context, enabled)
        return if (enabled) FakeCallSetup.Ready else FakeCallSetup.NeedsEnabling
    }

    /**
     * Adds the calling account. Android keeps it switched off until the user turns it on. Adding it again keeps
     * the user's choice.
     *
     * @return False when Android refused the account.
     */
    fun register(context: Context): Boolean {
        val telecom = manager(context) ?: return false
        val label = accountLabel(context)
        val account = PhoneAccount.builder(handle(context), label)
            .setCapabilities(PhoneAccount.CAPABILITY_CALL_PROVIDER)
            .setShortDescription(label)
            .setIcon(Icon.createWithResource(context, android.R.drawable.sym_action_call))
            .setSupportedUriSchemes(listOf(UNUSED_SCHEME))
            .build()
        return try {
            telecom.registerPhoneAccount(account)
            FakeCallStore.saveRegistered(context)
            true
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        } catch (_: UnsupportedOperationException) {
            false
        }
    }

    /**
     * Android 12 to 14 only let apps with the phone number permission read an account, even their own. To avoid that
     * permission, those versions are asked to add a call that the service cancels before it can ring or be logged.
     * Telecom refuses straight away when the account is off.
     */
    @SuppressLint("MissingPermission")
    private fun readEnabled(context: Context, telecom: TelecomManager): Boolean {
        val handle = handle(context)
        return try {
            when {
                Build.VERSION.SDK_INT >= 35 ->
                    telecom.registeredPhoneAccounts.any { it.accountHandle == handle && it.isEnabled }
                Build.VERSION.SDK_INT <= 30 -> telecom.getPhoneAccount(handle)?.isEnabled == true
                onAnotherCall(context) -> FakeCallStore.lastEnabled(context)
                else -> {
                    telecom.addNewIncomingCall(handle, Bundle().apply { putBoolean(EXTRA_CHECK, true) })
                    true
                }
            }
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
    }

    /** A real call, or a call inside this app, must never be disturbed. */
    private fun onAnotherCall(context: Context): Boolean =
        context.getSystemService(AudioManager::class.java)?.mode in setOf(
            AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION, AudioManager.MODE_RINGTONE,
        )

    /**
     * Shows the system incoming call screen now.
     *
     * @return Why it could not ring, or null when Android accepted the call.
     */
    fun ring(context: Context, number: String, name: String): FakeCallFailure? {
        val telecom = manager(context) ?: return FakeCallFailure.NoTelecom
        if (telecom.defaultDialerPackage.isNullOrBlank()) return FakeCallFailure.NoPhoneApp
        if (onAnotherCall(context)) return FakeCallFailure.OnAnotherCall
        val extras = Bundle().apply {
            putParcelable(
                TelecomManager.EXTRA_INCOMING_CALL_ADDRESS, Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null),
            )
            putString(EXTRA_NAME, name)
        }
        return try {
            telecom.addNewIncomingCall(handle(context), extras)
            null
        } catch (_: SecurityException) {
            // Thrown only when the account is missing or switched off.
            FakeCallFailure.NotEnabled
        } catch (_: UnsupportedOperationException) {
            FakeCallFailure.NoTelecom
        }
    }

    /** Pages where the account can be turned on, best first. Some phones have only one of them. */
    fun settingsPages(): List<Intent> = listOf(
        Intent(Intent.ACTION_MAIN).setClassName(
            "com.android.server.telecom", "com.android.server.telecom.settings.EnableAccountPreferenceActivity",
        ),
        Intent(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS),
    )

    /** Asks the phone about its own emergency list, which follows the SIM and country. */
    fun isEmergencyNumber(context: Context, number: String): Boolean = try {
        if (Build.VERSION.SDK_INT >= 29) {
            context.getSystemService(TelephonyManager::class.java)?.isEmergencyNumber(number) == true
        } else {
            @Suppress("DEPRECATION") PhoneNumberUtils.isLocalEmergencyNumber(context, number)
        }
    } catch (_: IllegalStateException) {
        // The phone service is not running, so the built-in list still applies.
        false
    } catch (_: UnsupportedOperationException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
