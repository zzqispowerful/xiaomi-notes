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

package net.micode.notes.gtask.data;

import android.appwidget.AppWidgetManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.util.Log;

import net.micode.notes.data.Notes;
import net.micode.notes.data.Notes.DataColumns;
import net.micode.notes.data.Notes.NoteColumns;
import net.micode.notes.gtask.exception.ActionFailureException;
import net.micode.notes.tool.GTaskStringUtils;
import net.micode.notes.tool.ResourceParser;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;


/**
 * 本地 note 表中「一条便签或文件夹」的封装，是同步层读写本地数据库的主入口。
 *
 * <p>职责：把 ContentResolver 查询出的 Cursor 一行（或按 id 查询）映射为对象字段，
 * 内部持有一个 SqlData 列表表示该便签的多条 data 行；支持由 JSON 设置内容、把内容导出为
 * JSON，并把差异累积到 mDiffNoteValues 后通过 commit 一次性 insert 或 update 回数据库。
 * 文件夹与系统文件夹只处理 snippet、type 等少数字段，普通便签才加载 data 内容。
 *
 * <p>主要协作类：GTaskManager 在 addLocalNode、updateLocalNode、addRemoteNode、
 * updateRemoteNode 中构造本类并调用 setContent/commit；SqlData 表示其 data 子行；
 * 列定义来自 Notes.NoteColumns、Notes.DataColumns 与 GTaskStringUtils；
 * 默认值依赖 ResourceParser.getDefaultBgId 与 AppWidgetManager。
 *
 * <p>应用位置：gtask.data 包中面向 ContentProvider（NotesProvider）的「便签行映射层」，
 * 是 Google Tasks 同步子系统落地到本地数据库的末端，不直接与网络交互。
 */
public class SqlNote {
    /** 日志标签，取本类简单类名。 */
    private static final String TAG = SqlNote.class.getSimpleName();

    /** 哨兵值：表示尚未分配数据库行 id（不可能的负数）。 */
    private static final int INVALID_ID = -99999;

    /**
     * 查询 note 表时使用的列投影，顺序必须与下面 *_COLUMN 下标常量严格一致。
     * 覆盖便签的全部同步字段，以及版本、同步 id、远端 gid 等同步控制列。
     */
    public static final String[] PROJECTION_NOTE = new String[] {
            NoteColumns.ID, NoteColumns.ALERTED_DATE, NoteColumns.BG_COLOR_ID,
            NoteColumns.CREATED_DATE, NoteColumns.HAS_ATTACHMENT, NoteColumns.MODIFIED_DATE,
            NoteColumns.NOTES_COUNT, NoteColumns.PARENT_ID, NoteColumns.SNIPPET, NoteColumns.TYPE,
            NoteColumns.WIDGET_ID, NoteColumns.WIDGET_TYPE, NoteColumns.SYNC_ID,
            NoteColumns.LOCAL_MODIFIED, NoteColumns.ORIGIN_PARENT_ID, NoteColumns.GTASK_ID,
            NoteColumns.VERSION
    };

    // 下列常量是 Cursor 取列时用的 0 基下标，必须与 PROJECTION_NOTE 顺序一一对应；
    // getSyncAction 等处会直接引用它们从同步游标里读控制列。
    /** _id 列下标。 */
    public static final int ID_COLUMN = 0;

    /** alert_date 列下标。 */
    public static final int ALERTED_DATE_COLUMN = 1;

    /** bg_color_id 列下标。 */
    public static final int BG_COLOR_ID_COLUMN = 2;

    /** created_date 列下标。 */
    public static final int CREATED_DATE_COLUMN = 3;

    /** has_attachment 列下标。 */
    public static final int HAS_ATTACHMENT_COLUMN = 4;

    /** modified_date 列下标。 */
    public static final int MODIFIED_DATE_COLUMN = 5;

    /** notes_count 列下标。 */
    public static final int NOTES_COUNT_COLUMN = 6;

    /** parent_id 列下标。 */
    public static final int PARENT_ID_COLUMN = 7;

    /** snippet 列下标。 */
    public static final int SNIPPET_COLUMN = 8;

    /** type 列下标。 */
    public static final int TYPE_COLUMN = 9;

    /** widget_id 列下标。 */
    public static final int WIDGET_ID_COLUMN = 10;

    /** widget_type 列下标。 */
    public static final int WIDGET_TYPE_COLUMN = 11;

    /** sync_id 列下标，记录上次同步时远端的时间戳。 */
    public static final int SYNC_ID_COLUMN = 12;

    /** local_modified 列下标，标记本地是否有未同步改动。 */
    public static final int LOCAL_MODIFIED_COLUMN = 13;

    /** origin_parent_id 列下标。 */
    public static final int ORIGIN_PARENT_ID_COLUMN = 14;

    /** gtask_id 列下标，记录对应的远端全局 id。 */
    public static final int GTASK_ID_COLUMN = 15;

    /** version 列下标，用作乐观锁版本号。 */
    public static final int VERSION_COLUMN = 16;

    /** 上下文，供读取默认背景色等资源时使用。 */
    private Context mContext;

    /** 用于访问 ContentProvider 的 ContentResolver。 */
    private ContentResolver mContentResolver;

    /** 标记本对象是否代表一条「尚未插入数据库」的新记录。 */
    private boolean mIsCreate;

    /** note 表行 id。 */
    private long mId;

    /** 提醒日期（alert_date）。 */
    private long mAlertDate;

    /** 背景色 id（bg_color_id）。 */
    private int mBgColorId;

    /** 创建时间（created_date）。 */
    private long mCreatedDate;

    /** 是否含附件（has_attachment）。 */
    private int mHasAttachment;

    /** 最后修改时间（modified_date）。 */
    private long mModifiedDate;

    /** 所属文件夹 id（parent_id）。 */
    private long mParentId;

    /** 摘要文本：对文件夹是名称，对便签是内容预览。 */
    private String mSnippet;

    /** 类型：普通便签、文件夹或系统文件夹。 */
    private int mType;

    /** 绑定的桌面小部件 id，未绑定时为非法值哨兵。 */
    private int mWidgetId;

    /** 桌面小部件类型。 */
    private int mWidgetType;

    /** 移入临时文件夹之前的原父 id（origin_parent_id）。 */
    private long mOriginParent;

    /** 乐观锁版本号（version）。 */
    private long mVersion;

    /** 累积「本次内容相对原始值的差异列」，commit 时只更新或插入这些列。 */
    private ContentValues mDiffNoteValues;

    /** 该便签对应的全部 data 子行（SqlData 列表）。 */
    private ArrayList<SqlData> mDataList;

    /**
     * 构造一条「待新建」的普通便签：各字段取默认值，并准备空的差异集合与 data 列表。
     * @param context 用于取得 ContentResolver 与默认背景色的上下文
     */
    public SqlNote(Context context) {
        mContext = context;
        mContentResolver = context.getContentResolver();
        // 新建对象尚未落库：mIsCreate 置真、id 用哨兵值，其余字段取合理默认值。
        mIsCreate = true;
        mId = INVALID_ID;
        mAlertDate = 0;
        mBgColorId = ResourceParser.getDefaultBgId(context);
        mCreatedDate = System.currentTimeMillis();
        mHasAttachment = 0;
        mModifiedDate = System.currentTimeMillis();
        mParentId = 0;
        mSnippet = "";
        // 默认按普通便签构造；文件夹与系统文件夹由 Cursor 构造时读入真实 type 覆盖。
        mType = Notes.TYPE_NOTE;
        // 桌面小部件 id 用系统非法值哨兵，表示当前没有绑定小部件。
        mWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
        mWidgetType = Notes.TYPE_WIDGET_INVALIDE;
        mOriginParent = 0;
        mVersion = 0;
        mDiffNoteValues = new ContentValues();
        mDataList = new ArrayList<SqlData>();
    }

    /**
     * 从已定位的 Cursor 构造一条「已存在」的便签，并准备空的差异集合。
     * @param context 用于取得 ContentResolver 的上下文
     * @param c 已指向 note 表目标行的 Cursor
     */
    public SqlNote(Context context, Cursor c) {
        mContext = context;
        mContentResolver = context.getContentResolver();
        mIsCreate = false;
        loadFromCursor(c);
        mDataList = new ArrayList<SqlData>();
        // 只有普通便签才有 data 子行；文件夹不加载 data 内容。
        if (mType == Notes.TYPE_NOTE)
            loadDataContent();
        mDiffNoteValues = new ContentValues();
    }

    /**
     * 按便签 id 从数据库查询并构造一条「已存在」的便签。
     * @param context 用于取得 ContentResolver 的上下文
     * @param id 便签在 note 表中的行 id
     */
    public SqlNote(Context context, long id) {
        mContext = context;
        mContentResolver = context.getContentResolver();
        mIsCreate = false;
        loadFromCursor(id);
        mDataList = new ArrayList<SqlData>();
        // 只有普通便签才有 data 子行；文件夹不加载 data 内容。
        if (mType == Notes.TYPE_NOTE)
            loadDataContent();
        mDiffNoteValues = new ContentValues();

    }

    /**
     * 按行 id 查询 note 表并把结果读入对象；查询与关闭游标都放在 try/finally 中。
     * @param id 便签在 note 表中的行 id
     */
    private void loadFromCursor(long id) {
        Cursor c = null;
        try {
            // 用 ? 占位符按 _id 精确查询单行，避免字符串拼接查询条件。
            c = mContentResolver.query(Notes.CONTENT_NOTE_URI, PROJECTION_NOTE, "(_id=?)",
                    new String[] {
                        String.valueOf(id)
                    }, null);
            // 游标非空则移到唯一一行并读入字段；为空只告警，字段保持默认值。
            if (c != null) {
                c.moveToNext();
                loadFromCursor(c);
            } else {
                Log.w(TAG, "loadFromCursor: cursor = null");
            }
        } finally {
            // 无论成功或异常都关闭 Cursor，避免游标泄漏。
            if (c != null)
                c.close();
        }
    }

    /**
     * 按 PROJECTION_NOTE 的下标把当前 Cursor 行读入各字段。
     * @param c 已定位到目标行的 Cursor
     */
    private void loadFromCursor(Cursor c) {
        // 取列下标与 PROJECTION_NOTE 一一对应，投影顺序调整时这里必须同步调整。
        mId = c.getLong(ID_COLUMN);
        mAlertDate = c.getLong(ALERTED_DATE_COLUMN);
        mBgColorId = c.getInt(BG_COLOR_ID_COLUMN);
        mCreatedDate = c.getLong(CREATED_DATE_COLUMN);
        mHasAttachment = c.getInt(HAS_ATTACHMENT_COLUMN);
        mModifiedDate = c.getLong(MODIFIED_DATE_COLUMN);
        mParentId = c.getLong(PARENT_ID_COLUMN);
        mSnippet = c.getString(SNIPPET_COLUMN);
        mType = c.getInt(TYPE_COLUMN);
        mWidgetId = c.getInt(WIDGET_ID_COLUMN);
        mWidgetType = c.getInt(WIDGET_TYPE_COLUMN);
        mVersion = c.getLong(VERSION_COLUMN);
    }

    /**
     * 重新加载本便签的全部 data 子行到 mDataList；查询与关闭游标放在 try/finally 中。
     */
    private void loadDataContent() {
        Cursor c = null;
        // 先清空，避免重复加载时残留上一次的旧子行。
        mDataList.clear();
        try {
            // 按 note_id 外键取出属于本便签的所有 data 行。
            c = mContentResolver.query(Notes.CONTENT_DATA_URI, SqlData.PROJECTION_DATA,
                    "(note_id=?)", new String[] {
                        String.valueOf(mId)
                    }, null);
            if (c != null) {
                // 没有任何 data 行时告警并直接返回，mDataList 保持为空。
                if (c.getCount() == 0) {
                    Log.w(TAG, "it seems that the note has not data");
                    return;
                }
                // 逐行用 Cursor 构造 SqlData 并加入列表。
                while (c.moveToNext()) {
                    SqlData data = new SqlData(mContext, c);
                    mDataList.add(data);
                }
            } else {
                Log.w(TAG, "loadDataContent: cursor = null");
            }
        } finally {
            // 无论成功或异常都关闭 Cursor，避免游标泄漏。
            if (c != null)
                c.close();
        }
    }

    /**
     * 用同步内容 JSON 更新便签：按 type 分三类处理——系统文件夹忽略、文件夹只改 snippet 与
     * type、普通便签逐列更新 note 行并按 id 匹配或新建 SqlData 子行；变化都记入 mDiffNoteValues。
     * @param js 含 meta_note（普通便签还含 meta_data）的同步 JSON
     * @return 解析成功返回 true；JSON 异常时记录日志并返回 false
     */
    public boolean setContent(JSONObject js) {
        try {
            // 同步 JSON 顶层分两段：meta_note 描述 note 行，meta_data 描述其 data 子行数组。
            JSONObject note = js.getJSONObject(GTaskStringUtils.META_HEAD_NOTE);
            // 按 type 分三类：系统文件夹不允许改写；文件夹只维护少数字段；普通便签做完整更新。
            if (note.getInt(NoteColumns.TYPE) == Notes.TYPE_SYSTEM) {
                Log.w(TAG, "cannot set system folder");
            } else if (note.getInt(NoteColumns.TYPE) == Notes.TYPE_FOLDER) {
                // for folder we can only update the snnipet and type
                String snippet = note.has(NoteColumns.SNIPPET) ? note
                        .getString(NoteColumns.SNIPPET) : "";
                if (mIsCreate || !mSnippet.equals(snippet)) {
                    mDiffNoteValues.put(NoteColumns.SNIPPET, snippet);
                }
                mSnippet = snippet;

                int type = note.has(NoteColumns.TYPE) ? note.getInt(NoteColumns.TYPE)
                        : Notes.TYPE_NOTE;
                if (mIsCreate || mType != type) {
                    mDiffNoteValues.put(NoteColumns.TYPE, type);
                }
                mType = type;
            } else if (note.getInt(NoteColumns.TYPE) == Notes.TYPE_NOTE) {
                // 普通便签：先取 data 子行数组，再按下述模式逐列更新 note 行。
                JSONArray dataArray = js.getJSONArray(GTaskStringUtils.META_HEAD_DATA);
                // 下面对每个 note 列统一处理：字段存在则取 JSON 值、否则取默认值算出新值，
                // 仅在「新建」或「新值 != 原值」时把该列记入 mDiffNoteValues（增量更新）；
                // 字符串列用 equals、数值列用 != 比较，以分别比较内容或数值。
                long id = note.has(NoteColumns.ID) ? note.getLong(NoteColumns.ID) : INVALID_ID;
                if (mIsCreate || mId != id) {
                    mDiffNoteValues.put(NoteColumns.ID, id);
                }
                mId = id;

                long alertDate = note.has(NoteColumns.ALERTED_DATE) ? note
                        .getLong(NoteColumns.ALERTED_DATE) : 0;
                if (mIsCreate || mAlertDate != alertDate) {
                    mDiffNoteValues.put(NoteColumns.ALERTED_DATE, alertDate);
                }
                mAlertDate = alertDate;

                int bgColorId = note.has(NoteColumns.BG_COLOR_ID) ? note
                        .getInt(NoteColumns.BG_COLOR_ID) : ResourceParser.getDefaultBgId(mContext);
                if (mIsCreate || mBgColorId != bgColorId) {
                    mDiffNoteValues.put(NoteColumns.BG_COLOR_ID, bgColorId);
                }
                mBgColorId = bgColorId;

                long createDate = note.has(NoteColumns.CREATED_DATE) ? note
                        .getLong(NoteColumns.CREATED_DATE) : System.currentTimeMillis();
                if (mIsCreate || mCreatedDate != createDate) {
                    mDiffNoteValues.put(NoteColumns.CREATED_DATE, createDate);
                }
                mCreatedDate = createDate;

                int hasAttachment = note.has(NoteColumns.HAS_ATTACHMENT) ? note
                        .getInt(NoteColumns.HAS_ATTACHMENT) : 0;
                if (mIsCreate || mHasAttachment != hasAttachment) {
                    mDiffNoteValues.put(NoteColumns.HAS_ATTACHMENT, hasAttachment);
                }
                mHasAttachment = hasAttachment;

                long modifiedDate = note.has(NoteColumns.MODIFIED_DATE) ? note
                        .getLong(NoteColumns.MODIFIED_DATE) : System.currentTimeMillis();
                if (mIsCreate || mModifiedDate != modifiedDate) {
                    mDiffNoteValues.put(NoteColumns.MODIFIED_DATE, modifiedDate);
                }
                mModifiedDate = modifiedDate;

                long parentId = note.has(NoteColumns.PARENT_ID) ? note
                        .getLong(NoteColumns.PARENT_ID) : 0;
                if (mIsCreate || mParentId != parentId) {
                    mDiffNoteValues.put(NoteColumns.PARENT_ID, parentId);
                }
                mParentId = parentId;

                String snippet = note.has(NoteColumns.SNIPPET) ? note
                        .getString(NoteColumns.SNIPPET) : "";
                if (mIsCreate || !mSnippet.equals(snippet)) {
                    mDiffNoteValues.put(NoteColumns.SNIPPET, snippet);
                }
                mSnippet = snippet;

                int type = note.has(NoteColumns.TYPE) ? note.getInt(NoteColumns.TYPE)
                        : Notes.TYPE_NOTE;
                if (mIsCreate || mType != type) {
                    mDiffNoteValues.put(NoteColumns.TYPE, type);
                }
                mType = type;

                int widgetId = note.has(NoteColumns.WIDGET_ID) ? note.getInt(NoteColumns.WIDGET_ID)
                        : AppWidgetManager.INVALID_APPWIDGET_ID;
                if (mIsCreate || mWidgetId != widgetId) {
                    mDiffNoteValues.put(NoteColumns.WIDGET_ID, widgetId);
                }
                mWidgetId = widgetId;

                int widgetType = note.has(NoteColumns.WIDGET_TYPE) ? note
                        .getInt(NoteColumns.WIDGET_TYPE) : Notes.TYPE_WIDGET_INVALIDE;
                if (mIsCreate || mWidgetType != widgetType) {
                    mDiffNoteValues.put(NoteColumns.WIDGET_TYPE, widgetType);
                }
                mWidgetType = widgetType;

                long originParent = note.has(NoteColumns.ORIGIN_PARENT_ID) ? note
                        .getLong(NoteColumns.ORIGIN_PARENT_ID) : 0;
                if (mIsCreate || mOriginParent != originParent) {
                    mDiffNoteValues.put(NoteColumns.ORIGIN_PARENT_ID, originParent);
                }
                mOriginParent = originParent;

                // 遍历 meta_data：按每条 data 的 _id 在已有 mDataList 中找可复用的 SqlData，
                // 找不到就新建一条追加到列表，最后把该 data 的 JSON 内容写入它。
                for (int i = 0; i < dataArray.length(); i++) {
                    JSONObject data = dataArray.getJSONObject(i);
                    SqlData sqlData = null;
                    // 只有带 _id 的数据才尝试在现有子行里线性查找并复用，避免重复插入同一行。
                    if (data.has(DataColumns.ID)) {
                        long dataId = data.getLong(DataColumns.ID);
                        for (SqlData temp : mDataList) {
                            if (dataId == temp.getId()) {
                                sqlData = temp;
                            }
                        }
                    }

                    // 没有可复用的子行则新建一条加入列表。
                    if (sqlData == null) {
                        sqlData = new SqlData(mContext);
                        mDataList.add(sqlData);
                    }

                    // 由 SqlData 自行比对并累积差异，commit 时统一写库。
                    sqlData.setContent(data);
                }
            }
        } catch (JSONException e) {
            // 解析或取值出错时记录日志与堆栈，返回 false 让调用方决定是否放弃本次同步。
            Log.e(TAG, e.toString());
            e.printStackTrace();
            return false;
        }
        return true;
    }

    /**
     * 把当前便签内容导出为同步 JSON：普通便签导出全部 note 字段并附带 data 数组，
     * 文件夹与系统文件夹只导出 id、type、snippet；尚未落库或异常时返回 null。
     * @return 同步内容 JSON，未落库或异常时返回 null
     */
    public JSONObject getContent() {
        try {
            JSONObject js = new JSONObject();

            // 尚未 insert 的行没有有效 id，导出无意义，直接返回 null。
            if (mIsCreate) {
                Log.e(TAG, "it seems that we haven't created this in database yet");
                return null;
            }

            JSONObject note = new JSONObject();
            // 普通便签：写出全部 note 列，并把每条 SqlData 的内容放进 meta_data 数组。
            if (mType == Notes.TYPE_NOTE) {
                note.put(NoteColumns.ID, mId);
                note.put(NoteColumns.ALERTED_DATE, mAlertDate);
                note.put(NoteColumns.BG_COLOR_ID, mBgColorId);
                note.put(NoteColumns.CREATED_DATE, mCreatedDate);
                note.put(NoteColumns.HAS_ATTACHMENT, mHasAttachment);
                note.put(NoteColumns.MODIFIED_DATE, mModifiedDate);
                note.put(NoteColumns.PARENT_ID, mParentId);
                note.put(NoteColumns.SNIPPET, mSnippet);
                note.put(NoteColumns.TYPE, mType);
                note.put(NoteColumns.WIDGET_ID, mWidgetId);
                note.put(NoteColumns.WIDGET_TYPE, mWidgetType);
                note.put(NoteColumns.ORIGIN_PARENT_ID, mOriginParent);
                js.put(GTaskStringUtils.META_HEAD_NOTE, note);

                JSONArray dataArray = new JSONArray();
                // 逐条导出子行；getContent 返回 null 表示子行尚未落库，跳过不写入数组。
                for (SqlData sqlData : mDataList) {
                    JSONObject data = sqlData.getContent();
                    if (data != null) {
                        dataArray.put(data);
                    }
                }
                js.put(GTaskStringUtils.META_HEAD_DATA, dataArray);
            } else if (mType == Notes.TYPE_FOLDER || mType == Notes.TYPE_SYSTEM) {
                // 文件夹与系统文件夹只需三个字段即可在远端重建，不导出正文等无关列。
                note.put(NoteColumns.ID, mId);
                note.put(NoteColumns.TYPE, mType);
                note.put(NoteColumns.SNIPPET, mSnippet);
                js.put(GTaskStringUtils.META_HEAD_NOTE, note);
            }

            return js;
        } catch (JSONException e) {
            // JSON 组装出错时记录日志并走到末尾返回 null。
            Log.e(TAG, e.toString());
            e.printStackTrace();
        }
        return null;
    }

    /**
     * 设置所属文件夹 id（移动便签/文件夹时由 GTaskManager 调用）。
     * 同时更新内存字段与差异列，保证 getParentId 立即反映新值。
     * @param id 新的父文件夹 id
     */
    public void setParentId(long id) {
        mParentId = id;
        mDiffNoteValues.put(NoteColumns.PARENT_ID, id);
    }

    /**
     * 记录远端 gid 到差异列，commit 时写入 gtask_id 列。
     * @param gid 远端 Google Tasks 的全局 id
     */
    public void setGtaskId(String gid) {
        mDiffNoteValues.put(NoteColumns.GTASK_ID, gid);
    }

    /**
     * 记录同步 id 到差异列，commit 时写入 sync_id 列。
     * @param syncId 上次同步时远端的时间戳
     */
    public void setSyncId(long syncId) {
        mDiffNoteValues.put(NoteColumns.SYNC_ID, syncId);
    }

    /**
     * 把 local_modified 清零，表示本地改动已完成同步；只记入差异列，由 commit 落库。
     */
    public void resetLocalModified() {
        mDiffNoteValues.put(NoteColumns.LOCAL_MODIFIED, 0);
    }

    /**
     * 返回本便签在 note 表中的行 id。
     * @return 行 id
     */
    public long getId() {
        return mId;
    }

    /**
     * 返回所属文件夹 id。
     * @return 父文件夹 id
     */
    public long getParentId() {
        return mParentId;
    }

    /**
     * 返回摘要文本（文件夹名或便签内容预览）。
     * @return snippet 文本
     */
    public String getSnippet() {
        return mSnippet;
    }

    /**
     * 判断本对象是否为普通便签（而非文件夹或系统文件夹）。
     * @return type 为普通便签时返回 true
     */
    public boolean isNoteType() {
        return mType == Notes.TYPE_NOTE;
    }

    /**
     * 把差异写回数据库：新建便签 insert 并回读 id、随后逐个提交 data 子行；已存在便签按 id
     * （可选带版本校验）update；最后重新从数据库加载刷新内存状态，并清空差异、标记已落库。
     * @param validateVersion 更新时是否启用版本校验（防止覆盖用户并发修改）
     * @throws ActionFailureException 新建后无法从返回 Uri 解析出行 id 时抛出
     * @throws IllegalStateException 新建 id 为 0，或用非法 id 更新时抛出
     */
    public void commit(boolean validateVersion) {
        // 新建分支：差异集合整理成一行 insert。
        if (mIsCreate) {
            // 未指定合法 id 时移除哨兵值，交给数据库自增生成新 id。
            if (mId == INVALID_ID && mDiffNoteValues.containsKey(NoteColumns.ID)) {
                mDiffNoteValues.remove(NoteColumns.ID);
            }

            // 插入 note 行，返回形如 content://.../note/<新行 id> 的 Uri。
            Uri uri = mContentResolver.insert(Notes.CONTENT_NOTE_URI, mDiffNoteValues);
            try {
                // 取第 1 段路径作为新行 id；解析失败说明插入结果异常。
                mId = Long.valueOf(uri.getPathSegments().get(1));
            } catch (NumberFormatException e) {
                // 拿不到合法 id 视为创建失败，抛 ActionFailureException 中断同步。
                Log.e(TAG, "Get note id error :" + e.toString());
                throw new ActionFailureException("create note failed");
            }
            // 0 不是合法的自增 id，视为创建失败直接抛异常。
            if (mId == 0) {
                throw new IllegalStateException("Create thread id failed");
            }

            // 普通便签再逐条提交 data 子行；子行刚创建，无需版本校验，version 传占位值 -1。
            if (mType == Notes.TYPE_NOTE) {
                for (SqlData sqlData : mDataList) {
                    sqlData.commit(mId, false, -1);
                }
            }
        } else {
            // 系统文件夹用 0、-2 这类特殊 id，是合法的更新目标；其余非正 id 一律视为非法。
            if (mId <= 0 && mId != Notes.ID_ROOT_FOLDER && mId != Notes.ID_CALL_RECORD_FOLDER) {
                Log.e(TAG, "No such note");
                throw new IllegalStateException("Try to update note with invalid id");
            }
            // 仅有差异列时才发起 update，避免无谓写库。
            if (mDiffNoteValues.size() > 0) {
                // 提交前把本地版本号加 1，作为本次更新的期望版本（乐观锁）。
                mVersion ++;
                int result = 0;
                // 不校验版本：只按 id 更新差异列。
                if (!validateVersion) {
                    result = mContentResolver.update(Notes.CONTENT_NOTE_URI, mDiffNoteValues, "("
                            + NoteColumns.ID + "=?)", new String[] {
                        String.valueOf(mId)
                    });
                } else {
                    // 校验版本：附加 VERSION<=mVersion 条件，仅当库内版本未超过期望值时才更新。
                    result = mContentResolver.update(Notes.CONTENT_NOTE_URI, mDiffNoteValues, "("
                            + NoteColumns.ID + "=?) AND (" + NoteColumns.VERSION + "<=?)",
                            new String[] {
                                    String.valueOf(mId), String.valueOf(mVersion)
                            });
                }
                // 0 行受影响多为版本条件不满足（用户在同步期间改过），只告警不中断。
                if (result == 0) {
                    Log.w(TAG, "there is no update. maybe user updates note when syncing");
                }
            }

            // 普通便签再逐条提交 data 子行，版本校验标志与 version 一并透传给 SqlData.commit。
            if (mType == Notes.TYPE_NOTE) {
                for (SqlData sqlData : mDataList) {
                    sqlData.commit(mId, validateVersion, mVersion);
                }
            }
        }

        // refresh local info
        // 提交后重新查询数据库刷新内存字段（含数据库自增产生的 version 等）。
        loadFromCursor(mId);
        // 普通便签顺带刷新其 data 子行。
        if (mType == Notes.TYPE_NOTE)
            loadDataContent();

        // 清空差异并标记为「已落库」，后续 setContent 会基于新值重新计算增量。
        mDiffNoteValues.clear();
        mIsCreate = false;
    }
}
