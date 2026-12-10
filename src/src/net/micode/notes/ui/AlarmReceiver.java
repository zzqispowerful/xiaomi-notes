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

import android.content.BroadcastReceiver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;

import net.micode.notes.data.Notes;
import net.micode.notes.tool.DataUtils;

/**
 * 闹钟到点广播接收器（运行在 {@code :remote} 进程）。
 * <p>
 * 便签设置提醒后，{@link AlarmScheduler} 会在 AlarmManager 注册一个指向本类的定时广播。
 * 时间到达时本接收器发出高优先级通知，由通知打开 {@link AlarmAlertActivity} 负责亮屏、
 * 响铃与弹框。不直接启动界面，是因为 Android 10 起系统会拦截后台启动 Activity。
 * <p>
 * 在整个应用中的位置：提醒链路的「触发」环节。注册方包括便签编辑界面的
 * 提醒设置逻辑，以及 {@link AlarmInitReceiver}（开机后重建闹钟）。
 */
public class AlarmReceiver extends BroadcastReceiver {
    /** 日志标签 */
    private static final String TAG = "AlarmReceiver";

    /**
     * 广播回调：便签仍然可见时发出提醒通知。
     *
     * @param context 广播上下文
     * @param intent  触发的闹钟 Intent，data Uri 中带便签 ID
     */
    @Override
    public void onReceive(Context context, Intent intent) {
        Uri data = intent.getData();
        if (data == null) {
            Log.e(TAG, "Alarm intent without note uri");
            return;
        }
        long noteId;
        try {
            noteId = ContentUris.parseId(data);
        } catch (NumberFormatException e) {
            Log.e(TAG, "Bad note uri: " + data, e);
            return;
        }
        // 便签已删除或在回收站时不打扰用户
        if (!DataUtils.visibleInNoteDatabase(context.getContentResolver(), noteId,
                Notes.TYPE_NOTE)) {
            Log.i(TAG, "Skip alarm of invisible note " + noteId);
            return;
        }
        AlarmNotification.show(context, noteId);
        Log.i(TAG, "Alarm notification posted for note " + noteId);
    }
}
