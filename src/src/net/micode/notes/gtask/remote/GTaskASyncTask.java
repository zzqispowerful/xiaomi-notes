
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

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.AsyncTask;
import android.os.Build;

import net.micode.notes.R;
import net.micode.notes.ui.NotesListActivity;
import net.micode.notes.ui.NotesPreferenceActivity;


/**
 * 在后台线程执行一次 Google Tasks 同步，并用状态栏通知向用户反馈进度的 AsyncTask。
 * <p>
 * 位于 gtask.remote 包，是「界面 / 同步服务」与「实际同步逻辑」之间的桥梁：
 * {@link GTaskSyncService} 或设置页 {@link net.micode.notes.ui.NotesPreferenceActivity}
 * 创建本任务并调用 execute()；后台 doInBackground 把真正的登录与数据合并委托给单例
 * {@link GTaskManager#sync}，期间用 publishProgess 推送进度文字，由 onProgressUpdate
 * 刷新通知并转发广播；结束后 onPostExecute 按结果码显示结果通知、记录同步时间并回调监听器。
 * </p>
 * <p>AsyncTask 三个泛型：Params=Void（无入参）、Progress=String（进度文字）、Result=Integer（结果状态码）。</p>
 */
public class GTaskASyncTask extends AsyncTask<Void, String, Integer> {

    // 同步通知的固定 id；复用同一 id 可让后续 notify 更新同一条通知而不是不断叠加
    private static int GTASK_SYNC_NOTIFICATION_ID = 5234235;

    // Android 8.0+ 通知渠道 id，所有同步通知都归到这个渠道
    private static final String SYNC_CHANNEL_ID = "gtask_sync";

    /**
     * 同步结束后的回调接口，供调用方（如 GTaskSyncService）在任务收尾时得到通知。
     */
    public interface OnCompleteListener {
        /** 同步流程（成功 / 失败 / 取消）结束后的回调。 */
        void onComplete();
    }

    // 上下文：通常是发起同步的 Activity，或承载同步的 GTaskSyncService
    private Context mContext;

    // 系统通知服务，用于创建渠道与发出 / 更新通知
    private NotificationManager mNotifiManager;

    // 同步逻辑的真正执行者（全局单例）
    private GTaskManager mTaskManager;

    // 同步完成回调，允许为 null（表示无需回调）
    private OnCompleteListener mOnCompleteListener;

    /**
     * 构造一次同步任务：保存上下文、取出通知服务，并拿到 GTaskManager 单例。
     *
     * @param context  用于取系统服务、读字符串资源、发通知；若为 GTaskSyncService 还会转发进度广播
     * @param listener 同步结束回调，可为 null
     */
    public GTaskASyncTask(Context context, OnCompleteListener listener) {
        mContext = context;
        mOnCompleteListener = listener;
        mNotifiManager = (NotificationManager) mContext
                .getSystemService(Context.NOTIFICATION_SERVICE);
        mTaskManager = GTaskManager.getInstance();
    }

    /** 转发取消请求：把取消标志透传给 {@link GTaskManager}，由后台流程自行检查并尽早退出。 */
    public void cancelSync() {
        mTaskManager.cancelSync();
    }

    /**
     * 由后台同步过程发布一段进度文字（方法名沿用源码拼写 publishProgess）。
     *
     * @param message 要显示在通知 / 广播中的进度文字
     */
    public void publishProgess(String message) {
        // AsyncTask.publishProgress 接收可变参数，这里把单条进度文字包成 String[] 再转发
        publishProgress(new String[] {
            message
        });
    }

    /**
     * 构造并发出（或更新）一条同步状态通知。
     *
     * @param tickerId 状态栏提示文字的资源 id；成功时用 R.string.ticker_success，
     *                 点击通知进入笔记列表，其余情况进入同步设置页
     * @param content  通知正文文字
     */
    private void showNotification(int tickerId, String content) {
        PendingIntent pendingIntent;
        // 同步未成功时点通知进同步设置页，成功时进笔记列表页
        if (tickerId != R.string.ticker_success) {
            pendingIntent = PendingIntent.getActivity(mContext, 0, new Intent(mContext,
                    NotesPreferenceActivity.class), 0);

        } else {
            pendingIntent = PendingIntent.getActivity(mContext, 0, new Intent(mContext,
                    NotesListActivity.class), 0);
        }
        Notification.Builder builder = new Notification.Builder(mContext)
                .setSmallIcon(R.drawable.notification)
                .setTicker(mContext.getString(tickerId))
                .setContentTitle(mContext.getString(R.string.app_name))
                .setContentText(content)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true);
        // Android 8.0 起通知必须归属一个渠道，否则会被系统直接丢弃
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            mNotifiManager.createNotificationChannel(new NotificationChannel(SYNC_CHANNEL_ID,
                    mContext.getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW));
            builder.setChannelId(SYNC_CHANNEL_ID);
        }
        // 用固定 id 发出通知：id 相同时系统会更新原通知，而不是再新增一条
        mNotifiManager.notify(GTASK_SYNC_NOTIFICATION_ID, builder.build());
    }

    @Override
    /**
     * 后台线程入口：先发布「正在登录」进度，再把同步整体委托给 GTaskManager。
     *
     * @param unused AsyncTask 要求的入参，本任务不使用
     * @return 同步结果状态码，取值见 {@link GTaskManager} 的 STATE_* 常量
     */
    protected Integer doInBackground(Void... unused) {
        publishProgess(mContext.getString(R.string.sync_progress_login, NotesPreferenceActivity
                .getSyncAccountName(mContext)));
        return mTaskManager.sync(mContext, this);
    }

    @Override
    /**
     * 主线程回调：用最新进度刷新通知；若上下文是同步服务，再转发一条进度广播。
     *
     * @param progress publishProgress 传来的文字数组，这里取第 0 项
     */
    protected void onProgressUpdate(String... progress) {
        showNotification(R.string.ticker_syncing, progress[0]);
        // 由 Service 发起同步时额外发广播，界面可据此实时显示进度文字
        if (mContext instanceof GTaskSyncService) {
            ((GTaskSyncService) mContext).sendBroadcast(progress[0]);
        }
    }

    @Override
    /**
     * 主线程回调：按结果码显示「成功 / 网络错误 / 内部错误 / 已取消」通知，
     * 成功时记录上次同步时间，最后在独立线程触发完成回调以免阻塞 UI。
     *
     * @param result doInBackground 返回的同步结果状态码
     */
    protected void onPostExecute(Integer result) {
        // 依据状态码分别给出结果通知；只有成功才把「上次同步时间」落盘
        if (result == GTaskManager.STATE_SUCCESS) {
            showNotification(R.string.ticker_success, mContext.getString(
                    R.string.success_sync_account, mTaskManager.getSyncAccount()));
            // 记录本次成功同步的时间，供设置页展示「上次同步」
            NotesPreferenceActivity.setLastSyncTime(mContext, System.currentTimeMillis());
        } else if (result == GTaskManager.STATE_NETWORK_ERROR) {
            showNotification(R.string.ticker_fail, mContext.getString(R.string.error_sync_network));
        } else if (result == GTaskManager.STATE_INTERNAL_ERROR) {
            showNotification(R.string.ticker_fail, mContext.getString(R.string.error_sync_internal));
        } else if (result == GTaskManager.STATE_SYNC_CANCELLED) {
            showNotification(R.string.ticker_cancel, mContext
                    .getString(R.string.error_sync_cancelled));
        }
        // 完成回调放到单独线程执行，避免回调中的耗时操作卡住 UI 线程
        if (mOnCompleteListener != null) {
            new Thread(new Runnable() {

                /** 在独立线程里调用完成监听器的 onComplete()。 */
                public void run() {
                    mOnCompleteListener.onComplete();
                }
            }).start();
        }
    }
}
