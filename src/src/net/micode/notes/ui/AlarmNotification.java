package net.micode.notes.ui;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import net.micode.notes.R;
import net.micode.notes.data.Notes;
import net.micode.notes.tool.DataUtils;

/**
 * 便签提醒通知：渠道创建、发送与取消。
 * <p>
 * Android 10 起不允许后台直接启动界面，到点后只能发通知，由通知的 fullScreenIntent
 * （锁屏、熄屏时）或用户点击（亮屏使用中）打开 {@link AlarmAlertActivity}。
 * 通知以便签 ID 作 tag，不同便签互不覆盖。
 */
final class AlarmNotification {

    /** 通知渠道 ID */
    static final String CHANNEL_ID = "note_alarm";

    /** 通知 ID；便签之间用 tag 区分，故固定即可 */
    static final int NOTIFICATION_ID = 1;

    private AlarmNotification() {
    }

    /**
     * 创建提醒通知渠道，重复调用无副作用。
     * <p>
     * 主列表启动时就要调用：targetSdk 低于 33 的应用在 Android 13+ 上，
     * 系统会在前台界面创建首个渠道后向用户请求通知权限。
     *
     * @param context 上下文
     */
    static void createChannel(Context context) {
        // 渠道接口 API 26 才有
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                context.getString(R.string.alarm_channel_name), NotificationManager.IMPORTANCE_HIGH);
        channel.enableVibration(true);
        getManager(context).createNotificationChannel(channel);
    }

    /**
     * 发出某条便签的提醒通知。
     *
     * @param context 上下文
     * @param noteId  便签 ID，调用方需保证便签仍然可见
     */
    static void show(Context context, long noteId) {
        createChannel(context);
        PendingIntent openAlert = buildAlertIntent(context, noteId);
        String snippet = DataUtils.getFormattedSnippet(
                DataUtils.getSnippetById(context.getContentResolver(), noteId));
        Notification.Builder builder = newBuilder(context)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(context.getString(R.string.alarm_notification_title))
                .setContentText(snippet)
                .setCategory(Notification.CATEGORY_ALARM)
                .setContentIntent(openAlert)
                .setFullScreenIntent(openAlert, true)
                .setAutoCancel(true);
        getManager(context).notify(String.valueOf(noteId), NOTIFICATION_ID, builder.build());
    }

    /**
     * 取消某条便签的提醒通知。
     *
     * @param context 上下文
     * @param noteId  便签 ID
     */
    static void cancel(Context context, long noteId) {
        getManager(context).cancel(String.valueOf(noteId), NOTIFICATION_ID);
    }

    /**
     * 按系统版本创建通知构造器。
     *
     * @param context 上下文
     * @return API 26+ 绑定渠道；更低版本用优先级和默认声音振动达到同样效果
     */
    @SuppressWarnings("deprecation")
    private static Notification.Builder newBuilder(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return new Notification.Builder(context, CHANNEL_ID);
        }
        return new Notification.Builder(context)
                .setPriority(Notification.PRIORITY_MAX)
                .setDefaults(Notification.DEFAULT_ALL);
    }

    /**
     * 构造打开提醒界面的 PendingIntent。data Uri 带便签 ID，使不同便签各自独立。
     *
     * @param context 上下文
     * @param noteId  便签 ID
     * @return Activity PendingIntent
     */
    private static PendingIntent buildAlertIntent(Context context, long noteId) {
        Intent intent = new Intent(context, AlarmAlertActivity.class);
        intent.setData(ContentUris.withAppendedId(Notes.CONTENT_NOTE_URI, noteId));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getActivity(context, 0, intent, flags);
    }

    /**
     * @param context 上下文
     * @return 系统通知服务
     */
    private static NotificationManager getManager(Context context) {
        return (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
    }
}
