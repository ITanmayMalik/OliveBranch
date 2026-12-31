// Tells the person, without words, that the server has accepted an SOS raised from a cover or its widget.
package com.olive.app.ui.covers

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.media.AudioAttributes
import android.widget.RemoteViews
import com.olive.app.R
import com.olive.app.data.account.CoverType
import com.olive.app.ui.covers.widget.coverWidget
import com.olive.app.ui.shared.isMotionEnabled
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlin.math.roundToInt

/** Two short vibrations, and a small shake of the cover title or a nudge of the widget's round mark. */
internal object CoverSosSignal {
    private val shakes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Emits while a cover should shake its title. */
    val accepted = shakes.asSharedFlow()

    suspend fun sent(context: Context, fromWidget: Boolean) {
        // The server may answer after the app has left the screen, where a touch vibration is ignored.
        // The pause keeps it apart from the vibration that says the alert is saved.
        runCatching {
            performEmergencyVibration(context, AudioAttributes.USAGE_ALARM, longArrayOf(250, 60, 90, 60))
        }
        if (!fromWidget) shakes.tryEmit(Unit)
        else if (isMotionEnabled(context)) runCatching { nudgeWidgets(context) }
    }

    // A widget cannot run an animation, so the mark is moved aside and back with a few padding changes.
    private suspend fun nudgeWidgets(context: Context) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val step = (6 * context.resources.displayMetrics.density).roundToInt()
        val widgets = CoverType.entries.flatMap { cover ->
            val ids = manager.getAppWidgetIds(ComponentName(context, coverWidget(cover)))
            ids.map { it to widgetLayout(cover) }
        }
        for ((left, right) in listOf(step to 0, 0 to step, step to 0, 0 to 0)) {
            widgets.forEach { (id, layout) ->
                val views = RemoteViews(context.packageName, layout)
                views.setViewPadding(R.id.widget_mark, left, 0, right, 0)
                manager.partiallyUpdateAppWidget(id, views)
            }
            delay(90)
        }
    }

    private fun widgetLayout(cover: CoverType) = when (cover) {
        CoverType.NEWS -> R.layout.widget_news
        CoverType.FITNESS -> R.layout.widget_fitness
        CoverType.ZEN -> R.layout.widget_zen
        CoverType.PUZZLE -> R.layout.widget_puzzle
        CoverType.GAMES -> R.layout.widget_games
    }
}
