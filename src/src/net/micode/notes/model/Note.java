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
import android.content.ContentProviderOperation;
import android.content.ContentProviderResult;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.OperationApplicationException;
import android.net.Uri;
import android.os.RemoteException;
import android.util.Log;

import net.micode.notes.data.Notes;
import net.micode.notes.data.Notes.CallNote;
import net.micode.notes.data.Notes.DataColumns;
import net.micode.notes.data.Notes.NoteColumns;
import net.micode.notes.data.Notes.TextNote;

import java.util.ArrayList;


/**
 * 一条便签在内存中的"变更集"模型：只记录相对数据库的增量，保存时再一次性写回。
 * <p>位于 model 层，主要协作对象是 {@link net.micode.notes.model.WorkingNote}
 * （它持有本类并调用 syncNote 落库）、{@link net.micode.notes.data.NotesProvider}
 * （所有写操作都走 ContentResolver）以及 {@link Notes} 中的列名常量。
 * note 表自身的字段变化放在 mNoteDiffValues，data 表中文本/来电两类内容的增量
 * 交给内部类 {@link NoteData} 管理；这样编辑界面反复修改时无需每次访问数据库。</p>
 */
public class Note {
    /** 待写回 note 表的增量列值（如背景色、提醒日期），同时充当"本地已修改"标志 */
    private ContentValues mNoteDiffValues;
    /** 待写回 data 表的两类内容增量 */
    private NoteData mNoteData;
    /** 日志标签 */
    private static final String TAG = "Note";
    /**
     * Create a new note id for adding a new note to databases
     * <p>在数据库中插入一条空的 TYPE_NOTE 记录，从而先取得自增 ID，
     * 供 {@link net.micode.notes.model.WorkingNote} 后续把内容增量同步到这个 ID 上。</p>
     * @param context 用于取得 ContentResolver 的上下文
     * @param folderId 新便签所属的文件夹 ID
     * @return 新插入记录的 ID；解析失败时返回 0
     * @throws IllegalStateException 插入返回的 ID 为 -1（数据库插入失败）
     */
    public static synchronized long getNewNoteId(Context context, long folderId) {
        // Create a new note in the database
        // 先插一条占位记录：建表默认值会补齐其余列，这里只需给出新建时必需的几个字段
        ContentValues values = new ContentValues();
        long createdTime = System.currentTimeMillis();
        values.put(NoteColumns.CREATED_DATE, createdTime);
        values.put(NoteColumns.MODIFIED_DATE, createdTime);
        values.put(NoteColumns.TYPE, Notes.TYPE_NOTE);
        // 标记为本地已修改，使后续同步能识别这条新记录
        values.put(NoteColumns.LOCAL_MODIFIED, 1);
        values.put(NoteColumns.PARENT_ID, folderId);
        Uri uri = context.getContentResolver().insert(Notes.CONTENT_NOTE_URI, values);

        // 返回的 URI 形如 content://.../note/123，取第二段得到自增 ID
        long noteId = 0;
        try {
            noteId = Long.valueOf(uri.getPathSegments().get(1));
        } catch (NumberFormatException e) {
            Log.e(TAG, "Get note id error :" + e.toString());
            noteId = 0;
        }
        // -1 是 ContentProvider 插入失败时的 ID，属于不应发生的严重状态
        if (noteId == -1) {
            throw new IllegalStateException("Wrong note id:" + noteId);
        }
        return noteId;
    }

    /** 构造一个空的变更集，代表"与数据库一致、尚无改动"的便签 */
    public Note() {
        mNoteDiffValues = new ContentValues();
        mNoteData = new NoteData();
    }

    /**
     * 记录 note 表某一列的变化，并顺带打上本地修改标志与新的修改时间。
     * @param key 列名，取自 {@link NoteColumns}
     * @param value 列值（统一以字符串形式传入 ContentValues）
     */
    public void setNoteValue(String key, String value) {
        mNoteDiffValues.put(key, value);
        // 任何字段变化都要让同步逻辑知道，并刷新列表排序用的修改时间
        mNoteDiffValues.put(NoteColumns.LOCAL_MODIFIED, 1);
        mNoteDiffValues.put(NoteColumns.MODIFIED_DATE, System.currentTimeMillis());
    }

    /**
     * 记录文本数据（正文、清单模式等）某一列的变化。
     * @param key 列名，取自 {@link DataColumns} 或 {@link TextNote}
     * @param value 列值
     */
    public void setTextData(String key, String value) {
        mNoteData.setTextData(key, value);
    }

    /**
     * 设置已存在文本数据行的 ID，使后续修改走 UPDATE 而不是 INSERT。
     * @param id data 表中的行 ID，必须大于 0
     */
    public void setTextDataId(long id) {
        mNoteData.setTextDataId(id);
    }

    /** @return 已存在文本数据行的 ID；0 表示尚未写入数据库 */
    public long getTextDataId() {
        return mNoteData.mTextDataId;
    }

    /**
     * 设置已存在来电数据行的 ID，使后续修改走 UPDATE 而不是 INSERT。
     * @param id data 表中的行 ID，必须大于 0
     */
    public void setCallDataId(long id) {
        mNoteData.setCallDataId(id);
    }

    /**
     * 记录来电数据（来电时间、号码）某一列的变化。
     * @param key 列名，取自 {@link CallNote}
     * @param value 列值
     */
    public void setCallData(String key, String value) {
        mNoteData.setCallData(key, value);
    }

    /**
     * 判断是否存在尚未写回数据库的改动。
     * @return note 表增量或 data 表增量任一非空即为 true
     */
    public boolean isLocalModified() {
        return mNoteDiffValues.size() > 0 || mNoteData.isLocalModified();
    }

    /**
     * 把累计的增量一次性写回数据库（先 note 表，再 data 表）。
     * @param context 用于取得 ContentResolver 的上下文
     * @param noteId 目标便签 ID，必须大于 0
     * @return true 表示同步成功或本就无需同步；false 表示 data 增量写入失败
     * @throws IllegalArgumentException noteId 不合法
     */
    public boolean syncNote(Context context, long noteId) {
        // 没有有效 ID 说明还没调用 getNewNoteId 建占位记录，属于调用顺序错误
        if (noteId <= 0) {
            throw new IllegalArgumentException("Wrong note id:" + noteId);
        }

        // 无改动直接成功，避免发出空的 update 与无谓通知
        if (!isLocalModified()) {
            return true;
        }

        /**
         * In theory, once data changed, the note should be updated on {@link NoteColumns#LOCAL_MODIFIED} and
         * {@link NoteColumns#MODIFIED_DATE}. For data safety, though update note fails, we also update the
         * note data info
         * 理论上数据一变，note 表的 LOCAL_MODIFIED 与 MODIFIED_DATE 就会被更新；
         * 为保险起见，即使 note 表更新失败也不中断，继续写 data 表。
         */
        if (context.getContentResolver().update(
                ContentUris.withAppendedId(Notes.CONTENT_NOTE_URI, noteId), mNoteDiffValues, null,
                null) == 0) {
            Log.e(TAG, "Update note error, should not happen");
            // Do not return, fall through
        }
        // 无论 update 是否成功都清空增量，防止同一批改动被重复提交
        mNoteDiffValues.clear();

        // data 写入失败要回报给调用方，由 WorkingNote.saveNote 决定后续处理
        if (mNoteData.isLocalModified()
                && (mNoteData.pushIntoContentResolver(context, noteId) == null)) {
            return false;
        }

        return true;
    }

    /**
     * 内部类：管理一条便签在 data 表中的两类内容增量（文本数据、来电数据）。
     * <p>与外层 {@link Note} 协作，由 syncNote 调用 pushIntoContentResolver 落库；
     * 写入时区分"首次插入"（ID 为 0，直接 insert 并记下新 ID）与"已有行"
     * （把 UPDATE 收集成 {@link ContentProviderOperation} 批量提交），
     * 依赖 {@link NotesProvider} 和 {@link DataConstants} 的 MIME 类型约定。</p>
     */
    private class NoteData {
        /** 已存在的文本数据行 ID；0 表示尚未插入 */
        private long mTextDataId;

        /** 文本数据待写回的列增量 */
        private ContentValues mTextDataValues;

        /** 已存在的来电数据行 ID；0 表示尚未插入 */
        private long mCallDataId;

        /** 来电数据待写回的列增量 */
        private ContentValues mCallDataValues;

        /** 日志标签 */
        private static final String TAG = "NoteData";

        /** 构造空的增量集合，两个数据 ID 均为 0（尚未落库） */
        public NoteData() {
            mTextDataValues = new ContentValues();
            mCallDataValues = new ContentValues();
            mTextDataId = 0;
            mCallDataId = 0;
        }

        /**
         * 判断 data 表增量是否非空。
         * @return 文本或来电增量任一非空即为 true
         */
        boolean isLocalModified() {
            return mTextDataValues.size() > 0 || mCallDataValues.size() > 0;
        }

        /**
         * 记录已存在的文本数据行 ID。
         * @param id data 表行 ID，必须大于 0
         * @throws IllegalArgumentException id 不大于 0
         */
        void setTextDataId(long id) {
            if(id <= 0) {
                throw new IllegalArgumentException("Text data id should larger than 0");
            }
            mTextDataId = id;
        }

        /**
         * 记录已存在的来电数据行 ID。
         * @param id data 表行 ID，必须大于 0
         * @throws IllegalArgumentException id 不大于 0
         */
        void setCallDataId(long id) {
            if (id <= 0) {
                throw new IllegalArgumentException("Call data id should larger than 0");
            }
            mCallDataId = id;
        }

        /**
         * 记录来电数据某列的变化，并同步标记外层 note 表为本地已修改。
         * @param key 列名
         * @param value 列值
         */
        void setCallData(String key, String value) {
            mCallDataValues.put(key, value);
            // data 变化也要让 note 表的 MODIFIED_DATE 更新，列表排序才准确
            mNoteDiffValues.put(NoteColumns.LOCAL_MODIFIED, 1);
            mNoteDiffValues.put(NoteColumns.MODIFIED_DATE, System.currentTimeMillis());
        }

        /**
         * 记录文本数据某列的变化，并同步标记外层 note 表为本地已修改。
         * @param key 列名
         * @param value 列值
         */
        void setTextData(String key, String value) {
            mTextDataValues.put(key, value);
            mNoteDiffValues.put(NoteColumns.LOCAL_MODIFIED, 1);
            mNoteDiffValues.put(NoteColumns.MODIFIED_DATE, System.currentTimeMillis());
        }

        /**
         * 把文本/来电两类增量写回 data 表：新数据直接 insert，已有数据攒成批量 update。
         * @param context 用于取得 ContentResolver 的上下文
         * @param noteId 所属便签 ID
         * @return 成功时返回该便签的 URI；插入解析失败或批量操作失败时返回 null
         * @throws IllegalArgumentException noteId 不合法
         */
        Uri pushIntoContentResolver(Context context, long noteId) {
            /**
             * Check for safety
             * 防御性检查：没有有效便签 ID 时写 data 行会产生孤儿数据。
             */
            if (noteId <= 0) {
                throw new IllegalArgumentException("Wrong note id:" + noteId);
            }

            // 已有的 UPDATE 操作集中收集，最后用 applyBatch 在一个事务中提交
            ArrayList<ContentProviderOperation> operationList = new ArrayList<ContentProviderOperation>();
            ContentProviderOperation.Builder builder = null;

            // 文本数据：无 ID 走插入并记下新 ID，有 ID 则攒一条 UPDATE
            if(mTextDataValues.size() > 0) {
                // 每行 data 都要通过 NOTE_ID 关联到所属便签
                mTextDataValues.put(DataColumns.NOTE_ID, noteId);
                if (mTextDataId == 0) {
                    // MIME 类型决定触发器是否把 CONTENT 同步到便签摘要
                    mTextDataValues.put(DataColumns.MIME_TYPE, TextNote.CONTENT_ITEM_TYPE);
                    Uri uri = context.getContentResolver().insert(Notes.CONTENT_DATA_URI,
                            mTextDataValues);
                    try {
                        // 从返回的 .../data/<id> 中取回新行 ID，后续修改才能走 UPDATE
                        setTextDataId(Long.valueOf(uri.getPathSegments().get(1)));
                    } catch (NumberFormatException e) {
                        Log.e(TAG, "Insert new text data fail with noteId" + noteId);
                        mTextDataValues.clear();
                        return null;
                    }
                } else {
                    builder = ContentProviderOperation.newUpdate(ContentUris.withAppendedId(
                            Notes.CONTENT_DATA_URI, mTextDataId));
                    builder.withValues(mTextDataValues);
                    operationList.add(builder.build());
                }
                mTextDataValues.clear();
            }

            // 来电数据与文本数据对称处理，只是 MIME 类型不同（不参与摘要同步）
            if(mCallDataValues.size() > 0) {
                mCallDataValues.put(DataColumns.NOTE_ID, noteId);
                if (mCallDataId == 0) {
                    mCallDataValues.put(DataColumns.MIME_TYPE, CallNote.CONTENT_ITEM_TYPE);
                    Uri uri = context.getContentResolver().insert(Notes.CONTENT_DATA_URI,
                            mCallDataValues);
                    try {
                        setCallDataId(Long.valueOf(uri.getPathSegments().get(1)));
                    } catch (NumberFormatException e) {
                        Log.e(TAG, "Insert new call data fail with noteId" + noteId);
                        mCallDataValues.clear();
                        return null;
                    }
                } else {
                    builder = ContentProviderOperation.newUpdate(ContentUris.withAppendedId(
                            Notes.CONTENT_DATA_URI, mCallDataId));
                    builder.withValues(mCallDataValues);
                    operationList.add(builder.build());
                }
                mCallDataValues.clear();
            }

            // 收集到的 UPDATE 一次性批量提交；两类异常都按失败处理，交由外层重试判断
            if (operationList.size() > 0) {
                try {
                    ContentProviderResult[] results = context.getContentResolver().applyBatch(
                            Notes.AUTHORITY, operationList);
                    // 结果为空或首项为空视为失败，否则返回便签 URI 表示同步完成
                    return (results == null || results.length == 0 || results[0] == null) ? null
                            : ContentUris.withAppendedId(Notes.CONTENT_NOTE_URI, noteId);
                } catch (RemoteException e) {
                    Log.e(TAG, String.format("%s: %s", e.toString(), e.getMessage()));
                    return null;
                } catch (OperationApplicationException e) {
                    Log.e(TAG, String.format("%s: %s", e.toString(), e.getMessage()));
                    return null;
                }
            }
            // 本次只发生新插入、没有攒下 UPDATE 操作时也会走到这里并返回 null，
            // 于是 syncNote 会把这次同步判为失败（尽管插入其实已成功）
            return null;
        }
    }
}
