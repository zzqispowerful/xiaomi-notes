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

package net.micode.notes.gtask.remote;

import android.app.Activity;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;

/**
 * 在后台承载一次 Google Tasks 同步的 Service，并对外广播同步状态 / 进度。
 * <p>
 * 位于 gtask.remote 包，是同步功能的入口：界面通过静态方法
 * {@link #startSync(Activity)} / {@link #cancelSync(Context)} 发送带 action 的 Intent 启动本服务，
 * 服务再创建 {@link GTaskASyncTask} 真正执行同步。同步期间用静态字段保存唯一任务与进度，
 * 并经 sendBroadcast 发出自定义广播，界面可用 {@link #isSyncing()} /
 * {@link #getProgressString()} 查询当前状态。
 * </p>
 */
public class GTaskSyncService extends Service {
    // Intent extra 的键名，携带本次请求的动作类型（开始 / 取消）
    public final static String ACTION_STRING_NAME = "sync_action_type";

    // 动作取值：开始一次同步
    public final static int ACTION_START_SYNC = 0;

    // 动作取值：取消正在进行的同步
    public final static int ACTION_CANCEL_SYNC = 1;

    // 无效 / 缺省动作：作为 bundle.getInt 的默认值，命中即忽略
    public final static int ACTION_INVALID = 2;

    // 同步状态广播的 action 字符串，界面据此注册 BroadcastReceiver
    public final static String GTASK_SERVICE_BROADCAST_NAME = "net.micode.notes.gtask.remote.gtask_sync_service";

    // 广播 extra 键：当前是否正在同步（boolean）
    public final static String GTASK_SERVICE_BROADCAST_IS_SYNCING = "isSyncing";

    // 广播 extra 键：当前进度文字（String）
    public final static String GTASK_SERVICE_BROADCAST_PROGRESS_MSG = "progressMsg";

    // 当前唯一的同步 AsyncTask；为 null 表示空闲。用静态字段，服务重建后仍能判断是否忙
    private static GTaskASyncTask mSyncTask = null;

    // 最近一次进度文字，静态保存供界面随时读取
    private static String mSyncProgress = "";

    /**
     * 真正启动同步：仅在空闲（mSyncTask == null）时创建 GTaskASyncTask 并执行，避免重复发起；
     * 完成回调里清空任务引用、发广播并停止服务。
     */
    private void startSync() {
        // 仅在空闲时启动：静态 mSyncTask 同时充当「是否正在同步」的标志，避免重复发起
        if (mSyncTask == null) {
            // 注册完成监听：结束时置空任务引用并停止服务，避免服务长期空转
            mSyncTask = new GTaskASyncTask(this, new GTaskASyncTask.OnCompleteListener() {
                /** 同步任务结束：释放引用、广播结束状态并停止服务。 */
                public void onComplete() {
                    mSyncTask = null;
                    sendBroadcast("");
                    stopSelf();
                }
            });
            sendBroadcast("");
            mSyncTask.execute();
        }
    }

    /** 把取消请求转发给当前的同步任务（若存在）。 */
    private void cancelSync() {
        if (mSyncTask != null) {
            mSyncTask.cancelSync();
        }
    }

    @Override
    /** 服务创建时把任务引用复位为空闲状态。 */
    public void onCreate() {
        mSyncTask = null;
    }

    @Override
    /**
     * 处理启动 Intent：从 extras 取出动作类型，分发到「开始 / 取消同步」。
     *
     * @param intent  携带 ACTION_STRING_NAME 动作的 Intent；系统重启服务时为 null
     * @param flags   启动标志，本服务未使用
     * @param startId 本次启动的唯一 id，本服务未使用
     * @return 有合法动作时返回 START_STICKY（被回收后尽量重启）；intent 为 null 时返回
     *         START_NOT_STICKY；否则交给父类默认实现
     */
    public int onStartCommand(Intent intent, int flags, int startId) {
        // START_STICKY 的服务被系统杀掉后重启时收不到原 Intent，没有可执行的动作，直接停止
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        Bundle bundle = intent.getExtras();
        // 只处理带约定动作 extra 的 Intent；其余回退到 Service 父类默认行为
        if (bundle != null && bundle.containsKey(ACTION_STRING_NAME)) {
            // 按动作类型分发：开始 / 取消，ACTION_INVALID 等其它值一律忽略
            switch (bundle.getInt(ACTION_STRING_NAME, ACTION_INVALID)) {
                case ACTION_START_SYNC:
                    startSync();
                    break;
                case ACTION_CANCEL_SYNC:
                    cancelSync();
                    break;
                default:
                    break;
            }
            // 返回 START_STICKY：同步中途服务被系统回收后，希望系统之后尝试重启它
            return START_STICKY;
        }
        // 没有合法动作时，交给 Service 父类默认处理
        return super.onStartCommand(intent, flags, startId);
    }

    @Override
    /** 系统内存紧张时取消正在进行的同步，主动让出资源。 */
    public void onLowMemory() {
        if (mSyncTask != null) {
            mSyncTask.cancelSync();
        }
    }

    /**
     * 本服务不提供绑定，始终返回 null。
     *
     * @param intent 绑定请求，未使用
     * @return 恒为 null
     */
    public IBinder onBind(Intent intent) {
        return null;
    }

    /**
     * 记录并广播当前同步进度：携带「是否同步中」与进度文字两个 extra。
     *
     * @param msg 进度文字；传空串通常表示同步开始或结束时的状态刷新
     */
    public void sendBroadcast(String msg) {
        mSyncProgress = msg;
        Intent intent = new Intent(GTASK_SERVICE_BROADCAST_NAME);
        // 用 mSyncTask 是否为 null 直接反映「当前是否正在同步」
        intent.putExtra(GTASK_SERVICE_BROADCAST_IS_SYNCING, mSyncTask != null);
        intent.putExtra(GTASK_SERVICE_BROADCAST_PROGRESS_MSG, msg);
        sendBroadcast(intent);
    }

    /**
     * 供界面调用的便捷入口：先记录当前 Activity（供取 authToken 用），
     * 再以「开始同步」动作启动本服务。
     *
     * @param activity 发起同步的界面，也作为取账号令牌的上下文
     */
    public static void startSync(Activity activity) {
        GTaskManager.getInstance().setActivityContext(activity);
        Intent intent = new Intent(activity, GTaskSyncService.class);
        intent.putExtra(GTaskSyncService.ACTION_STRING_NAME, GTaskSyncService.ACTION_START_SYNC);
        activity.startService(intent);
    }

    /**
     * 供界面调用的便捷入口：以「取消同步」动作启动本服务。
     *
     * @param context 发起取消的上下文
     */
    public static void cancelSync(Context context) {
        Intent intent = new Intent(context, GTaskSyncService.class);
        intent.putExtra(GTaskSyncService.ACTION_STRING_NAME, GTaskSyncService.ACTION_CANCEL_SYNC);
        context.startService(intent);
    }

    /**
     * @return 当前是否正在同步（静态任务引用是否非 null）
     */
    public static boolean isSyncing() {
        return mSyncTask != null;
    }

    /**
     * @return 最近一次广播的进度文字
     */
    public static String getProgressString() {
        return mSyncProgress;
    }
}
