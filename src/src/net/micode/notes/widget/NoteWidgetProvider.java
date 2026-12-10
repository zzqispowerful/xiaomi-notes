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

package net.micode.notes.widget;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.util.Log;
import android.widget.RemoteViews;

import net.micode.notes.R;
import net.micode.notes.data.Notes;
import net.micode.notes.data.Notes.NoteColumns;
import net.micode.notes.tool.ResourceParser;
import net.micode.notes.ui.NoteEditActivity;
import net.micode.notes.ui.NotesListActivity;

/**
 * 桌面部件（AppWidget）的抽象基类，负责把某条便签的摘要与背景显示到桌面上。
 * <p>位于 widget 层，继承 Android 的 {@link AppWidgetProvider} 接收系统广播；
 * 通过 {@link net.micode.notes.data.NotesProvider}（经 ContentResolver）按 widget_id
 * 查询便签，用 {@link ResourceParser} 把背景色编号映射为图片资源，
 * 点击后以 PendingIntent 启动 {@link NoteEditActivity} 或 {@link NotesListActivity}。
 * 具体布局、背景资源与部件类型由子类
 * {@link NoteWidgetProvider_2x} / {@link NoteWidgetProvider_4x} 通过三个抽象方法提供，
 * 这两个子类在 AndroidManifest.xml 中注册为接收 ACTION_APPWIDGET_UPDATE 的 receiver。</p>
 */
public abstract class NoteWidgetProvider extends AppWidgetProvider {
    /** 查询绑定便签时使用的列投影，顺序与下面的 COLUMN_* 下标对应 */
    public static final String [] PROJECTION = new String [] {
        NoteColumns.ID,
        NoteColumns.BG_COLOR_ID,
        NoteColumns.SNIPPET
    };

    /** PROJECTION 中便签 ID 的下标 */
    public static final int COLUMN_ID           = 0;
    /** PROJECTION 中背景色 ID 的下标 */
    public static final int COLUMN_BG_COLOR_ID  = 1;
    /** PROJECTION 中摘要文本的下标 */
    public static final int COLUMN_SNIPPET      = 2;

    /** 日志标签 */
    private static final String TAG = "NoteWidgetProvider";

    /**
     * 生命周期回调：桌面部件被用户从桌面删除时，清掉对应便签的 widget_id。
     * @param context 上下文
     * @param appWidgetIds 被删除的部件 ID 数组
     */
    @Override
    public void onDeleted(Context context, int[] appWidgetIds) {
        // 不删除便签本身，只把 widget_id 置为无效值，解除与已删部件的绑定
        ContentValues values = new ContentValues();
        values.put(NoteColumns.WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        // 一次可能删除多个同类型部件，逐个按 widget_id 更新
        for (int i = 0; i < appWidgetIds.length; i++) {
            context.getContentResolver().update(Notes.CONTENT_NOTE_URI,
                    values,
                    NoteColumns.WIDGET_ID + "=?",
                    new String[] { String.valueOf(appWidgetIds[i])});
        }
    }

    /**
     * 按 widget_id 查询绑定到该部件的便签信息。
     * <p>条件中的 PARENT_ID <> ID_TRASH_FOLER 用于排除回收站里的便签，
     * 使已移入回收站的内容不再显示在桌面上。</p>
     * @param context 上下文
     * @param widgetId 桌面部件 ID
     * @return 结果游标，正常情况下最多一行
     */
    private Cursor getNoteWidgetInfo(Context context, int widgetId) {
        return context.getContentResolver().query(Notes.CONTENT_NOTE_URI,
                PROJECTION,
                NoteColumns.WIDGET_ID + "=? AND " + NoteColumns.PARENT_ID + "<>?",
                new String[] { String.valueOf(widgetId), String.valueOf(Notes.ID_TRASH_FOLER) },
                null);
    }

    /**
     * 供子类的 onUpdate 调用的刷新入口，默认不启用隐私模式。
     * @param context 上下文
     * @param appWidgetManager 部件管理器
     * @param appWidgetIds 需要刷新的部件 ID 数组
     */
    protected void update(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        update(context, appWidgetManager, appWidgetIds, false);
    }

    /**
     * 逐个刷新桌面部件的 RemoteViews：查便签内容、设置背景与文本、绑定点击意图。
     * @param context 上下文
     * @param appWidgetManager 用于提交界面更新的部件管理器
     * @param appWidgetIds 需要刷新的部件 ID 数组
     * @param privacyMode 隐私/访客模式：为真时隐藏正文并只打开列表页
     */
    private void update(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds,
            boolean privacyMode) {
        // 系统可能一次传入多个部件 ID，彼此独立处理
        for (int i = 0; i < appWidgetIds.length; i++) {
            // 无效 ID 不处理，避免用 -1 去查数据库
            if (appWidgetIds[i] != AppWidgetManager.INVALID_APPWIDGET_ID) {
                // 先给出默认值：没有绑定便签时显示默认背景与"暂无内容"提示
                int bgId = ResourceParser.getDefaultBgId(context);
                String snippet = "";
                // 默认点击意图指向编辑界面；找到绑定便签后会被改成 ACTION_VIEW
                Intent intent = new Intent(context, NoteEditActivity.class);
                // SINGLE_TOP 避免已经在前台的编辑界面被重复创建
                intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                intent.putExtra(Notes.INTENT_EXTRA_WIDGET_ID, appWidgetIds[i]);
                intent.putExtra(Notes.INTENT_EXTRA_WIDGET_TYPE, getWidgetType());

                Cursor c = getNoteWidgetInfo(context, appWidgetIds[i]);
                if (c != null && c.moveToFirst()) {
                    // 一个 widget_id 理论上只能绑定一条便签；多于一条说明数据异常，
                    // 记日志后直接返回（此处 return 会中断整批部件的刷新）
                    if (c.getCount() > 1) {
                        Log.e(TAG, "Multiple message with same widget id:" + appWidgetIds[i]);
                        c.close();
                        return;
                    }
                    snippet = c.getString(COLUMN_SNIPPET);
                    bgId = c.getInt(COLUMN_BG_COLOR_ID);
                    // EXTRA_UID 带上便签 ID，编辑界面据此载入已有便签
                    intent.putExtra(Intent.EXTRA_UID, c.getLong(COLUMN_ID));
                    intent.setAction(Intent.ACTION_VIEW);
                } else {
                    // 未绑定便签：显示占位文案，点击则新建一篇并绑定到该部件
                    snippet = context.getResources().getString(R.string.widget_havenot_content);
                    intent.setAction(Intent.ACTION_INSERT_OR_EDIT);
                }

                if (c != null) {
                    c.close();
                }

                // RemoteViews 是跨进程交给桌面进程渲染的视图描述，布局由子类给出
                RemoteViews rv = new RemoteViews(context.getPackageName(), getLayoutId());
                rv.setImageViewResource(R.id.widget_bg_image, getBgResourceId(bgId));
                intent.putExtra(Notes.INTENT_EXTRA_BACKGROUND_ID, bgId);
                /**
                 * Generate the pending intent to start host for the widget
                 * 生成用于响应部件点击的 PendingIntent。
                 */
                PendingIntent pendingIntent = null;
                // 隐私模式下不暴露正文，点击也只进入列表页而不是具体便签
                if (privacyMode) {
                    rv.setTextViewText(R.id.widget_text,
                            context.getString(R.string.widget_under_visit_mode));
                    // 以部件 ID 作为 requestCode，保证不同部件的 PendingIntent 互不覆盖
                    pendingIntent = PendingIntent.getActivity(context, appWidgetIds[i], new Intent(
                            context, NotesListActivity.class), PendingIntent.FLAG_UPDATE_CURRENT);
                } else {
                    rv.setTextViewText(R.id.widget_text, snippet);
                    pendingIntent = PendingIntent.getActivity(context, appWidgetIds[i], intent,
                            PendingIntent.FLAG_UPDATE_CURRENT);
                }

                // 整个文本区域作为点击热区，提交本次 RemoteViews 更新
                rv.setOnClickPendingIntent(R.id.widget_text, pendingIntent);
                appWidgetManager.updateAppWidget(appWidgetIds[i], rv);
            }
        }
    }

    /**
     * 由子类给出该尺寸部件的背景图资源。
     * @param bgId 背景色编号
     * @return 对应的 drawable 资源 ID
     */
    protected abstract int getBgResourceId(int bgId);

    /**
     * 由子类给出该尺寸部件的布局。
     * @return layout 资源 ID
     */
    protected abstract int getLayoutId();

    /**
     * 由子类声明部件类型，写入点击意图供编辑界面识别尺寸。
     * @return Notes.TYPE_WIDGET_2X 或 Notes.TYPE_WIDGET_4X
     */
    protected abstract int getWidgetType();
}
