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

package net.micode.notes.model;

import android.appwidget.AppWidgetManager;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.text.TextUtils;
import android.util.Log;

import net.micode.notes.data.Notes;
import net.micode.notes.data.Notes.CallNote;
import net.micode.notes.data.Notes.DataColumns;
import net.micode.notes.data.Notes.DataConstants;
import net.micode.notes.data.Notes.NoteColumns;
import net.micode.notes.data.Notes.TextNote;
import net.micode.notes.tool.ResourceParser.NoteBgResources;


/**
 * 正在编辑的"工作便签"：编辑界面（{@link net.micode.notes.ui.NoteEditActivity}）
 * 直接操作的对象，持有界面状态的内存副本与一个 {@link Note} 变更集。
 * <p>位于 model 层中间位置：向下通过 {@link Note} 与
 * {@link net.micode.notes.data.NotesProvider} 读写数据库，向上通过
 * {@link NoteSettingChangedListener} 把背景色、提醒、清单模式、部件变化回调给界面；
 * 构造时由 loadNote/loadNoteData 从 CONTENT_NOTE_URI 与 CONTENT_DATA_URI 载入已有便签，
 * 保存时由 saveNote 触发落库。字段变化都先比对旧值，避免产生无意义的增量。</p>
 */
public class WorkingNote {
    // Note for the working note
    /** 累积本次编辑改动的变更集，保存时交给 syncNote 写回数据库 */
    private Note mNote;
    // Note Id
    /** 便签 ID；0 表示尚未在数据库中创建 */
    private long mNoteId;
    // Note content
    /** 便签正文（文本数据的 CONTENT 列） */
    private String mContent;
    // Note mode
    /** 文本模式：0 普通，{@link TextNote#MODE_CHECK_LIST} 清单模式 */
    private int mMode;

    /** 提醒时间（毫秒），0 表示未设置 */
    private long mAlertDate;

    /** 最后修改时间，用于界面显示 */
    private long mModifiedDate;

    /** 背景色资源编号 */
    private int mBgColorId;

    /** 绑定的桌面部件 ID */
    private int mWidgetId;

    /** 绑定的桌面部件类型，取值见 Notes.TYPE_WIDGET_* */
    private int mWidgetType;

    /** 所属文件夹 ID */
    private long mFolderId;

    /** 上下文，用于访问 ContentResolver 与资源 */
    private Context mContext;

    /** 日志标签 */
    private static final String TAG = "WorkingNote";

    /** 标记本便签已被删除，isWorthSaving 据此拒绝再次保存 */
    private boolean mIsDeleted;

    /** 设置项变化监听器，通常由 NoteEditActivity 实现并注册 */
    private NoteSettingChangedListener mNoteSettingStatusListener;

    /** 读取 data 表时的列投影，顺序与下面的 DATA_*_COLUMN 下标常量一一对应 */
    public static final String[] DATA_PROJECTION = new String[] {
            DataColumns.ID,
            DataColumns.CONTENT,
            DataColumns.MIME_TYPE,
            DataColumns.DATA1,
            DataColumns.DATA2,
            DataColumns.DATA3,
            DataColumns.DATA4,
    };

    /** 读取 note 表时的列投影，顺序与下面的 NOTE_*_COLUMN 下标常量一一对应 */
    public static final String[] NOTE_PROJECTION = new String[] {
            NoteColumns.PARENT_ID,
            NoteColumns.ALERTED_DATE,
            NoteColumns.BG_COLOR_ID,
            NoteColumns.WIDGET_ID,
            NoteColumns.WIDGET_TYPE,
            NoteColumns.MODIFIED_DATE
    };

    /** DATA_PROJECTION 中 data 行 ID 的下标 */
    private static final int DATA_ID_COLUMN = 0;

    /** DATA_PROJECTION 中正文 CONTENT 的下标 */
    private static final int DATA_CONTENT_COLUMN = 1;

    /** DATA_PROJECTION 中 MIME 类型的下标，用于区分文本/来电数据 */
    private static final int DATA_MIME_TYPE_COLUMN = 2;

    /** DATA_PROJECTION 中 DATA1 的下标，文本数据里表示清单模式 */
    private static final int DATA_MODE_COLUMN = 3;

    /** NOTE_PROJECTION 中父文件夹 ID 的下标 */
    private static final int NOTE_PARENT_ID_COLUMN = 0;

    /** NOTE_PROJECTION 中提醒时间的下标 */
    private static final int NOTE_ALERTED_DATE_COLUMN = 1;

    /** NOTE_PROJECTION 中背景色 ID 的下标 */
    private static final int NOTE_BG_COLOR_ID_COLUMN = 2;

    /** NOTE_PROJECTION 中桌面部件 ID 的下标 */
    private static final int NOTE_WIDGET_ID_COLUMN = 3;

    /** NOTE_PROJECTION 中桌面部件类型的下标 */
    private static final int NOTE_WIDGET_TYPE_COLUMN = 4;

    /** NOTE_PROJECTION 中修改时间的下标 */
    private static final int NOTE_MODIFIED_DATE_COLUMN = 5;

    // New note construct
    /**
     * 构造一篇全新的空便签（数据库中尚无记录）。
     * @param context 上下文
     * @param folderId 默认所属文件夹 ID
     */
    private WorkingNote(Context context, long folderId) {
        // 各字段取"尚无内容/尚无设置"的初始值，其中 mWidgetType 置为无效部件类型
        mContext = context;
        mAlertDate = 0;
        mModifiedDate = System.currentTimeMillis();
        mFolderId = folderId;
        mNote = new Note();
        mNoteId = 0;
        mIsDeleted = false;
        mMode = 0;
        mWidgetType = Notes.TYPE_WIDGET_INVALIDE;
    }

    // Existing note construct
    /**
     * 构造一篇已存在的便签，并立即从数据库载入其全部状态。
     * @param context 上下文
     * @param noteId 便签 ID
     * @param folderId 文件夹 ID 的初值，loadNote 会用数据库中的 PARENT_ID 覆盖它
     */
    private WorkingNote(Context context, long noteId, long folderId) {
        mContext = context;
        mNoteId = noteId;
        mFolderId = folderId;
        mIsDeleted = false;
        mNote = new Note();
        loadNote();
    }

    /**
     * 从 note 表载入便签自身的状态（文件夹、背景、部件、提醒、修改时间），再载入 data 内容。
     * @throws IllegalArgumentException 查询不到该 ID 对应的便签
     */
    private void loadNote() {
        // 用 CONTENT_NOTE_URI 追加 ID 走 NotesProvider 的 URI_NOTE_ITEM 分支
        Cursor cursor = mContext.getContentResolver().query(
                ContentUris.withAppendedId(Notes.CONTENT_NOTE_URI, mNoteId), NOTE_PROJECTION, null,
                null, null);

        if (cursor != null) {
            if (cursor.moveToFirst()) {
                mFolderId = cursor.getLong(NOTE_PARENT_ID_COLUMN);
                mBgColorId = cursor.getInt(NOTE_BG_COLOR_ID_COLUMN);
                mWidgetId = cursor.getInt(NOTE_WIDGET_ID_COLUMN);
                mWidgetType = cursor.getInt(NOTE_WIDGET_TYPE_COLUMN);
                mAlertDate = cursor.getLong(NOTE_ALERTED_DATE_COLUMN);
                mModifiedDate = cursor.getLong(NOTE_MODIFIED_DATE_COLUMN);
            }
            cursor.close();
        } else {
            // 便签 ID 有效却查不到行，说明数据已不一致，直接抛错而不是编辑一个空对象
            Log.e(TAG, "No note with id:" + mNoteId);
            throw new IllegalArgumentException("Unable to find note with id " + mNoteId);
        }
        loadNoteData();
    }

    /**
     * 从 data 表载入该便签的所有内容行，按 MIME 类型分派到正文/清单模式或来电数据 ID。
     * @throws IllegalArgumentException 查询不到该便签的数据游标
     */
    private void loadNoteData() {
        Cursor cursor = mContext.getContentResolver().query(Notes.CONTENT_DATA_URI, DATA_PROJECTION,
                DataColumns.NOTE_ID + "=?", new String[] {
                    String.valueOf(mNoteId)
                }, null);

        if (cursor != null) {
            if (cursor.moveToFirst()) {
                // 一条便签可能有多行 data（文本 + 来电），逐行按 mime_type 分派
                do {
                    String type = cursor.getString(DATA_MIME_TYPE_COLUMN);
                    if (DataConstants.NOTE.equals(type)) {
                        mContent = cursor.getString(DATA_CONTENT_COLUMN);
                        mMode = cursor.getInt(DATA_MODE_COLUMN);
                        mNote.setTextDataId(cursor.getLong(DATA_ID_COLUMN));
                    } else if (DataConstants.CALL_NOTE.equals(type)) {
                        // 来电数据只需记住行 ID，具体号码由列表层另行查询显示
                        mNote.setCallDataId(cursor.getLong(DATA_ID_COLUMN));
                    } else {
                        // 出现未知 MIME 类型时只记日志，不影响正文加载
                        Log.d(TAG, "Wrong note type with type:" + type);
                    }
                } while (cursor.moveToNext());
            }
            cursor.close();
        } else {
            Log.e(TAG, "No data with id:" + mNoteId);
            throw new IllegalArgumentException("Unable to find note's data with id " + mNoteId);
        }
    }

    /**
     * 工厂方法：创建一篇空白便签，并带上从桌面部件/列表传来的初始设置。
     * @param context 上下文
     * @param folderId 所属文件夹 ID
     * @param widgetId 桌面部件 ID，无部件时为 AppWidgetManager.INVALID_APPWIDGET_ID
     * @param widgetType 桌面部件类型
     * @param defaultBgColorId 默认背景色 ID
     * @return 新建的 WorkingNote（此刻尚未写入数据库）
     */
    public static WorkingNote createEmptyNote(Context context, long folderId, int widgetId,
            int widgetType, int defaultBgColorId) {
        WorkingNote note = new WorkingNote(context, folderId);
        note.setBgColorId(defaultBgColorId);
        note.setWidgetId(widgetId);
        note.setWidgetType(widgetType);
        return note;
    }

    /**
     * 工厂方法：按 ID 从数据库载入一篇已有便签。
     * @param context 上下文
     * @param id 便签 ID
     * @return 已填充内容的 WorkingNote
     */
    public static WorkingNote load(Context context, long id) {
        // folderId 传 0 作占位，构造过程中 loadNote 会用真实 PARENT_ID 覆盖
        return new WorkingNote(context, id, 0);
    }

    /**
     * 保存便签：必要时先在数据库建占位记录，再把 {@link Note} 的增量同步过去。
     * <p>synchronized 防止界面与后台同时触发保存导致 ID 与增量状态错乱。</p>
     * @return true 表示执行了保存，false 表示不值得保存或创建记录失败
     */
    public synchronized boolean saveNote() {
        // 已删除、空白新便签、无改动的旧便签都不必写数据库
        if (isWorthSaving()) {
            // 数据库中还没有记录时先申请一个自增 ID
            if (!existInDatabase()) {
                if ((mNoteId = Note.getNewNoteId(mContext, mFolderId)) == 0) {
                    Log.e(TAG, "Create new note fail with id:" + mNoteId);
                    return false;
                }
            }

            // 返回值未被检查：即便 data 增量写入失败，仍会继续通知部件刷新
            mNote.syncNote(mContext, mNoteId);

            /**
             * Update widget content if there exist any widget of this note
             * 便签绑定了有效桌面部件时，通知界面层刷新部件显示内容。
             */
            if (mWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID
                    && mWidgetType != Notes.TYPE_WIDGET_INVALIDE
                    && mNoteSettingStatusListener != null) {
                mNoteSettingStatusListener.onWidgetChanged();
            }
            return true;
        } else {
            return false;
        }
    }

    /**
     * 判断该便签是否已在数据库中拥有记录。
     * @return mNoteId 大于 0 时为 true
     */
    public boolean existInDatabase() {
        return mNoteId > 0;
    }

    /**
     * 判断是否值得写数据库：已删除的不存，空白的新便签不存，无改动的旧便签不存。
     * @return 需要保存时返回 true
     */
    private boolean isWorthSaving() {
        // 三个条件分别对应：删除标记、数据库外且无正文、数据库内且无本地改动
        if (mIsDeleted || (!existInDatabase() && TextUtils.isEmpty(mContent))
                || (existInDatabase() && !mNote.isLocalModified())) {
            return false;
        } else {
            return true;
        }
    }

    /**
     * 注册设置项变化监听器（一般由编辑界面实现）。
     * @param l 监听器，可为 null 表示取消监听
     */
    public void setOnSettingStatusChangedListener(NoteSettingChangedListener l) {
        mNoteSettingStatusListener = l;
    }

    /**
     * 设置提醒时间；值变化时才记录增量，但无论是否变化都回调界面更新闹钟状态。
     * @param date 提醒时间（毫秒），0 表示取消提醒
     * @param set 是否真的设置了闹钟，原样透传给监听器
     */
    public void setAlertDate(long date, boolean set) {
        if (date != mAlertDate) {
            mAlertDate = date;
            mNote.setNoteValue(NoteColumns.ALERTED_DATE, String.valueOf(mAlertDate));
        }
        if (mNoteSettingStatusListener != null) {
            mNoteSettingStatusListener.onClockAlertChanged(date, set);
        }
    }

    /**
     * 打上/清除删除标记，并在绑定了桌面部件时通知刷新。
     * @param mark 是否为已删除
     */
    public void markDeleted(boolean mark) {
        mIsDeleted = mark;
        if (mWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID
                && mWidgetType != Notes.TYPE_WIDGET_INVALIDE && mNoteSettingStatusListener != null) {
                mNoteSettingStatusListener.onWidgetChanged();
        }
    }

    /**
     * 设置背景色：值变了才回调界面并写入 note 表增量。
     * @param id 背景色资源编号
     */
    public void setBgColorId(int id) {
        if (id != mBgColorId) {
            mBgColorId = id;
            if (mNoteSettingStatusListener != null) {
                mNoteSettingStatusListener.onBackgroundColorChanged();
            }
            mNote.setNoteValue(NoteColumns.BG_COLOR_ID, String.valueOf(id));
        }
    }

    /**
     * 切换普通/清单模式：回调里需要新旧两个模式以便界面重排文本，再写入文本数据增量。
     * @param mode 新模式，参见 {@link TextNote#MODE_CHECK_LIST}
     */
    public void setCheckListMode(int mode) {
        if (mMode != mode) {
            if (mNoteSettingStatusListener != null) {
                mNoteSettingStatusListener.onCheckListModeChanged(mMode, mode);
            }
            mMode = mode;
            mNote.setTextData(TextNote.MODE, String.valueOf(mMode));
        }
    }

    /**
     * 设置绑定的桌面部件类型，仅在实际变化时写入增量。
     * @param type Notes.TYPE_WIDGET_* 之一
     */
    public void setWidgetType(int type) {
        if (type != mWidgetType) {
            mWidgetType = type;
            mNote.setNoteValue(NoteColumns.WIDGET_TYPE, String.valueOf(mWidgetType));
        }
    }

    /**
     * 设置绑定的桌面部件 ID，仅在实际变化时写入增量。
     * @param id AppWidget 的 ID
     */
    public void setWidgetId(int id) {
        if (id != mWidgetId) {
            mWidgetId = id;
            mNote.setNoteValue(NoteColumns.WIDGET_ID, String.valueOf(mWidgetId));
        }
    }

    /**
     * 更新编辑器中的正文，内容相同则不产生增量。
     * @param text 新的正文文本
     */
    public void setWorkingText(String text) {
        if (!TextUtils.equals(mContent, text)) {
            mContent = text;
            // 文本数据变化会经数据库触发器同步到 note 表的 SNIPPET 摘要
            mNote.setTextData(DataColumns.CONTENT, mContent);
        }
    }

    /**
     * 把便签转为通话记录便签：补上来电时间、号码两类数据，并移入通话记录文件夹。
     * @param phoneNumber 来电号码
     * @param callDate 来电时间（毫秒）
     */
    public void convertToCallNote(String phoneNumber, long callDate) {
        mNote.setCallData(CallNote.CALL_DATE, String.valueOf(callDate));
        mNote.setCallData(CallNote.PHONE_NUMBER, phoneNumber);
        mNote.setNoteValue(NoteColumns.PARENT_ID, String.valueOf(Notes.ID_CALL_RECORD_FOLDER));
    }

    /**
     * 是否设置了提醒。
     * @return 提醒时间大于 0 时为 true
     */
    public boolean hasClockAlert() {
        return (mAlertDate > 0 ? true : false);
    }

    /** @return 便签正文 */
    public String getContent() {
        return mContent;
    }

    /** @return 提醒时间（毫秒），0 表示无提醒 */
    public long getAlertDate() {
        return mAlertDate;
    }

    /** @return 最后修改时间（毫秒） */
    public long getModifiedDate() {
        return mModifiedDate;
    }

    /** @return 当前背景色对应的正文区域 drawable 资源 ID */
    public int getBgColorResId() {
        return NoteBgResources.getNoteBgResource(mBgColorId);
    }

    /** @return 背景色编号 */
    public int getBgColorId() {
        return mBgColorId;
    }

    /** @return 当前背景色对应的标题栏 drawable 资源 ID */
    public int getTitleBgResId() {
        return NoteBgResources.getNoteTitleBgResource(mBgColorId);
    }

    /** @return 文本模式（普通/清单） */
    public int getCheckListMode() {
        return mMode;
    }

    /** @return 便签 ID，0 表示尚未入库 */
    public long getNoteId() {
        return mNoteId;
    }

    /** @return 所属文件夹 ID */
    public long getFolderId() {
        return mFolderId;
    }

    /** @return 绑定的桌面部件 ID */
    public int getWidgetId() {
        return mWidgetId;
    }

    /** @return 绑定的桌面部件类型 */
    public int getWidgetType() {
        return mWidgetType;
    }

    /**
     * 设置项变化的回调接口，把 model 层的状态变化通知给编辑界面去刷新 UI/闹钟/部件。
     * <p>由 {@link net.micode.notes.ui.NoteEditActivity} 实现并通过
     * {@link #setOnSettingStatusChangedListener(NoteSettingChangedListener)} 注册。</p>
     */
    public interface NoteSettingChangedListener {
        /**
         * Called when the background color of current note has just changed
         * 背景色改变后回调，界面据此重设正文与标题栏背景。
         */
        void onBackgroundColorChanged();

        /**
         * Called when user set clock
         * 提醒设置/取消后回调，界面据此安排或取消闹钟。
         * @param date 提醒时间（毫秒）
         * @param set 是否设置了闹钟
         */
        void onClockAlertChanged(long date, boolean set);

        /**
         * Call when user create note from widget
         * 便签内容变化且绑定了桌面部件时回调，用于刷新部件显示。
         */
        void onWidgetChanged();

        /**
         * Call when switch between check list mode and normal mode
         * 清单模式与普通模式切换时回调，界面据此重排正文。
         * @param oldMode is previous mode before change
         * @param newMode is new mode
         */
        void onCheckListModeChanged(int oldMode, int newMode);
    }
}
