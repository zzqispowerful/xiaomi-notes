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

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

import net.micode.notes.data.Notes.DataColumns;
import net.micode.notes.data.Notes.DataConstants;
import net.micode.notes.data.Notes.NoteColumns;


/**
 * 便签应用的 SQLite 数据库助手（单例），负责建库、建表、建索引与触发器，以及版本升级。
 * <p>位于数据层最底层之上：由 {@link NotesProvider} 通过
 * {@link #getInstance(android.content.Context)} 取得实例并拿到可读/可写数据库；
 * 表结构、列名全部引用 {@link Notes.NoteColumns} / {@link Notes.DataColumns}；
 * 大量业务规则（文件夹计数、摘要同步、回收站级联）不写在 Java 代码里，而是交给
 * 本类创建的 SQLite 触发器自动维护，因此 model 与 ui 层只需做普通的增删改查。</p>
 */
public class NotesDatabaseHelper extends SQLiteOpenHelper {
    /** 数据库文件名 */
    private static final String DB_NAME = "note.db";

    /** 当前数据库版本号；onUpgrade 按 1->2->3->4 逐级迁移到该版本 */
    private static final int DB_VERSION = 4;

    /** 数据库表名常量，供建表 SQL、触发器和 {@link NotesProvider} 共用 */
    public interface TABLE {
        /** 便签与文件夹共用的主表 */
        public static final String NOTE = "note";

        /** 便签内容数据表，通过 note_id 关联 note 表 */
        public static final String DATA = "data";
    }

    /** 日志标签 */
    private static final String TAG = "NotesDatabaseHelper";

    /** 进程内唯一实例，由 getInstance 懒初始化 */
    private static NotesDatabaseHelper mInstance;

    /**
     * 建 note 表的 SQL。便签和文件夹同表，用 type 区分；
     * created_date / modified_date 的默认值 (strftime('%s','now') * 1000) 把 SQLite 的
     * 秒级时间戳换算成 Java 使用的毫秒时间戳；widget_type 默认 -1 表示未绑定桌面部件。
     */
    private static final String CREATE_NOTE_TABLE_SQL =
        "CREATE TABLE " + TABLE.NOTE + "(" +
            NoteColumns.ID + " INTEGER PRIMARY KEY," +
            NoteColumns.PARENT_ID + " INTEGER NOT NULL DEFAULT 0," +
            NoteColumns.ALERTED_DATE + " INTEGER NOT NULL DEFAULT 0," +
            NoteColumns.BG_COLOR_ID + " INTEGER NOT NULL DEFAULT 0," +
            NoteColumns.CREATED_DATE + " INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000)," +
            NoteColumns.HAS_ATTACHMENT + " INTEGER NOT NULL DEFAULT 0," +
            NoteColumns.MODIFIED_DATE + " INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000)," +
            NoteColumns.NOTES_COUNT + " INTEGER NOT NULL DEFAULT 0," +
            NoteColumns.SNIPPET + " TEXT NOT NULL DEFAULT ''," +
            NoteColumns.TYPE + " INTEGER NOT NULL DEFAULT 0," +
            NoteColumns.WIDGET_ID + " INTEGER NOT NULL DEFAULT 0," +
            NoteColumns.WIDGET_TYPE + " INTEGER NOT NULL DEFAULT -1," +
            NoteColumns.SYNC_ID + " INTEGER NOT NULL DEFAULT 0," +
            NoteColumns.LOCAL_MODIFIED + " INTEGER NOT NULL DEFAULT 0," +
            NoteColumns.ORIGIN_PARENT_ID + " INTEGER NOT NULL DEFAULT 0," +
            NoteColumns.GTASK_ID + " TEXT NOT NULL DEFAULT ''," +
            NoteColumns.VERSION + " INTEGER NOT NULL DEFAULT 0" +
        ")";

    /**
     * 建 data 表的 SQL。DATA1~DATA5 为通用列，含义由 mime_type 决定；
     * 其中整型列允许为 NULL，文本列统一以空串为默认值，避免应用层处理 NULL。
     */
    private static final String CREATE_DATA_TABLE_SQL =
        "CREATE TABLE " + TABLE.DATA + "(" +
            DataColumns.ID + " INTEGER PRIMARY KEY," +
            DataColumns.MIME_TYPE + " TEXT NOT NULL," +
            DataColumns.NOTE_ID + " INTEGER NOT NULL DEFAULT 0," +
            NoteColumns.CREATED_DATE + " INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000)," +
            NoteColumns.MODIFIED_DATE + " INTEGER NOT NULL DEFAULT (strftime('%s','now') * 1000)," +
            DataColumns.CONTENT + " TEXT NOT NULL DEFAULT ''," +
            DataColumns.DATA1 + " INTEGER," +
            DataColumns.DATA2 + " INTEGER," +
            DataColumns.DATA3 + " TEXT NOT NULL DEFAULT ''," +
            DataColumns.DATA4 + " TEXT NOT NULL DEFAULT ''," +
            DataColumns.DATA5 + " TEXT NOT NULL DEFAULT ''" +
        ")";

    /** 在 data.note_id 上建索引，加速按便签 ID 反查其所有内容数据的常见查询 */
    private static final String CREATE_DATA_NOTE_ID_INDEX_SQL =
        "CREATE INDEX IF NOT EXISTS note_id_index ON " +
        TABLE.DATA + "(" + DataColumns.NOTE_ID + ");";

    /**
     * Increase folder's note count when move note to the folder
     * 便签被移动到新文件夹（PARENT_ID 更新）后，给新文件夹计数 +1。
     */
    private static final String NOTE_INCREASE_FOLDER_COUNT_ON_UPDATE_TRIGGER =
        "CREATE TRIGGER increase_folder_count_on_update "+
        " AFTER UPDATE OF " + NoteColumns.PARENT_ID + " ON " + TABLE.NOTE +
        " BEGIN " +
        "  UPDATE " + TABLE.NOTE +
        "   SET " + NoteColumns.NOTES_COUNT + "=" + NoteColumns.NOTES_COUNT + " + 1" +
        "  WHERE " + NoteColumns.ID + "=new." + NoteColumns.PARENT_ID + ";" +
        " END";

    /**
     * Decrease folder's note count when move note from folder
     * 便签从原文件夹移走时给原文件夹计数 -1；条件 NOTES_COUNT>0 防止计数被减成负数。
     */
    private static final String NOTE_DECREASE_FOLDER_COUNT_ON_UPDATE_TRIGGER =
        "CREATE TRIGGER decrease_folder_count_on_update " +
        " AFTER UPDATE OF " + NoteColumns.PARENT_ID + " ON " + TABLE.NOTE +
        " BEGIN " +
        "  UPDATE " + TABLE.NOTE +
        "   SET " + NoteColumns.NOTES_COUNT + "=" + NoteColumns.NOTES_COUNT + "-1" +
        "  WHERE " + NoteColumns.ID + "=old." + NoteColumns.PARENT_ID +
        "  AND " + NoteColumns.NOTES_COUNT + ">0" + ";" +
        " END";

    /**
     * Increase folder's note count when insert new note to the folder
     * 新建便签时给 new.PARENT_ID 指向的文件夹计数 +1。
     */
    private static final String NOTE_INCREASE_FOLDER_COUNT_ON_INSERT_TRIGGER =
        "CREATE TRIGGER increase_folder_count_on_insert " +
        " AFTER INSERT ON " + TABLE.NOTE +
        " BEGIN " +
        "  UPDATE " + TABLE.NOTE +
        "   SET " + NoteColumns.NOTES_COUNT + "=" + NoteColumns.NOTES_COUNT + " + 1" +
        "  WHERE " + NoteColumns.ID + "=new." + NoteColumns.PARENT_ID + ";" +
        " END";

    /**
     * Decrease folder's note count when delete note from the folder
     * 删除便签时给 old.PARENT_ID 指向的文件夹计数 -1，同样用 NOTES_COUNT>0 兜底。
     */
    private static final String NOTE_DECREASE_FOLDER_COUNT_ON_DELETE_TRIGGER =
        "CREATE TRIGGER decrease_folder_count_on_delete " +
        " AFTER DELETE ON " + TABLE.NOTE +
        " BEGIN " +
        "  UPDATE " + TABLE.NOTE +
        "   SET " + NoteColumns.NOTES_COUNT + "=" + NoteColumns.NOTES_COUNT + "-1" +
        "  WHERE " + NoteColumns.ID + "=old." + NoteColumns.PARENT_ID +
        "  AND " + NoteColumns.NOTES_COUNT + ">0;" +
        " END";

    /**
     * Update note's content when insert data with type {@link DataConstants#NOTE}
     * 插入文本类型数据时，把 CONTENT 写回 note 表的 SNIPPET（列表摘要）。
     * WHEN 子句保证只有文本数据触发，来电数据不覆盖摘要。
     */
    private static final String DATA_UPDATE_NOTE_CONTENT_ON_INSERT_TRIGGER =
        "CREATE TRIGGER update_note_content_on_insert " +
        " AFTER INSERT ON " + TABLE.DATA +
        " WHEN new." + DataColumns.MIME_TYPE + "='" + DataConstants.NOTE + "'" +
        " BEGIN" +
        "  UPDATE " + TABLE.NOTE +
        "   SET " + NoteColumns.SNIPPET + "=new." + DataColumns.CONTENT +
        "  WHERE " + NoteColumns.ID + "=new." + DataColumns.NOTE_ID + ";" +
        " END";

    /**
     * Update note's content when data with {@link DataConstants#NOTE} type has changed
     * 文本数据被修改时同步刷新摘要；触发条件检查 old.mime_type（修改前的类型）。
     */
    private static final String DATA_UPDATE_NOTE_CONTENT_ON_UPDATE_TRIGGER =
        "CREATE TRIGGER update_note_content_on_update " +
        " AFTER UPDATE ON " + TABLE.DATA +
        " WHEN old." + DataColumns.MIME_TYPE + "='" + DataConstants.NOTE + "'" +
        " BEGIN" +
        "  UPDATE " + TABLE.NOTE +
        "   SET " + NoteColumns.SNIPPET + "=new." + DataColumns.CONTENT +
        "  WHERE " + NoteColumns.ID + "=new." + DataColumns.NOTE_ID + ";" +
        " END";

    /**
     * Update note's content when data with {@link DataConstants#NOTE} type has deleted
     * 文本数据被删除时把摘要清成空串，避免列表仍显示已删除的正文；条件看 old.mime_type。
     */
    private static final String DATA_UPDATE_NOTE_CONTENT_ON_DELETE_TRIGGER =
        "CREATE TRIGGER update_note_content_on_delete " +
        " AFTER delete ON " + TABLE.DATA +
        " WHEN old." + DataColumns.MIME_TYPE + "='" + DataConstants.NOTE + "'" +
        " BEGIN" +
        "  UPDATE " + TABLE.NOTE +
        "   SET " + NoteColumns.SNIPPET + "=''" +
        "  WHERE " + NoteColumns.ID + "=old." + DataColumns.NOTE_ID + ";" +
        " END";

    /**
     * Delete datas belong to note which has been deleted
     * 便签删除后级联删除 data 表中 note_id 等于该便签 ID 的所有内容行（无外键，靠触发器实现）。
     */
    private static final String NOTE_DELETE_DATA_ON_DELETE_TRIGGER =
        "CREATE TRIGGER delete_data_on_delete " +
        " AFTER DELETE ON " + TABLE.NOTE +
        " BEGIN" +
        "  DELETE FROM " + TABLE.DATA +
        "   WHERE " + DataColumns.NOTE_ID + "=old." + NoteColumns.ID + ";" +
        " END";

    /**
     * Delete notes belong to folder which has been deleted
     * 文件夹删除后级联删除其子便签；由于仍是对 note 表的 DELETE，会继续触发上面两个删除触发器。
     */
    private static final String FOLDER_DELETE_NOTES_ON_DELETE_TRIGGER =
        "CREATE TRIGGER folder_delete_notes_on_delete " +
        " AFTER DELETE ON " + TABLE.NOTE +
        " BEGIN" +
        "  DELETE FROM " + TABLE.NOTE +
        "   WHERE " + NoteColumns.PARENT_ID + "=old." + NoteColumns.ID + ";" +
        " END";

    /**
     * Move notes belong to folder which has been moved to trash folder
     * 文件夹被移入回收站时，把它下面的便签也一并移入回收站（不是物理删除，便于恢复）。
     * WHEN 只在 new.PARENT_ID 变为 ID_TRASH_FOLER 的那一刻成立。
     */
    private static final String FOLDER_MOVE_NOTES_ON_TRASH_TRIGGER =
        "CREATE TRIGGER folder_move_notes_on_trash " +
        " AFTER UPDATE ON " + TABLE.NOTE +
        " WHEN new." + NoteColumns.PARENT_ID + "=" + Notes.ID_TRASH_FOLER +
        " BEGIN" +
        "  UPDATE " + TABLE.NOTE +
        "   SET " + NoteColumns.PARENT_ID + "=" + Notes.ID_TRASH_FOLER +
        "  WHERE " + NoteColumns.PARENT_ID + "=old." + NoteColumns.ID + ";" +
        " END";

    /**
     * 构造方法，交给 SQLiteOpenHelper 管理 note.db 的打开与版本。
     * @param context 用于定位应用数据目录的上下文
     */
    public NotesDatabaseHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    /**
     * 创建 note 表及其触发器，并插入四个系统文件夹记录。
     * <p>首次建库和 V1->V2 重建表时都会走这里。</p>
     * @param db 目标数据库（可写）
     */
    public void createNoteTable(SQLiteDatabase db) {
        db.execSQL(CREATE_NOTE_TABLE_SQL);
        reCreateNoteTableTriggers(db);
        createSystemFolder(db);
        Log.d(TAG, "note table has been created");
    }

    /**
     * 重建 note 表相关的全部触发器：先按名字逐个 DROP，再按固定顺序 CREATE。
     * <p>SQLite 没有 CREATE OR REPLACE TRIGGER，且升级时触发器逻辑可能变化，
     * 所以采用"先删后建"保证幂等。</p>
     * @param db 目标数据库（可写）
     */
    private void reCreateNoteTableTriggers(SQLiteDatabase db) {
        db.execSQL("DROP TRIGGER IF EXISTS increase_folder_count_on_update");
        db.execSQL("DROP TRIGGER IF EXISTS decrease_folder_count_on_update");
        db.execSQL("DROP TRIGGER IF EXISTS decrease_folder_count_on_delete");
        db.execSQL("DROP TRIGGER IF EXISTS delete_data_on_delete");
        db.execSQL("DROP TRIGGER IF EXISTS increase_folder_count_on_insert");
        db.execSQL("DROP TRIGGER IF EXISTS folder_delete_notes_on_delete");
        db.execSQL("DROP TRIGGER IF EXISTS folder_move_notes_on_trash");

        // 再统一重建：顺序与 DROP 顺序无关，各触发器由自身事件（INSERT/UPDATE/DELETE）驱动
        db.execSQL(NOTE_INCREASE_FOLDER_COUNT_ON_UPDATE_TRIGGER);
        db.execSQL(NOTE_DECREASE_FOLDER_COUNT_ON_UPDATE_TRIGGER);
        db.execSQL(NOTE_DECREASE_FOLDER_COUNT_ON_DELETE_TRIGGER);
        db.execSQL(NOTE_DELETE_DATA_ON_DELETE_TRIGGER);
        db.execSQL(NOTE_INCREASE_FOLDER_COUNT_ON_INSERT_TRIGGER);
        db.execSQL(FOLDER_DELETE_NOTES_ON_DELETE_TRIGGER);
        db.execSQL(FOLDER_MOVE_NOTES_ON_TRASH_TRIGGER);
    }

    /**
     * 向 note 表插入四个系统文件夹记录，ID 为 Notes 中约定的固定值（0 与三个负数）。
     * <p>这是上层可以统一用 PARENT_ID 表示"根/临时/通话记录/回收站"的前提；
     * 因为 ID 为负，{@link NotesProvider} 的删除逻辑会把它们排除在可删除范围之外。</p>
     * @param db 目标数据库（可写）
     */
    private void createSystemFolder(SQLiteDatabase db) {
        // 复用同一个 ContentValues，每次 put 前 clear，减少对象创建
        ContentValues values = new ContentValues();

        /**
         * call record foler for call notes
         * 通话记录文件夹，存放由来电创建的便签。
         */
        values.put(NoteColumns.ID, Notes.ID_CALL_RECORD_FOLDER);
        values.put(NoteColumns.TYPE, Notes.TYPE_SYSTEM);
        db.insert(TABLE.NOTE, null, values);

        /**
         * root folder which is default folder
         * 根文件夹，普通新建便签的默认归属。
         */
        values.clear();
        values.put(NoteColumns.ID, Notes.ID_ROOT_FOLDER);
        values.put(NoteColumns.TYPE, Notes.TYPE_SYSTEM);
        db.insert(TABLE.NOTE, null, values);

        /**
         * temporary folder which is used for moving note
         * 临时文件夹，移动便签过程中暂存不属于任何正式文件夹的记录。
         */
        values.clear();
        values.put(NoteColumns.ID, Notes.ID_TEMPARAY_FOLDER);
        values.put(NoteColumns.TYPE, Notes.TYPE_SYSTEM);
        db.insert(TABLE.NOTE, null, values);

        /**
         * create trash folder
         * 回收站文件夹；删除便签实际是把 PARENT_ID 改到这里，而不是物理删除。
         */
        values.clear();
        values.put(NoteColumns.ID, Notes.ID_TRASH_FOLER);
        values.put(NoteColumns.TYPE, Notes.TYPE_SYSTEM);
        db.insert(TABLE.NOTE, null, values);
    }

    /**
     * 创建 data 表、相关触发器和 note_id 索引。
     * @param db 目标数据库（可写）
     */
    public void createDataTable(SQLiteDatabase db) {
        db.execSQL(CREATE_DATA_TABLE_SQL);
        reCreateDataTableTriggers(db);
        db.execSQL(CREATE_DATA_NOTE_ID_INDEX_SQL);
        Log.d(TAG, "data table has been created");
    }

    /**
     * 重建 data 表上用于同步便签摘要的三个触发器，同样采用先删后建的幂等方式。
     * @param db 目标数据库（可写）
     */
    private void reCreateDataTableTriggers(SQLiteDatabase db) {
        db.execSQL("DROP TRIGGER IF EXISTS update_note_content_on_insert");
        db.execSQL("DROP TRIGGER IF EXISTS update_note_content_on_update");
        db.execSQL("DROP TRIGGER IF EXISTS update_note_content_on_delete");

        db.execSQL(DATA_UPDATE_NOTE_CONTENT_ON_INSERT_TRIGGER);
        db.execSQL(DATA_UPDATE_NOTE_CONTENT_ON_UPDATE_TRIGGER);
        db.execSQL(DATA_UPDATE_NOTE_CONTENT_ON_DELETE_TRIGGER);
    }

    /**
     * 取得数据库助手的唯一实例（进程内单例），供 {@link NotesProvider} 使用。
     * <p>synchronized 保证多个线程同时首次访问时只创建一个 SQLiteOpenHelper。</p>
     * @param context 用于创建数据库文件的上下文
     * @return 全局唯一的 NotesDatabaseHelper 实例
     */
    static synchronized NotesDatabaseHelper getInstance(Context context) {
        // 懒加载单例；SQLiteOpenHelper 自身会复用同一个底层数据库连接
        if (mInstance == null) {
            mInstance = new NotesDatabaseHelper(context);
        }
        return mInstance;
    }

    /**
     * 生命周期回调：数据库文件首次创建时由 SQLiteOpenHelper 调用，建齐两张表及附属对象。
     * @param db 新建的数据库
     */
    @Override
    public void onCreate(SQLiteDatabase db) {
        createNoteTable(db);
        createDataTable(db);
    }

    /**
     * 生命周期回调：数据库版本低于 DB_VERSION 时由 SQLiteOpenHelper 调用，逐级迁移。
     * <p>这是一个小型状态机：oldVersion 每完成一级迁移就自增，直到等于 newVersion；
     * V1 直接重建两张表，其表结构已包含 V2->V3 的改动，故用 skipV2 跳过 V3 迁移；
     * 从 V2 升级时因为列结构变化需要重建触发器，用 reCreateTriggers 标记。</p>
     * @param db 待升级的数据库
     * @param oldVersion 升级前的数据库版本
     * @param newVersion 目标版本（即 DB_VERSION）
     * @throws IllegalStateException 走到最后 oldVersion 仍未追上 newVersion，说明存在未覆盖的升级路径
     */
    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // 是否需要重建触发器、是否跳过 V2->V3，两个标志记录本次升级路径的分支选择
        boolean reCreateTriggers = false;
        boolean skipV2 = false;

        // V1 的表结构与后来差异过大，直接整表重建（会丢失旧数据）
        if (oldVersion == 1) {
            upgradeToV2(db);
            skipV2 = true; // this upgrade including the upgrade from v2 to v3
            oldVersion++;
        }

        // 仅当不是从 V1 重建而来时才需要执行 V2->V3 的增量迁移
        if (oldVersion == 2 && !skipV2) {
            upgradeToV3(db);
            reCreateTriggers = true;
            oldVersion++;
        }

        if (oldVersion == 3) {
            upgradeToV4(db);
            oldVersion++;
        }

        // V3 的 ALTER TABLE 改变了列，旧触发器需按新定义重建
        if (reCreateTriggers) {
            reCreateNoteTableTriggers(db);
            reCreateDataTableTriggers(db);
        }

        // 未能按已知路径逐级升到目标版本则视为失败，避免以错误结构继续运行
        if (oldVersion != newVersion) {
            throw new IllegalStateException("Upgrade notes database to version " + newVersion
                    + "fails");
        }
    }

    /**
     * 从 V1 升到 V2：删除旧两张表并按当前定义重建（含系统文件夹、触发器与索引）。
     * @param db 待升级的数据库
     */
    private void upgradeToV2(SQLiteDatabase db) {
        db.execSQL("DROP TABLE IF EXISTS " + TABLE.NOTE);
        db.execSQL("DROP TABLE IF EXISTS " + TABLE.DATA);
        createNoteTable(db);
        createDataTable(db);
    }

    /**
     * 从 V2 升到 V3：删除三个不再使用的触发器、增加 gtask_id 列、补建回收站文件夹。
     * @param db 待升级的数据库
     */
    private void upgradeToV3(SQLiteDatabase db) {
        // drop unused triggers
        db.execSQL("DROP TRIGGER IF EXISTS update_note_modified_date_on_insert");
        db.execSQL("DROP TRIGGER IF EXISTS update_note_modified_date_on_delete");
        db.execSQL("DROP TRIGGER IF EXISTS update_note_modified_date_on_update");
        // add a column for gtask id
        // 新增列给 NOT NULL DEFAULT ''，让已有行自动填为空串而不必回填数据
        db.execSQL("ALTER TABLE " + TABLE.NOTE + " ADD COLUMN " + NoteColumns.GTASK_ID
                + " TEXT NOT NULL DEFAULT ''");
        // add a trash system folder
        // V2 尚不存在回收站，补插一条 ID_TRASH_FOLER 的系统文件夹记录
        ContentValues values = new ContentValues();
        values.put(NoteColumns.ID, Notes.ID_TRASH_FOLER);
        values.put(NoteColumns.TYPE, Notes.TYPE_SYSTEM);
        db.insert(TABLE.NOTE, null, values);
    }

    /**
     * 从 V3 升到 V4：给 note 表增加 version 列，供同步时判断便签被修改的次数。
     * @param db 待升级的数据库
     */
    private void upgradeToV4(SQLiteDatabase db) {
        // 默认 0 保证旧数据也有合法版本号；之后由 NotesProvider.increaseNoteVersion 递增
        db.execSQL("ALTER TABLE " + TABLE.NOTE + " ADD COLUMN " + NoteColumns.VERSION
                + " INTEGER NOT NULL DEFAULT 0");
    }
}
