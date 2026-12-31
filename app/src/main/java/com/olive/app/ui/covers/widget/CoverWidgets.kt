// One ordinary-looking Home screen widget for each cover, with the same hidden SOS as inside it.
package com.olive.app.ui.covers.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.widget.RemoteViews
import com.google.firebase.auth.FirebaseAuth
import com.olive.app.BuildConfig
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.CoverType
import com.olive.app.location.AdminLocationService
import com.olive.app.notification.CoverNotificationIdentity
import com.olive.app.ui.covers.CoverSos
import com.olive.app.ui.covers.QuickTaps
import kotlinx.coroutines.launch

/** The widget of each cover. CoverLauncher switches on only the active one. */
internal fun coverWidget(cover: CoverType): Class<out CoverWidget> = when (cover) {
    CoverType.NEWS -> NewsWidget::class.java
    CoverType.FITNESS -> FitnessWidget::class.java
    CoverType.ZEN -> ZenWidget::class.java
    CoverType.PUZZLE -> ParkWidget::class.java
    CoverType.GAMES -> GamesWidget::class.java
}

/**
 * Three quick taps on the round mark raise an SOS, and three on the name within a few seconds take it back.
 * A tap anywhere else opens the app, as a widget normally does.
 */
internal abstract class CoverWidget(private val layout: Int) : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val views = RemoteViews(context.packageName, layout)
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            views.setOnClickPendingIntent(
                R.id.widget_body,
                PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
        }
        views.setOnClickPendingIntent(R.id.widget_mark, tap(context, ACTION_SOS))
        views.setOnClickPendingIntent(R.id.widget_title, tap(context, ACTION_CANCEL))
        appWidgetManager.updateAppWidget(appWidgetIds, views)
    }

    private fun tap(context: Context, action: String) = PendingIntent.getBroadcast(
        context, 0,
        Intent(context, javaClass).setAction(action).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    override fun onReceive(context: Context, intent: Intent) {
        val taps = when (intent.action) {
            ACTION_SOS -> sosTaps
            ACTION_CANCEL -> cancelTaps
            else -> return super.onReceive(context, intent)
        }
        if (!taps.tap(SystemClock.elapsedRealtime())) return
        val app = context.applicationContext
        val pending = goAsync()
        CoverSos.scope.launch {
            try {
                if (intent.action == ACTION_CANCEL) CoverSos.cancel(app, fromWidget = true)
                else signedInUser(app)?.let {
                    CoverSos.raise(app, it, AdminLocationService.savedName(app, it), fromWidget = true)
                }
            } finally {
                pending.finish()
            }
        }
    }

    // Signed out or another kind of account: nothing happens, and nothing is shown.
    private fun signedInUser(context: Context): String? {
        if (!BuildConfig.FIREBASE_CONFIGURED) return null
        if (CoverNotificationIdentity.role(context) != AccountRole.USER.name) return null
        return runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()
    }

    private companion object {
        const val ACTION_SOS = "com.olive.app.widget.MARK"
        const val ACTION_CANCEL = "com.olive.app.widget.NAME"
        val sosTaps = QuickTaps()
        val cancelTaps = QuickTaps()
    }
}

internal class NewsWidget : CoverWidget(R.layout.widget_news)
internal class FitnessWidget : CoverWidget(R.layout.widget_fitness)
internal class ZenWidget : CoverWidget(R.layout.widget_zen)
internal class ParkWidget : CoverWidget(R.layout.widget_puzzle)
internal class GamesWidget : CoverWidget(R.layout.widget_games)
