package net.micode.notes.ui;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import net.micode.notes.data.Notes;

/**
 * 便签提醒闹钟的唯一设置/取消入口。
 * <p>
 * 编辑界面和开机重建（{@link AlarmInitReceiver}）都走这里，保证两处构造出的
 * PendingIntent 一致，取消时才能匹配上先前注册的闹钟。
 */
final class AlarmScheduler {

    /** 广播 PendingIntent 的请求码；不同便签靠 data Uri 区分，故固定即可 */
    private static final int REQUEST_CODE_ALARM = 0;

    private AlarmScheduler() {
    }

    /**
     * 为便签设置精确闹钟，同一便签已有的闹钟会被覆盖。
     * <p>
     * 非精确的 {@code set()} 会被系统延后合批，提醒可能晚到一分钟以上。
     *
     * @param context   上下文
     * @param noteId    便签 ID
     * @param alertDate 提醒时间（毫秒时间戳）
     */
    static void schedule(Context context, long noteId, long alertDate) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        PendingIntent operation = buildPendingIntent(context, noteId);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            // 低电耗模式下也要按时唤醒
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, alertDate, operation);
        } else {
            alarmManager.setExact(AlarmManager.RTC_WAKEUP, alertDate, operation);
        }
    }

    /**
     * 取消便签的闹钟；没有设置过时什么也不做。
     *
     * @param context 上下文
     * @param noteId  便签 ID
     */
    static void cancel(Context context, long noteId) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        alarmManager.cancel(buildPendingIntent(context, noteId));
    }

    /**
     * 构造到点后发给 {@link AlarmReceiver} 的广播。
     *
     * @param context 上下文
     * @param noteId  便签 ID，写进 data Uri
     * @return 广播 PendingIntent
     */
    private static PendingIntent buildPendingIntent(Context context, long noteId) {
        Intent intent = new Intent(context, AlarmReceiver.class);
        intent.setData(ContentUris.withAppendedId(Notes.CONTENT_NOTE_URI, noteId));
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getBroadcast(context, REQUEST_CODE_ALARM, intent, flags);
    }
}
