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

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.util.Log;

import net.micode.notes.data.Notes;
import net.micode.notes.data.Notes.DataColumns;
import net.micode.notes.data.Notes.DataConstants;
import net.micode.notes.data.Notes.NoteColumns;
import net.micode.notes.data.NotesDatabaseHelper.TABLE;
import net.micode.notes.gtask.exception.ActionFailureException;

import org.json.JSONException;
import org.json.JSONObject;


/**
 * 本地 data 表中「一条数据行」的封装，配合 SqlNote 共同表示一条便签的内容。
 *
 * <p>职责：把 ContentResolver 查询出的 Cursor 一行映射为对象字段，支持从 JSON 设置内容、
 * 把内容导出为 JSON，并把「与原始值不同的字段」累积到 mDiffDataValues，最后通过 commit
 * 一次性 insert 或 update 回数据库（增量更新，避免整行覆写与无谓写库）。
 *
 * <p>主要协作类：SqlNote 持有 SqlData 列表，并在自己的 commit 中逐个调用本类 commit；
 * 列定义来自 Notes.DataColumns、Notes.DataConstants、Notes.NoteColumns 及
 * NotesDatabaseHelper.TABLE；同步层 GTaskManager 经由 SqlNote 间接使用本类；
 * 数据库创建失败时抛 ActionFailureException。
 *
 * <p>应用位置：gtask.data 包中面向本地 ContentProvider（NotesProvider）的「行映射层」，
 * 属于 Google Tasks 同步子系统读写本地数据库的末端，不直接与网络交互。
 */
public class SqlData {
    /** 日志标签，取本类简单类名。 */
    private static final String TAG = SqlData.class.getSimpleName();

    /** 哨兵值：表示尚未分配数据库行 id（一个不可能的负数，避免与合法 id 混淆）。 */
    private static final int INVALID_ID = -99999;

    /**
     * 查询 data 表时使用的列投影，顺序必须与下面 *_COLUMN 下标常量严格一致。
     * 仅取同步需要的 5 列：_id、mime_type、content、data1、data3。
     */
    public static final String[] PROJECTION_DATA = new String[] {
            DataColumns.ID, DataColumns.MIME_TYPE, DataColumns.CONTENT, DataColumns.DATA1,
            DataColumns.DATA3
    };

    // 下列常量是 Cursor 取列时用的 0 基下标，必须与 PROJECTION_DATA 的顺序一一对应。
    /** _id 列下标。 */
    public static final int DATA_ID_COLUMN = 0;

    /** mime_type 列下标。 */
    public static final int DATA_MIME_TYPE_COLUMN = 1;

    /** content 列下标。 */
    public static final int DATA_CONTENT_COLUMN = 2;

    /** data1 列下标。 */
    public static final int DATA_CONTENT_DATA_1_COLUMN = 3;

    /** data3 列下标。 */
    public static final int DATA_CONTENT_DATA_3_COLUMN = 4;

    /** 用于访问 ContentProvider 的 ContentResolver。 */
    private ContentResolver mContentResolver;

    /** 标记本对象是否代表一条「尚未插入数据库」的新记录。 */
    private boolean mIsCreate;

    /** data 表行 id。 */
    private long mDataId;

    /** mime_type 列，默认文本便签类型。 */
    private String mDataMimeType;

    /** content 列（正文文本）。 */
    private String mDataContent;

    /** data1 列，含义随 mime_type 而定（文本便签中借作清单模式标志）。 */
    private long mDataContentData1;

    /** data3 列，含义随 mime_type 而定（通话便签中借作电话号码）。 */
    private String mDataContentData3;

    /** 累积「本次内容相对原始值的差异列」，commit 时只更新或插入这些列。 */
    private ContentValues mDiffDataValues;

    /**
     * 构造一条「待新建」的空数据行：各字段取默认值，并准备空的差异集合。
     * @param context 用于取得 ContentResolver 的上下文
     */
    public SqlData(Context context) {
        mContentResolver = context.getContentResolver();
        // 新建对象尚未落库：mIsCreate 置真、id 用哨兵值，其余字段取类型默认值。
        mIsCreate = true;
        mDataId = INVALID_ID;
        mDataMimeType = DataConstants.NOTE;
        mDataContent = "";
        mDataContentData1 = 0;
        mDataContentData3 = "";
        mDiffDataValues = new ContentValues();
    }

    /**
     * 从数据库游标构造一条「已存在」的数据行，并准备空的差异集合。
     * @param context 用于取得 ContentResolver 的上下文
     * @param c 指向 data 表某一行的 Cursor（调用前需已定位到目标行）
     */
    public SqlData(Context context, Cursor c) {
        mContentResolver = context.getContentResolver();
        mIsCreate = false;
        loadFromCursor(c);
        mDiffDataValues = new ContentValues();
    }

    /**
     * 按 PROJECTION_DATA 的下标把当前 Cursor 行读入各字段。
     * @param c 已定位到目标行的 Cursor
     */
    private void loadFromCursor(Cursor c) {
        // 取列下标与 PROJECTION_DATA 一一对应，若投影顺序调整，这里必须同步调整。
        mDataId = c.getLong(DATA_ID_COLUMN);
        mDataMimeType = c.getString(DATA_MIME_TYPE_COLUMN);
        mDataContent = c.getString(DATA_CONTENT_COLUMN);
        mDataContentData1 = c.getLong(DATA_CONTENT_DATA_1_COLUMN);
        mDataContentData3 = c.getString(DATA_CONTENT_DATA_3_COLUMN);
    }

    /**
     * 用 JSON 逐字段更新本行内容，并把「相对原值发生变化的列」记录进 mDiffDataValues。
     * 新建对象会把所有列都记入差异，以便 insert 时写入完整一行；缺省字段用默认值补齐，
     * 因此调用方可以只传部分字段做局部更新。
     * @param js 含 DataColumns 各字段的 JSON
     * @throws JSONException 当 JSON 字段类型不匹配时抛出
     */
    public void setContent(JSONObject js) throws JSONException {
        // 五个字段（ID、MIME_TYPE、CONTENT、DATA1、DATA3）统一按下面模式处理：
        // 先用 has 判断字段是否存在以取默认值，再仅在「新建」或「新值 != 原值」时记入差异集合。
        // 字符串列用 equals、数值列用 != 比较，是因为一个比内容、一个比数值；
        // has 判断让只含部分字段的 JSON 也能安全更新，未给出的字段落到类型默认值。
        long dataId = js.has(DataColumns.ID) ? js.getLong(DataColumns.ID) : INVALID_ID;
        if (mIsCreate || mDataId != dataId) {
            mDiffDataValues.put(DataColumns.ID, dataId);
        }
        mDataId = dataId;

        String dataMimeType = js.has(DataColumns.MIME_TYPE) ? js.getString(DataColumns.MIME_TYPE)
                : DataConstants.NOTE;
        if (mIsCreate || !mDataMimeType.equals(dataMimeType)) {
            mDiffDataValues.put(DataColumns.MIME_TYPE, dataMimeType);
        }
        mDataMimeType = dataMimeType;

        String dataContent = js.has(DataColumns.CONTENT) ? js.getString(DataColumns.CONTENT) : "";
        if (mIsCreate || !mDataContent.equals(dataContent)) {
            mDiffDataValues.put(DataColumns.CONTENT, dataContent);
        }
        mDataContent = dataContent;

        long dataContentData1 = js.has(DataColumns.DATA1) ? js.getLong(DataColumns.DATA1) : 0;
        if (mIsCreate || mDataContentData1 != dataContentData1) {
            mDiffDataValues.put(DataColumns.DATA1, dataContentData1);
        }
        mDataContentData1 = dataContentData1;

        String dataContentData3 = js.has(DataColumns.DATA3) ? js.getString(DataColumns.DATA3) : "";
        if (mIsCreate || !mDataContentData3.equals(dataContentData3)) {
            mDiffDataValues.put(DataColumns.DATA3, dataContentData3);
        }
        mDataContentData3 = dataContentData3;
    }

    /**
     * 把本行当前内容导出为含五个字段的 JSONObject；尚未插入数据库时返回 null 并记录错误。
     * @return 内容 JSON，未落库时返回 null
     * @throws JSONException 当 JSONObject.put 出错时抛出（与调用方异常签名保持一致）
     */
    public JSONObject getContent() throws JSONException {
        // 尚未 insert 的行没有有效 id，导出无意义，直接返回 null。
        if (mIsCreate) {
            Log.e(TAG, "it seems that we haven't created this in database yet");
            return null;
        }
        JSONObject js = new JSONObject();
        js.put(DataColumns.ID, mDataId);
        js.put(DataColumns.MIME_TYPE, mDataMimeType);
        js.put(DataColumns.CONTENT, mDataContent);
        js.put(DataColumns.DATA1, mDataContentData1);
        js.put(DataColumns.DATA3, mDataContentData3);
        return js;
    }

    /**
     * 把累积的差异写回数据库：新建行执行 insert 并回读行 id；已存在行仅在有差异时执行 update。
     * validateVersion 为真时，update 附带版本条件，避免在同步期间覆盖用户的并发修改。
     * @param noteId 所属便签的 note 表 id，新建时作为 NOTE_ID 外键写入
     * @param validateVersion 是否启用版本校验
     * @param version 期望的便签版本号，作为版本校验条件
     * @throws ActionFailureException 新建后无法从返回 Uri 解析出行 id 时抛出
     */
    public void commit(long noteId, boolean validateVersion, long version) {

        // 新建分支：把差异集合整理成一行 insert，并回读数据库生成的新 id。
        if (mIsCreate) {
            // 若没有显式指定合法 id，就不要把哨兵值写进 ID 列，交给数据库自动生成自增 id。
            if (mDataId == INVALID_ID && mDiffDataValues.containsKey(DataColumns.ID)) {
                mDiffDataValues.remove(DataColumns.ID);
            }

            // data 行必须挂到所属便签下，NOTE_ID 是关联到 note 表的外键。
            mDiffDataValues.put(DataColumns.NOTE_ID, noteId);
            // 通过 ContentProvider 插入，返回 Uri 形如 content://.../data/<新行 id>。
            Uri uri = mContentResolver.insert(Notes.CONTENT_DATA_URI, mDiffDataValues);
            try {
                // 取 Uri 第 1 段路径作为新行 id；解析失败说明 insert 结果异常。
                mDataId = Long.valueOf(uri.getPathSegments().get(1));
            } catch (NumberFormatException e) {
                // 只捕获数字解析异常；拿不到 id 视为创建失败，抛 ActionFailureException 中断同步。
                Log.e(TAG, "Get note id error :" + e.toString());
                throw new ActionFailureException("create note failed");
            }
        } else {
            // 更新分支：只有存在差异列才发起 update，避免无谓写库。
            if (mDiffDataValues.size() > 0) {
                int result = 0;
                // 不校验版本：直接按行 id 更新差异列。
                if (!validateVersion) {
                    result = mContentResolver.update(ContentUris.withAppendedId(
                            Notes.CONTENT_DATA_URI, mDataId), mDiffDataValues, null, null);
                } else {
                    // 校验版本：拼一条带子查询的 WHERE，要求 noteId 这条便签的版本仍等于 version，
                    // 否则不更新，防止同步期间用户改过便签导致本地改动被远端内容覆盖。
                    result = mContentResolver.update(ContentUris.withAppendedId(
                            Notes.CONTENT_DATA_URI, mDataId), mDiffDataValues,
                            " ? in (SELECT " + NoteColumns.ID + " FROM " + TABLE.NOTE
                                    + " WHERE " + NoteColumns.VERSION + "=?)", new String[] {
                                    String.valueOf(noteId), String.valueOf(version)
                            });
                }
                // 影响行数为 0 通常意味着版本条件不满足（用户在同步期间又改过），只告警不中断。
                if (result == 0) {
                    Log.w(TAG, "there is no update. maybe user updates note when syncing");
                }
            }
        }

        // 提交完成后清空差异并标记为「已落库」，后续 setContent 会基于新值重新计算增量。
        mDiffDataValues.clear();
        mIsCreate = false;
    }

    /**
     * 返回本 data 行在数据库中的 id。
     * @return 行 id，新建且尚未提交时为 INVALID_ID
     */
    public long getId() {
        return mDataId;
    }
}
