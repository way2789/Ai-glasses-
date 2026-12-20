package com.way2789.aiglass;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.way2789.aiglass.core.RoutineLogic;
import com.way2789.aiglass.core.RoutineLogic.RoutineItem;

import java.util.List;

/**
 * v1.4 routine alarm receiver.
 * - TIME alarm: runs the routine in the foreground activity if it is open; otherwise posts a
 *   notification so the routine is not silently lost (the foreground 1-minute check also catches
 *   any unexecuted routine when the app is opened later).
 * - BOOT_COMPLETED / package replaced: reschedules all enabled TIME alarms.
 */
public class RoutineReceiver extends BroadcastReceiver {

    public static final String ACTION_ROUTINE_ALARM = "com.way2789.aiglass.ACTION_ROUTINE_ALARM";
    public static final String EXTRA_ROUTINE_ID = "routine_id";
    public static final String CHANNEL_ID = "aiglass_routines";
    private static final int NOTIFICATION_ID_BASE = 4100;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        String action = intent.getAction();
        RoutineStore store = new RoutineStore(context);

        if (Intent.ACTION_BOOT_COMPLETED.equals(action) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            RoutineScheduler.rescheduleAll(context, store.loadAll());
            return;
        }
        if (!ACTION_ROUTINE_ALARM.equals(action)) return;

        List<RoutineItem> items = store.loadAll();
        // next occurrence for every enabled TIME routine (one-shot alarms)
        RoutineScheduler.rescheduleAll(context, items);

        String id = intent.getStringExtra(EXTRA_ROUTINE_ID);
        RoutineItem target = RoutineLogic.findById(items, id);
        if (target == null || !target.enabled || target.trigger() != RoutineLogic.Trigger.TIME) return;
        String today = RoutineLogic.todayKey(System.currentTimeMillis());
        if (today.equals(target.lastRunDate)) return;

        // 앱이 화면에 떠 있으면 액티비티가 직접 실행하고 lastRunDate를 갱신한다.
        if (MainActivity.notifyRoutineDue(target)) return;

        // 앱이 꺼져 있으면 알림으로 알리고, lastRunDate는 비워 두어 다음에 앱을 열 때 이어서 실행되게 한다.
        postNotification(context, target);
    }

    public static void postNotification(Context context, RoutineItem item) {
        if (context == null || item == null) return;
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "루틴 알림", NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription("예약된 AI 글래스 루틴 실행 알림");
            nm.createNotificationChannel(channel);

            Intent open = new Intent(context, MainActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            open.putExtra(EXTRA_ROUTINE_ID, item.id);
            PendingIntent pi = PendingIntent.getActivity(context, item.id.hashCode(), open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            String payload = item.actionPayload == null ? "" : item.actionPayload.trim();
            String text = "눌러서 실행: " + item.action().label()
                    + (payload.isEmpty() ? "" : " · " + payload);
            Notification.Builder builder = new Notification.Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("루틴 시각: " + item.title)
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setAutoCancel(true)
                    .setContentIntent(pi);
            nm.notify(NOTIFICATION_ID_BASE + (item.id.hashCode() & 0x0FFF), builder.build());
        } catch (Exception ignored) {
        }
    }
}
