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
import android.content.Context;
import android.content.Intent;

/**
 * 闹钟到点广播接收器。
 * <p>
 * 便签设置提醒后，会通过 AlarmManager 注册一个指向本类的定时广播。
 * 时间到达时本接收器被触发，它并不直接展示界面，而是把收到的 Intent
 * 的目标改为 {@link AlarmAlertActivity} 并启动之，由后者负责亮屏、响铃与弹框。
 * <p>
 * 在整个应用中的位置：提醒链路的「触发」环节。注册方包括便签编辑界面的
 * 提醒设置逻辑，以及 {@link AlarmInitReceiver}（开机后重建闹钟）。
 */
public class AlarmReceiver extends BroadcastReceiver {
    /**
     * 广播回调：把闹钟广播转成启动提醒界面的请求。
     * <p>
     * Intent 中携带的 data URI（含便签 ID）被原样传递给提醒界面，
     * 因此这里只做目标替换，无需额外解析。
     *
     * @param context 广播上下文，用于启动 Activity
     * @param intent  触发的闹钟 Intent，由 AlarmManager 投递
     */
    @Override
    public void onReceive(Context context, Intent intent) {
        intent.setClass(context, AlarmAlertActivity.class);
        // 由广播（非 Activity）上下文启动界面，必须带 NEW_TASK 标志
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }
}
