package com.distractionmanager.manager.lock

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.distractionmanager.domain.lock.AppLockPolicy
import com.distractionmanager.manager.DistractionManagerApplication
import com.distractionmanager.manager.MainActivity
import com.distractionmanager.manager.R
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Home-screen widget that always shows whether the lock is on, the lock hours and today's reels. */
class LockWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        LockWidget.refresh(context)
    }

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action == ACTION_REFRESH) {
            LockWidget.refresh(context)
            return
        }
        super.onReceive(context, intent)
    }

    override fun onDisabled(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(LockWidget.refreshIntent(context))
    }

    internal companion object {
        const val ACTION_REFRESH = "com.distractionmanager.manager.lock.REFRESH_WIDGET"
    }
}

internal object LockWidget {
    fun refresh(context: Context) {
        val app = context.applicationContext as DistractionManagerApplication
        val manager = AppWidgetManager.getInstance(app) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(app, LockWidgetProvider::class.java))
        if (ids.isEmpty()) return
        val now = LocalDateTime.now()
        app.reelCountStore.refresh(now.toLocalDate())
        val policy = app.appLockStore.policy.value
        val views = render(app, policy, now, app.reelCountStore.today.value.total)
        manager.updateAppWidget(ids, views)
        scheduleNextChange(app, policy, now)
    }

    private fun render(
        context: Context,
        policy: AppLockPolicy,
        now: LocalDateTime,
        reelsToday: Int,
    ): RemoteViews {
        val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        val active = policy.isLockActive(now.toLocalTime())
        val views = RemoteViews(context.packageName, R.layout.lock_widget)
        views.setInt(
            R.id.lock_widget_root,
            "setBackgroundResource",
            if (active) R.drawable.lock_widget_background_locked else R.drawable.lock_widget_background_open,
        )
        val textColor = context.getColor(if (active) R.color.lock_widget_on_locked else R.color.lock_widget_on_open)
        listOf(R.id.lock_widget_state, R.id.lock_widget_detail, R.id.lock_widget_hours, R.id.lock_widget_reels).forEach {
            views.setTextColor(it, textColor)
        }

        val configured = policy.lockedPackages.isNotEmpty() && policy.windows.isNotEmpty()
        views.setTextViewText(
            R.id.lock_widget_state,
            context.getString(if (active) R.string.widget_locked else R.string.widget_open),
        )
        val detail =
            when {
                !configured -> context.getString(R.string.widget_not_set)
                active ->
                    policy.unlocksAt(now)?.let { context.getString(R.string.widget_until, it.format(time)) }
                        ?: context.getString(R.string.lock_active_all_day)
                else -> policy.nextChangeAt(now)?.let { context.getString(R.string.widget_locks_at, it.format(time)) }.orEmpty()
            }
        views.setTextViewText(R.id.lock_widget_detail, detail)
        views.setTextViewText(
            R.id.lock_widget_hours,
            policy.windows.joinToString("  ·  ") { window ->
                context.getString(R.string.lock_window, minuteText(window.startMinute, time), minuteText(window.endMinute, time))
            },
        )
        views.setTextViewText(R.id.lock_widget_reels, context.getString(R.string.widget_reels, reelsToday))

        val open =
            Intent(context, MainActivity::class.java)
                .setAction(MainActivity.ACTION_OPEN_LOCK)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        views.setOnClickPendingIntent(
            R.id.lock_widget_root,
            PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
        return views
    }

    /** Redraw when the lock starts or ends. Inexact alarms may run a few minutes late under Doze. */
    private fun scheduleNextChange(
        context: Context,
        policy: AppLockPolicy,
        now: LocalDateTime,
    ) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = refreshIntent(context)
        val next = policy.nextChangeAt(now)
        if (next == null) {
            alarms.cancel(pending)
            return
        }
        val at = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
    }

    fun refreshIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, LockWidgetProvider::class.java).setAction(LockWidgetProvider.ACTION_REFRESH),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun minuteText(
        minute: Int,
        format: DateTimeFormatter,
    ): String = LocalTime.of(minute / 60, minute % 60).format(format)
}
