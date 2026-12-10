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

package net.micode.notes.data;


import android.app.SearchManager;
import android.content.ContentProvider;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Intent;
import android.content.UriMatcher;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.text.TextUtils;
import android.util.Log;

import net.micode.notes.R;
import net.micode.notes.data.Notes.DataColumns;
import net.micode.notes.data.Notes.NoteColumns;
import net.micode.notes.data.NotesDatabaseHelper.TABLE;


/**
 * 便签应用的 ContentProvider，是模型层/界面层访问数据库的唯一入口。
 * <p>在 AndroidManifest.xml 中以 authority {@link Notes#AUTHORITY} 注册，
 * 接收 content://micode_notes/... 形式的 URI，用 {@link UriMatcher} 把
 * note、note/#、data、data/#、search 与搜索建议路径分发到不同的 SQL 操作；
 * 底层数据库由 {@link NotesDatabaseHelper} 提供，字段名来自
 * {@link Notes.NoteColumns} / {@link Notes.DataColumns}。
 * 本类还负责在增删改后通过 ContentResolver.notifyChange 通知观察者刷新，
 * 并在 update 便签时递增 version 列以支持同步。</p>
 */
public class NotesProvider extends ContentProvider {
    /** URI 与整数码的匹配器，静态初始化一次供所有 CRUD 方法共用 */
    private static final UriMatcher mMatcher;

    /** 数据库助手实例，在 onCreate 中通过单例取得 */
    private NotesDatabaseHelper mHelper;

    /** 日志标签 */
    private static final String TAG = "NotesProvider";

    /** URI 码：note 表整体（目录） */
    private static final int URI_NOTE            = 1;
    /** URI 码：note 表单条记录（note/# ） */
    private static final int URI_NOTE_ITEM       = 2;
    /** URI 码：data 表整体（目录） */
    private static final int URI_DATA            = 3;
    /** URI 码：data 表单条记录（data/# ） */
    private static final int URI_DATA_ITEM       = 4;

    /** URI 码：应用内搜索（search?pattern=...） */
    private static final int URI_SEARCH          = 5;
    /** URI 码：系统搜索框的建议查询路径 */
    private static final int URI_SEARCH_SUGGEST  = 6;

    // 注册所有合法 URI 模式；'#' 匹配数字 ID，'*' 匹配任意文本（搜索词）
    static {
        mMatcher = new UriMatcher(UriMatcher.NO_MATCH);
        mMatcher.addURI(Notes.AUTHORITY, "note", URI_NOTE);
        mMatcher.addURI(Notes.AUTHORITY, "note/#", URI_NOTE_ITEM);
        mMatcher.addURI(Notes.AUTHORITY, "data", URI_DATA);
        mMatcher.addURI(Notes.AUTHORITY, "data/#", URI_DATA_ITEM);
        mMatcher.addURI(Notes.AUTHORITY, "search", URI_SEARCH);
        mMatcher.addURI(Notes.AUTHORITY, SearchManager.SUGGEST_URI_PATH_QUERY, URI_SEARCH_SUGGEST);
        // 带查询词的建议路径与不带查询词的路径都归到同一个码，由 query 里再取词
        mMatcher.addURI(Notes.AUTHORITY, SearchManager.SUGGEST_URI_PATH_QUERY + "/*", URI_SEARCH_SUGGEST);
    }

    /**
     * x'0A' represents the '\n' character in sqlite. For title and content in the search result,
     * we will trim '\n' and white space in order to show more information.
     * <p>搜索建议结果所需的投影：把列别名成 SearchManager 规定的 SUGGEST_COLUMN_* 列名，
     * 系统搜索框才能识别。x'0A' 是 SQLite 的换行符字面量，REPLACE 去掉换行再 TRIM 去空白，
     * 让建议行尽量多显示有效文字；图标、action、data 也以常量列的形式一并返回。</p>
     */
    private static final String NOTES_SEARCH_PROJECTION = NoteColumns.ID + ","
        + NoteColumns.ID + " AS " + SearchManager.SUGGEST_COLUMN_INTENT_EXTRA_DATA + ","
        + "TRIM(REPLACE(" + NoteColumns.SNIPPET + ", x'0A','')) AS " + SearchManager.SUGGEST_COLUMN_TEXT_1 + ","
        + "TRIM(REPLACE(" + NoteColumns.SNIPPET + ", x'0A','')) AS " + SearchManager.SUGGEST_COLUMN_TEXT_2 + ","
        + R.drawable.search_result + " AS " + SearchManager.SUGGEST_COLUMN_ICON_1 + ","
        + "'" + Intent.ACTION_VIEW + "' AS " + SearchManager.SUGGEST_COLUMN_INTENT_ACTION + ","
        + "'" + Notes.TextNote.CONTENT_TYPE + "' AS " + SearchManager.SUGGEST_COLUMN_INTENT_DATA;

    /**
     * 全文（实际是 SNIPPET 上的 LIKE）搜索 SQL。
     * <p>排除回收站中的便签（PARENT_ID <> ID_TRASH_FOLER），并只取 TYPE_NOTE，
     * 避免把文件夹行也当成搜索结果；'?' 由 query 里格式化成 %关键词% 后绑定。</p>
     */
    private static String NOTES_SNIPPET_SEARCH_QUERY = "SELECT " + NOTES_SEARCH_PROJECTION
        + " FROM " + TABLE.NOTE
        + " WHERE " + NoteColumns.SNIPPET + " LIKE ?"
        + " AND " + NoteColumns.PARENT_ID + "<>" + Notes.ID_TRASH_FOLER
        + " AND " + NoteColumns.TYPE + "=" + Notes.TYPE_NOTE;

    /**
     * 生命周期回调：Provider 被系统创建时取得数据库助手单例。
     * @return true 表示 Provider 初始化成功
     */
    @Override
    public boolean onCreate() {
        mHelper = NotesDatabaseHelper.getInstance(getContext());
        return true;
    }

    /**
     * 按 URI 分发查询：普通表用 SQLiteDatabase.query，搜索类 URI 用 rawQuery 执行固定搜索 SQL。
     * @param uri 目标 content URI
     * @param projection 需要返回的列；搜索类 URI 必须为 null
     * @param selection WHERE 条件；单条记录 URI 会被拼到 ID 条件之后
     * @param selectionArgs selection 中 '?' 的绑定值
     * @param sortOrder 排序；搜索类 URI 必须为 null
     * @return 结果游标；无搜索词或搜索异常时返回 null，未知 URI 时抛异常
     * @throws IllegalArgumentException 搜索类 URI 指定了 projection/sortOrder，或 URI 无法识别
     */
    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
            String sortOrder) {
        Cursor c = null;
        // 只读查询用可读数据库即可，避免不必要地申请写连接
        SQLiteDatabase db = mHelper.getReadableDatabase();
        String id = null;
        // URI 码决定查哪张表、是否追加 ID 条件、以及走不走搜索分支
        switch (mMatcher.match(uri)) {
            case URI_NOTE:
                c = db.query(TABLE.NOTE, projection, selection, selectionArgs, null, null,
                        sortOrder);
                break;
            case URI_NOTE_ITEM:
                // 路径第二段即记录 ID；与调用方 selection 用 AND 合并
                id = uri.getPathSegments().get(1);
                c = db.query(TABLE.NOTE, projection, NoteColumns.ID + "=" + id
                        + parseSelection(selection), selectionArgs, null, null, sortOrder);
                break;
            case URI_DATA:
                c = db.query(TABLE.DATA, projection, selection, selectionArgs, null, null,
                        sortOrder);
                break;
            case URI_DATA_ITEM:
                id = uri.getPathSegments().get(1);
                c = db.query(TABLE.DATA, projection, DataColumns.ID + "=" + id
                        + parseSelection(selection), selectionArgs, null, null, sortOrder);
                break;
            // 搜索与搜索建议共用一套固定投影与 SQL，因此不允许调用方自带投影和排序
            case URI_SEARCH:
            case URI_SEARCH_SUGGEST:
                if (sortOrder != null || projection != null) {
                    throw new IllegalArgumentException(
                            "do not specify sortOrder, selection, selectionArgs, or projection" + "with this query");
                }

                String searchString = null;
                // 建议路径把查询词放在路径里，应用内搜索则放在 ?pattern= 查询参数里
                if (mMatcher.match(uri) == URI_SEARCH_SUGGEST) {
                    if (uri.getPathSegments().size() > 1) {
                        searchString = uri.getPathSegments().get(1);
                    }
                } else {
                    searchString = uri.getQueryParameter("pattern");
                }

                // 没有关键词就不查询，避免 LIKE '%%' 把整张表返回
                if (TextUtils.isEmpty(searchString)) {
                    return null;
                }

                try {
                    // 拼成 %关键词% 作为 LIKE 的模糊匹配参数；%% 是转义后的字面 '%'
                    searchString = String.format("%%%s%%", searchString);
                    c = db.rawQuery(NOTES_SNIPPET_SEARCH_QUERY,
                            new String[] { searchString });
                } catch (IllegalStateException ex) {
                    // 数据库状态异常时记日志并返回空游标，不让搜索框崩溃
                    Log.e(TAG, "got exception: " + ex.toString());
                }
                break;
            default:
                throw new IllegalArgumentException("Unknown URI " + uri);
        }
        // 给游标登记通知 URI，之后该 URI 被 notifyChange 时观察者能自动重新查询
        if (c != null) {
            c.setNotificationUri(getContext().getContentResolver(), uri);
        }
        return c;
    }

    /**
     * 向 note 或 data 表插入一行，并通知相关 URI 的观察者。
     * @param uri 目标 URI，只接受 note 与 data 两个目录 URI
     * @param values 待插入的列值
     * @return 追加了新行 ID 的 URI
     * @throws IllegalArgumentException URI 不是可插入的目录 URI
     */
    @Override
    public Uri insert(Uri uri, ContentValues values) {
        SQLiteDatabase db = mHelper.getWritableDatabase();
        // dataId/noteId 分别记录被改动的具体记录 ID，用于定向通知；insertedId 是本次插入的行 ID
        long dataId = 0, noteId = 0, insertedId = 0;
        switch (mMatcher.match(uri)) {
            case URI_NOTE:
                insertedId = noteId = db.insert(TABLE.NOTE, null, values);
                break;
            case URI_DATA:
                // data 行必须携带 note_id 才能知道该通知哪条便签；缺失只记日志，不中断插入
                if (values.containsKey(DataColumns.NOTE_ID)) {
                    noteId = values.getAsLong(DataColumns.NOTE_ID);
                } else {
                    Log.d(TAG, "Wrong data format without note id:" + values.toString());
                }
                insertedId = dataId = db.insert(TABLE.DATA, null, values);
                break;
            default:
                throw new IllegalArgumentException("Unknown URI " + uri);
        }
        // Notify the note uri
        // 插入 data 会经触发器改写所属便签的摘要，因此要通知该便签的观察者刷新
        if (noteId > 0) {
            getContext().getContentResolver().notifyChange(
                    ContentUris.withAppendedId(Notes.CONTENT_NOTE_URI, noteId), null);
        }

        // Notify the data uri
        // 新增 data 行时额外通知单条 data URI，便于订阅具体数据行的观察者更新
        if (dataId > 0) {
            getContext().getContentResolver().notifyChange(
                    ContentUris.withAppendedId(Notes.CONTENT_DATA_URI, dataId), null);
        }

        return ContentUris.withAppendedId(uri, insertedId);
    }

    /**
     * 删除 note 或 data 记录；删除 data 会改变便签摘要，故额外通知 CONTENT_NOTE_URI。
     * @param uri 目标 URI
     * @param selection WHERE 条件
     * @param selectionArgs selection 中 '?' 的绑定值
     * @return 被删除的行数
     * @throws IllegalArgumentException URI 无法识别
     */
    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        int count = 0;
        String id = null;
        SQLiteDatabase db = mHelper.getWritableDatabase();
        // 标记本次删的是 data 表，决定是否需要额外通知 note 总 URI
        boolean deleteData = false;
        switch (mMatcher.match(uri)) {
            case URI_NOTE:
                // 批量删便签时强制限定 ID>0，保护负数 ID 的系统文件夹
                selection = "(" + selection + ") AND " + NoteColumns.ID + ">0 ";
                count = db.delete(TABLE.NOTE, selection, selectionArgs);
                break;
            case URI_NOTE_ITEM:
                id = uri.getPathSegments().get(1);
                /**
                 * ID that smaller than 0 is system folder which is not allowed to
                 * trash
                 * 负数（含 0）ID 是系统文件夹，不允许被删除/移入回收站，直接跳出 switch。
                 */
                long noteId = Long.valueOf(id);
                if (noteId <= 0) {
                    break;
                }
                count = db.delete(TABLE.NOTE,
                        NoteColumns.ID + "=" + id + parseSelection(selection), selectionArgs);
                break;
            case URI_DATA:
                count = db.delete(TABLE.DATA, selection, selectionArgs);
                deleteData = true;
                break;
            case URI_DATA_ITEM:
                id = uri.getPathSegments().get(1);
                count = db.delete(TABLE.DATA,
                        DataColumns.ID + "=" + id + parseSelection(selection), selectionArgs);
                deleteData = true;
                break;
            default:
                throw new IllegalArgumentException("Unknown URI " + uri);
        }
        // 只有真正删到行才发通知，避免无谓刷新
        if (count > 0) {
            // data 删除会触发摘要清空，便签列表也要跟着刷新
            if (deleteData) {
                getContext().getContentResolver().notifyChange(Notes.CONTENT_NOTE_URI, null);
            }
            getContext().getContentResolver().notifyChange(uri, null);
        }
        return count;
    }

    /**
     * 更新 note 或 data 记录；更新 note 前先递增 version 列，更新 data 后额外通知便签总 URI。
     * @param uri 目标 URI
     * @param values 要写入的列值
     * @param selection WHERE 条件
     * @param selectionArgs selection 中 '?' 的绑定值
     * @return 被更新的行数
     * @throws IllegalArgumentException URI 无法识别
     */
    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        int count = 0;
        String id = null;
        SQLiteDatabase db = mHelper.getWritableDatabase();
        // 标记本次更新的是 data 表，决定是否需要额外通知 note 总 URI
        boolean updateData = false;
        switch (mMatcher.match(uri)) {
            case URI_NOTE:
                // id 传 -1 表示按 selection 批量更新，让所有被更新行的 version 都 +1
                increaseNoteVersion(-1, selection, selectionArgs);
                count = db.update(TABLE.NOTE, values, selection, selectionArgs);
                break;
            case URI_NOTE_ITEM:
                id = uri.getPathSegments().get(1);
                increaseNoteVersion(Long.valueOf(id), selection, selectionArgs);
                count = db.update(TABLE.NOTE, values, NoteColumns.ID + "=" + id
                        + parseSelection(selection), selectionArgs);
                break;
            case URI_DATA:
                count = db.update(TABLE.DATA, values, selection, selectionArgs);
                updateData = true;
                break;
            case URI_DATA_ITEM:
                id = uri.getPathSegments().get(1);
                count = db.update(TABLE.DATA, values, DataColumns.ID + "=" + id
                        + parseSelection(selection), selectionArgs);
                updateData = true;
                break;
            default:
                throw new IllegalArgumentException("Unknown URI " + uri);
        }

        // 与 delete 对称：只在有行被更新时通知观察者
        if (count > 0) {
            // data 更新会经触发器改写摘要，便签列表需要刷新
            if (updateData) {
                getContext().getContentResolver().notifyChange(Notes.CONTENT_NOTE_URI, null);
            }
            getContext().getContentResolver().notifyChange(uri, null);
        }
        return count;
    }

    /**
     * 把调用方的 selection 拼成 " AND (...)" 片段，用于追加在 ID 条件之后。
     * @param selection 原始 WHERE 条件，可为 null 或空
     * @return 带 AND 与括号的条件片段；无条件时返回空串
     */
    private String parseSelection(String selection) {
        // 加括号是为了防止调用方条件里的 OR 与前面的 ID 条件发生优先级混淆
        return (!TextUtils.isEmpty(selection) ? " AND (" + selection + ')' : "");
    }

    /**
     * 用一条手写 UPDATE 语句把受影响便签的 version 列 +1，供同步方识别本地变更。
     * <p>因为 db.update 不支持在 SET 中做列自增，所以这里拼接 SQL 并 execSQL；
     * selection 中的 '?' 被逐个替换成 selectionArgs 的实参，故调用方条件须与参数对应。</p>
     * @param id 单条便签 ID；小于等于 0 时表示按 selection 批量更新
     * @param selection 调用方的 WHERE 条件
     * @param selectionArgs 条件中 '?' 的实参
     */
    private void increaseNoteVersion(long id, String selection, String[] selectionArgs) {
        // 预估初始容量 120，减少 StringBuilder 扩容次数
        StringBuilder sql = new StringBuilder(120);
        sql.append("UPDATE ");
        sql.append(TABLE.NOTE);
        sql.append(" SET ");
        sql.append(NoteColumns.VERSION);
        sql.append("=" + NoteColumns.VERSION + "+1 ");

        // 只有指定 ID 或自带条件时才需要 WHERE，否则会更新整张表
        if (id > 0 || !TextUtils.isEmpty(selection)) {
            sql.append(" WHERE ");
        }
        if (id > 0) {
            sql.append(NoteColumns.ID + "=" + String.valueOf(id));
        }
        if (!TextUtils.isEmpty(selection)) {
            // 有 ID 时条件要带 AND 前缀；无 ID 时直接把原条件放在 WHERE 之后
            String selectString = id > 0 ? parseSelection(selection) : selection;
            // execSQL 不走 '?' 绑定，因此把参数按顺序替换进 SQL 字符串
            for (String args : selectionArgs) {
                selectString = selectString.replaceFirst("\\?", args);
            }
            sql.append(selectString);
        }

        mHelper.getWritableDatabase().execSQL(sql.toString());
    }

    /**
     * 返回 URI 对应的 MIME 类型；本工程未实现，始终返回 null。
     * @param uri 待判断的 content URI
     * @return 恒为 null
     */
    @Override
    public String getType(Uri uri) {
        // TODO Auto-generated method stub
        return null;
    }

}
