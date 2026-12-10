/*
 * Copyright (c) 2010-2011, The MiCode Open Source Community (www.micode.net)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *        http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package net.micode.notes.ui;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;

import net.micode.notes.data.Notes;
import net.micode.notes.data.Notes.NoteColumns;


/**
 * 闹钟重建广播接收器。
 * <p>
 * 系统在开机完成、应用升级等场景会广播
 * {@code android.intent.action.BOOT_COMPLETED} / {@code MY_PACKAGE_REPLACED}，
 * 此时 AlarmManager 中已注册的闹钟全部丢失。本接收器在收到这类广播后，
 * 从数据库里把所有「提醒时间仍在未来」的便签重新注册到 AlarmManager，
 * 使提醒不会因为重启而失效。
 * <p>
 * 主要协作类：
 * <ul>
 *   <li>{@link Notes}/{@link NoteColumns}：便签数据库的表名、URI 与列名；</li>
 *   <li>{@link AlarmReceiver}：真正到点后被触发的接收器；</li>
 *   <li>{@link android.app.AlarmManager}：系统定时服务。</li>
 * </ul>
 * 在整个应用中的位置：属于提醒子系统的「恢复」环节，与
 * {@code AlarmReceiver}（触发）和便签编辑时的注册逻辑共同构成完整的提醒链路。
 */
public class AlarmInitReceiver extends BroadcastReceiver {

    /** 查询所需列：便签 ID 与提醒时间戳（毫秒） */
    private static final String [] PROJECTION = new String [] {
        NoteColumns.ID,
        NoteColumns.ALERTED_DATE
    };

    /** PROJECTION 中便签 ID 的下标 */
    private static final int COLUMN_ID                = 0;

    /** PROJECTION 中提醒时间的下标 */
    private static final int COLUMN_ALERTED_DATE      = 1;

    /**
     * 广播回调：扫描数据库并为每个未来提醒重建系统闹钟。
     *
     * @param context 广播上下文，用于获取 ContentResolver 与 AlarmManager
     * @param intent  收到的广播意图；本实现不关心具体是哪个动作
     */
    @Override
    public void onReceive(Context context, Intent intent) {
        long currentDate = System.currentTimeMillis();
        // 只取「提醒时间晚于当前时刻」的普通便签：已过期的提醒没必要再注册
        Cursor c = context.getContentResolver().query(Notes.CONTENT_NOTE_URI,
                PROJECTION,
                NoteColumns.ALERTED_DATE + ">? AND " + NoteColumns.TYPE + "=" + Notes.TYPE_NOTE,
                new String[] { String.valueOf(currentDate) },
                null);

        if (c != null) {
            if (c.moveToFirst()) {
                do {
                    long alertDate = c.getLong(COLUMN_ALERTED_DATE);
                    Intent sender = new Intent(context, AlarmReceiver.class);
                    // 把便签 ID 拼进 data URI，AlarmReceiver 靠它区分是哪条便签的提醒
                    sender.setData(ContentUris.withAppendedId(Notes.CONTENT_NOTE_URI, c.getLong(COLUMN_ID)));
                    // requestCode 固定为 0，但 PendingIntent 以 data URI 区分，故多条提醒不会互相覆盖
                    PendingIntent pendingIntent = PendingIntent.getBroadcast(context, 0, sender, 0);
                    AlarmManager alermManager = (AlarmManager) context
                            .getSystemService(Context.ALARM_SERVICE);
                    // RTC_WAKEUP：按绝对时间触发，且会唤醒设备，保证关机/休眠后依然能响铃
                    alermManager.set(AlarmManager.RTC_WAKEUP, alertDate, pendingIntent);
                } while (c.moveToNext());
            }
            c.close();
        }
    }
}
