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

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.DialogInterface.OnClickListener;
import android.content.DialogInterface.OnDismissListener;
import android.content.Intent;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Window;
import android.view.WindowManager;

import net.micode.notes.R;
import net.micode.notes.data.Notes;
import net.micode.notes.tool.DataUtils;

import java.io.IOException;


/**
 * 闹钟提醒界面。
 * <p>
 * 当某条便签设置了提醒（闹钟）且时间到达时，{@link AlarmReceiver} 发出通知，
 * 经通知的 fullScreenIntent 或用户点击打开本 Activity：屏幕亮起、循环播放闹钟铃声，
 * 并弹出对话框展示该便签内容的摘要，同时取消对应通知。用户点击「确定」关闭对话框、
 * 点击「进入便签」则跳转到 {@link NoteEditActivity} 查看或编辑原便签。
 * <p>
 * 主要协作类：
 * <ul>
 *   <li>{@link DataUtils}：查询便签摘要、判断便签是否仍然可见/未删除；</li>
 *   <li>{@link Notes}：提供便签类型常量；</li>
 *   <li>{@link AlarmReceiver}：负责在闹钟时间点发出通知；{@link AlarmNotification}：通知本身。</li>
 * </ul>
 * 在整个应用中的位置：属于 UI 层，是「提醒」功能的展示端，本身不负责
 * 定时逻辑，只负责一次提醒的呈现与音频播放。
 */
public class AlarmAlertActivity extends Activity implements OnClickListener, OnDismissListener {
    /** 触发本次提醒的便签 ID，由 Intent 的 data URI 中解析得到 */
    private long mNoteId;

    /** 便签内容摘要，超长时会被截断并追加提示文案，用于对话框正文 */
    private String mSnippet;

    /** 摘要允许显示的最大字符数，超出部分以省略提示替代 */
    private static final int SNIPPET_PREW_MAX_LEN = 60;

    /** 播放闹钟铃声的播放器；为 null 表示当前没有在播放 */
    MediaPlayer mPlayer;

    /** 当前显示的提醒对话框；切换到另一条便签的提醒时要先关掉它 */
    private AlertDialog mDialog;

    /**
     * 创建界面。
     * <p>
     * 流程：去掉标题栏 → 设置在锁屏上也可显示 → 若屏幕未亮则申请点亮并保持屏幕
     * → 交给 {@link #showAlert()} 展示本次提醒。
     *
     * @param savedInstanceState 系统保存的界面状态；本界面不使用
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 提醒界面不需要标题栏，把空间全部留给内容展示
        requestWindowFeature(Window.FEATURE_NO_TITLE);

        final Window win = getWindow();
        // 允许在锁屏状态下直接显示，保证设备锁屏时用户也能看到提醒
        win.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);

        if (!isScreenOn()) {
            // 屏幕熄灭时：点亮屏幕、常亮、允许锁屏状态下常亮，并让窗口布局延伸到装饰区
            win.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                    | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                    | WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON
                    | WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR);
        }
        showAlert();
    }

    /**
     * 本界面是 singleInstance：上一条提醒还开着时点另一条便签的通知会走到这里，
     * 需要关掉旧提醒再展示新的，否则新提醒会丢失。
     *
     * @param intent 新提醒的 Intent
     */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (mDialog != null) {
            // 先摘掉监听，避免关闭旧对话框时把整个界面结束掉
            mDialog.setOnDismissListener(null);
            mDialog.dismiss();
            mDialog = null;
        }
        stopAlarmSound();
        showAlert();
    }

    /**
     * 从 Intent 中解析便签 ID 及摘要并取消对应通知；若该便签仍存在于数据库中，
     * 则弹出操作对话框并开始播放铃声，否则直接结束界面。
     */
    private void showAlert() {
        Intent intent = getIntent();

        try {
            // 约定的 data URI 形如 content://.../note/<id>，路径段 0 是 "note"，段 1 才是便签 ID
            mNoteId = Long.valueOf(intent.getData().getPathSegments().get(1));
            // 用户已经看到提醒，通知栏里的那条没有保留的必要
            AlarmNotification.cancel(this, mNoteId);
            mSnippet = DataUtils.getSnippetById(this.getContentResolver(), mNoteId);
            // 摘要过长时截断，并拼接「更多内容请进入便签查看」之类的提示文案
            mSnippet = mSnippet.length() > SNIPPET_PREW_MAX_LEN ? mSnippet.substring(0,
                    SNIPPET_PREW_MAX_LEN) + getResources().getString(R.string.notelist_string_info)
                    : mSnippet;
        } catch (IllegalArgumentException e) {
            // URI 格式不符合约定或 ID 无法解析：说明这次启动无效，直接放弃本次提醒
            e.printStackTrace();
            return;
        }

        mPlayer = new MediaPlayer();
        // 只有便签仍然存在（未被删除、未进入回收站）时才提醒，避免为已删除的便签播放铃声
        if (DataUtils.visibleInNoteDatabase(getContentResolver(), mNoteId, Notes.TYPE_NOTE)) {
            showActionDialog();
            playAlarmSound();
        } else {
            finish();
        }
    }

    /**
     * 查询当前屏幕是否处于点亮状态。
     *
     * @return true 表示屏幕已亮；false 表示屏幕熄灭
     */
    private boolean isScreenOn() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        return pm.isScreenOn();
    }

    /**
     * 开始循环播放系统默认闹钟铃声。
     * <p>
     * 音量通道的选择遵循系统「受静音模式影响的音频流」设置：若闹钟流被设置包含
     * 在内，则沿用该设置，否则显式使用闹钟流，保证提醒足够响亮。
     * 播放过程中的各类异常只打印堆栈，不中断界面展示。
     */
    private void playAlarmSound() {
        // 取系统默认闹钟铃声；若用户未设置则可能为 null，交由 setDataSource 抛异常处理
        Uri url = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM);

        // 读取系统设置中「哪些音频流会受静音模式影响」的位掩码，取不到时默认为 0
        int silentModeStreams = Settings.System.getInt(getContentResolver(),
                Settings.System.MODE_RINGER_STREAMS_AFFECTED, 0);

        // 用位运算检查闹钟流是否在该掩码中：STREAM_ALARM 是流的编号，1 << 编号 得到该流对应的位
        if ((silentModeStreams & (1 << AudioManager.STREAM_ALARM)) != 0) {
            mPlayer.setAudioStreamType(silentModeStreams);
        } else {
            mPlayer.setAudioStreamType(AudioManager.STREAM_ALARM);
        }
        try {
            mPlayer.setDataSource(this, url);
            mPlayer.prepare();
            // 循环播放，直到用户关闭对话框才停止
            mPlayer.setLooping(true);
            mPlayer.start();
        } catch (IllegalArgumentException e) {
            // TODO Auto-generated catch block
            e.printStackTrace();
        } catch (SecurityException e) {
            // TODO Auto-generated catch block
            e.printStackTrace();
        } catch (IllegalStateException e) {
            // TODO Auto-generated catch block
            e.printStackTrace();
        } catch (IOException e) {
            // TODO Auto-generated catch block
            e.printStackTrace();
        }
    }

    /**
     * 弹出提醒对话框：标题为应用名，正文为便签摘要。
     * <p>
     * 「确定」按钮始终存在；屏幕点亮时才额外提供「进入便签」按钮，
     * 因为熄屏状态下用户通常只想快速关掉提醒，不希望在锁屏中被引导去编辑便签。
     */
    private void showActionDialog() {
        AlertDialog.Builder dialog = new AlertDialog.Builder(this);
        dialog.setTitle(R.string.app_name);
        dialog.setMessage(mSnippet);
        dialog.setPositiveButton(R.string.notealert_ok, this);
        if (isScreenOn()) {
            dialog.setNegativeButton(R.string.notealert_enter, this);
        }
        // 对话框消失（无论点击哪个按钮还是返回键）时统一回调 onDismiss，用于停止铃声并结束界面
        mDialog = dialog.show();
        mDialog.setOnDismissListener(this);
    }

    /**
     * 对话框按钮点击回调。
     *
     * @param dialog 被点击的对话框
     * @param which  被点击按钮的标识
     */
    public void onClick(DialogInterface dialog, int which) {
        switch (which) {
            case DialogInterface.BUTTON_NEGATIVE:
                // 「进入便签」：以查看模式打开编辑界面，并通过 EXTRA_UID 传入便签 ID
                Intent intent = new Intent(this, NoteEditActivity.class);
                intent.setAction(Intent.ACTION_VIEW);
                intent.putExtra(Intent.EXTRA_UID, mNoteId);
                startActivity(intent);
                break;
            default:
                // 其他按钮（如「确定」）无需额外处理，交由 onDismiss 收尾
                break;
        }
    }

    /**
     * 对话框消失回调：停止铃声并关闭本界面，避免界面残留在返回栈中。
     *
     * @param dialog 已消失的对话框
     */
    public void onDismiss(DialogInterface dialog) {
        stopAlarmSound();
        finish();
    }

    /**
     * 停止并释放播放器，防止重复提醒或资源泄漏。
     * <p>
     * 释放后把引用置为 null，配合 {@link #mPlayer} 的判空使用。
     */
    private void stopAlarmSound() {
        if (mPlayer != null) {
            mPlayer.stop();
            mPlayer.release();
            mPlayer = null;
        }
    }
}
