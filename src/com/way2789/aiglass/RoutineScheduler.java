package com.way2789.aiglass;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

import com.way2789.aiglass.core.RoutineLogic;
import com.way2789.aiglass.core.RoutineLogic.RoutineItem;

import java.util.Calendar;
import java.util.List;

/**
 * v1.4 AlarmManager scheduler for TIME routines.
 * Each enabled TIME routine gets one one-shot alarm at its next occurrence (today if still ahead,
 * otherwise tomorrow). Exact alarms are used when allowed; otherwise the inexact
 * setAndAllowWhileIdle fallback is used. The foreground 1-minute Handler check in MainActivity
 * fires on time while the app is open.
 */
public final class RoutineScheduler {

    private RoutineScheduler() {
    }

    public static void rescheduleAll(Context context, List<RoutineItem> items) {
        if (context == null) return;
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        long now = System.currentTimeMillis();
        if (items != null) {
            for (RoutineItem item : items) {
                if (item == null || item.id == null || item.id.isEmpty()) continue;
                PendingIntent pi = pendingIntent(context, item.id);
                try {
                    am.cancel(pi);
                } catch (Exception ignored) {
                }
                if (item.enabled && item.trigger() == RoutineLogic.Trigger.TIME) {
                    long triggerAt = nextTriggerMillis(item.hour, item.minute, now);
                    schedule(am, triggerAt, pi);
                }
            }
        }
    }

    public static long nextTriggerMillis(int hour, int minute, long nowMillis) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(nowMillis);
        cal.set(Calendar.HOUR_OF_DAY, hour);
        cal.set(Calendar.MINUTE, minute);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        if (cal.getTimeInMillis() <= nowMillis) {
            cal.add(Calendar.DAY_OF_YEAR, 1);
        }
        return cal.getTimeInMillis();
    }

    private static void schedule(AlarmManager am, long triggerAt, PendingIntent pi) {
        boolean canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms();
        if (canExact) {
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
                return;
            } catch (SecurityException ignored) {
            }
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
    }

    private static PendingIntent pendingIntent(Context context, String routineId) {
        Intent intent = new Intent(context, RoutineReceiver.class);
        intent.setAction(RoutineReceiver.ACTION_ROUTINE_ALARM);
        intent.setData(Uri.parse("aiglass://routine/" + Uri.encode(routineId)));
        intent.putExtra(RoutineReceiver.EXTRA_ROUTINE_ID, routineId);
        return PendingIntent.getBroadcast(context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
