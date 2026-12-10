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

import android.net.Uri;

/**
 * 全应用的数据契约（常量类）：集中定义 ContentProvider 的 authority 与 URI、
 * note/data 两张表的列名、笔记与文件夹的类型值、系统文件夹 ID、桌面部件类型，
 * 以及 Activity / 部件之间传递数据时使用的 Intent 附加参数键。
 * <p>它位于数据层最底层，被 {@link NotesProvider}、{@link NotesDatabaseHelper}、
 * model 层的 {@link net.micode.notes.model.Note} 与 {@link net.micode.notes.model.WorkingNote}、
 * 以及 widget、ui、gtask 等包共同引用，是各模块对"字段名和取值"的唯一约定来源。
 * 本类不含任何执行逻辑，只有常量、承载列名的接口和表示具体 MIME 类型的静态内部类。</p>
 */
public class Notes {
    /** ContentProvider 的授权标识，须与 AndroidManifest.xml 中 android:authorities 一致 */
    public static final String AUTHORITY = "micode_notes";
    /** 日志标签 */
    public static final String TAG = "Notes";
    /** note 表 type 列取值：普通便签 */
    public static final int TYPE_NOTE     = 0;
    /** note 表 type 列取值：用户自建文件夹 */
    public static final int TYPE_FOLDER   = 1;
    /** note 表 type 列取值：系统内置文件夹，不允许被移入回收站或删除 */
    public static final int TYPE_SYSTEM   = 2;

    /**
     * Following IDs are system folders' identifiers
     * {@link Notes#ID_ROOT_FOLDER } is default folder
     * {@link Notes#ID_TEMPARAY_FOLDER } is for notes belonging no folder
     * {@link Notes#ID_CALL_RECORD_FOLDER} is to store call records
     */
    /** 系统文件夹 ID：根文件夹，新建便签默认所属文件夹 */
    public static final int ID_ROOT_FOLDER = 0;
    /** 系统文件夹 ID：临时文件夹，承载移动过程中不属于任何文件夹的便签 */
    public static final int ID_TEMPARAY_FOLDER = -1;
    /** 系统文件夹 ID：通话记录文件夹，存放由来电生成的便签 */
    public static final int ID_CALL_RECORD_FOLDER = -2;
    /** 系统文件夹 ID：回收站（源码中 FOLER 为拼写笔误，作为常量名被全工程沿用） */
    public static final int ID_TRASH_FOLER = -3;

    /** Intent 附加参数键：提醒日期 */
    public static final String INTENT_EXTRA_ALERT_DATE = "net.micode.notes.alert_date";
    /** Intent 附加参数键：便签背景色资源 ID */
    public static final String INTENT_EXTRA_BACKGROUND_ID = "net.micode.notes.background_color_id";
    /** Intent 附加参数键：桌面部件（AppWidget）ID */
    public static final String INTENT_EXTRA_WIDGET_ID = "net.micode.notes.widget_id";
    /** Intent 附加参数键：桌面部件类型（2x / 4x） */
    public static final String INTENT_EXTRA_WIDGET_TYPE = "net.micode.notes.widget_type";
    /** Intent 附加参数键：目标文件夹 ID */
    public static final String INTENT_EXTRA_FOLDER_ID = "net.micode.notes.folder_id";
    /** Intent 附加参数键：来电时间，用于生成通话记录便签 */
    public static final String INTENT_EXTRA_CALL_DATE = "net.micode.notes.call_date";

    /** widget_type 列取值：该便签未绑定任何桌面部件 */
    public static final int TYPE_WIDGET_INVALIDE      = -1;
    /** widget_type 列取值：绑定 2x 尺寸部件 */
    public static final int TYPE_WIDGET_2X            = 0;
    /** widget_type 列取值：绑定 4x 尺寸部件 */
    public static final int TYPE_WIDGET_4X            = 1;

    /**
     * data 表 mime_type 列的两种合法取值，等价于对应 MIME 类型的 CONTENT_ITEM_TYPE。
     * <p>数据库触发器与 model 层（{@link net.micode.notes.model.Note}、
     * {@link net.micode.notes.model.WorkingNote}）都用它来区分"文本数据"和"来电数据"。</p>
     */
    public static class DataConstants {
        /** 文本便签数据的 MIME 类型 */
        public static final String NOTE = TextNote.CONTENT_ITEM_TYPE;
        /** 通话记录便签数据的 MIME 类型 */
        public static final String CALL_NOTE = CallNote.CONTENT_ITEM_TYPE;
    }

    /**
     * Uri to query all notes and folders
     * <p>查询/操作 note 表（便签与文件夹共用一张表）的总 URI；追加 ID 后指向单条记录，
     * 由 {@link NotesProvider} 的 URI_NOTE / URI_NOTE_ITEM 分支处理。</p>
     */
    public static final Uri CONTENT_NOTE_URI = Uri.parse("content://" + AUTHORITY + "/note");

    /**
     * Uri to query data
     * <p>查询/操作 data 表（便签具体内容，一条便签可对应多行不同 MIME 类型的数据）的总 URI。</p>
     */
    public static final Uri CONTENT_DATA_URI = Uri.parse("content://" + AUTHORITY + "/data");

    /**
     * note 表的列名契约，被建表 SQL、查询投影和 ContentValues 的键共同使用。
     * <p>与 {@link NotesDatabaseHelper} 的 CREATE_NOTE_TABLE_SQL 一一对应，
     * 也是 {@link net.micode.notes.model.WorkingNote} 等 model 层代码读写数据库的依据。</p>
     */
    public interface NoteColumns {
        /**
         * The unique ID for a row
         * <P> Type: INTEGER (long) </P>
         * 行主键；系统文件夹使用负数 ID，普通记录由数据库自增分配正数 ID。
         */
        public static final String ID = "_id";

        /**
         * The parent's id for note or folder
         * <P> Type: INTEGER (long) </P>
         * 所属文件夹 ID，文件夹与便签共用 note 表来表达树形层级。
         */
        public static final String PARENT_ID = "parent_id";

        /**
         * Created data for note or folder
         * <P> Type: INTEGER (long) </P>
         * 创建时间（毫秒时间戳），建表时默认取 SQLite 当前秒数 * 1000。
         */
        public static final String CREATED_DATE = "created_date";

        /**
         * Latest modified date
         * <P> Type: INTEGER (long) </P>
         * 最后修改时间（毫秒时间戳），用于列表排序与同步判断。
         */
        public static final String MODIFIED_DATE = "modified_date";


        /**
         * Alert date
         * <P> Type: INTEGER (long) </P>
         * 提醒（闹钟）时间，0 表示没有设置提醒。
         */
        public static final String ALERTED_DATE = "alert_date";

        /**
         * Folder's name or text content of note
         * <P> Type: TEXT </P>
         * 文件夹名或便签的文本摘要；由 data 表触发器在文本数据变化时同步更新。
         */
        public static final String SNIPPET = "snippet";

        /**
         * Note's widget id
         * <P> Type: INTEGER (long) </P>
         * 绑定的桌面部件 ID，用于从部件点击反查便签。
         */
        public static final String WIDGET_ID = "widget_id";

        /**
         * Note's widget type
         * <P> Type: INTEGER (long) </P>
         * 绑定的桌面部件类型，取值见 TYPE_WIDGET_2X / TYPE_WIDGET_4X / TYPE_WIDGET_INVALIDE。
         */
        public static final String WIDGET_TYPE = "widget_type";

        /**
         * Note's background color's id
         * <P> Type: INTEGER (long) </P>
         * 背景色资源编号，由 ResourceParser 映射到具体 drawable。
         */
        public static final String BG_COLOR_ID = "bg_color_id";

        /**
         * For text note, it doesn't has attachment, for multi-media
         * note, it has at least one attachment
         * <P> Type: INTEGER </P>
         * 是否有附件的标志位。
         */
        public static final String HAS_ATTACHMENT = "has_attachment";

        /**
         * Folder's count of notes
         * <P> Type: INTEGER (long) </P>
         * 文件夹内的便签数量，完全由数据库触发器维护，不由应用层直接写。
         */
        public static final String NOTES_COUNT = "notes_count";

        /**
         * The file type: folder or note
         * <P> Type: INTEGER </P>
         * 记录类型，取值见 TYPE_NOTE / TYPE_FOLDER / TYPE_SYSTEM。
         */
        public static final String TYPE = "type";

        /**
         * The last sync id
         * <P> Type: INTEGER (long) </P>
         * 上一次同步使用的 ID，供同步逻辑记录进度。
         */
        public static final String SYNC_ID = "sync_id";

        /**
         * Sign to indicate local modified or not
         * <P> Type: INTEGER </P>
         * 本地已修改标志，model 层累计变更时会置 1，供增量同步识别。
         */
        public static final String LOCAL_MODIFIED = "local_modified";

        /**
         * Original parent id before moving into temporary folder
         * <P> Type : INTEGER </P>
         * 移走之前的原父文件夹 ID；删除时记录它，从回收站恢复时据此放回原处。
         */
        public static final String ORIGIN_PARENT_ID = "origin_parent_id";

        /**
         * The gtask id
         * <P> Type : TEXT </P>
         * Google Task 同步侧的任务 ID；该列在数据库升级到 V3 时加入。
         */
        public static final String GTASK_ID = "gtask_id";

        /**
         * The version code
         * <P> Type : INTEGER (long) </P>
         * 便签版本号；数据库升级到 V4 时加入，由 NotesProvider.update 递增，供同步冲突判断。
         */
        public static final String VERSION = "version";
    }

    /**
     * data 表的列名契约：一行代表便签的一条内容数据，通过 note_id 关联 note 表。
     * <p>DATA1~DATA5 是通用列，具体含义由该行的 mime_type 决定，见 {@link TextNote}
     * 与 {@link CallNote} 对它们的别名定义；与 {@link NotesDatabaseHelper} 的
     * CREATE_DATA_TABLE_SQL 一一对应。</p>
     */
    public interface DataColumns {
        /**
         * The unique ID for a row
         * <P> Type: INTEGER (long) </P>
         * 数据行主键。
         */
        public static final String ID = "_id";

        /**
         * The MIME type of the item represented by this row.
         * <P> Type: Text </P>
         * 该行数据的类型，取值见 {@link DataConstants}；触发器据此决定是否更新便签摘要。
         */
        public static final String MIME_TYPE = "mime_type";

        /**
         * The reference id to note that this data belongs to
         * <P> Type: INTEGER (long) </P>
         * 所属便签 ID，是 data 表上建索引的列（note_id_index）。
         */
        public static final String NOTE_ID = "note_id";

        /**
         * Created data for note or folder
         * <P> Type: INTEGER (long) </P>
         * 该条数据的创建时间（毫秒）。
         */
        public static final String CREATED_DATE = "created_date";

        /**
         * Latest modified date
         * <P> Type: INTEGER (long) </P>
         * 该条数据的最后修改时间（毫秒）。
         */
        public static final String MODIFIED_DATE = "modified_date";

        /**
         * Data's content
         * <P> Type: TEXT </P>
         * 便签正文；文本类型数据的这一列会被触发器写回 note 表的 SNIPPET。
         */
        public static final String CONTENT = "content";


        /**
         * Generic data column, the meaning is {@link #MIMETYPE} specific, used for
         * integer data type
         * <P> Type: INTEGER </P>
         * 通用整型列：文本便签用作 MODE（是否清单模式），通话便签用作 CALL_DATE。
         */
        public static final String DATA1 = "data1";

        /**
         * Generic data column, the meaning is {@link #MIMETYPE} specific, used for
         * integer data type
         * <P> Type: INTEGER </P>
         * 备用通用整型列。
         */
        public static final String DATA2 = "data2";

        /**
         * Generic data column, the meaning is {@link #MIMETYPE} specific, used for
         * TEXT data type
         * <P> Type: TEXT </P>
         * 通用文本列：通话便签用作 PHONE_NUMBER。
         */
        public static final String DATA3 = "data3";

        /**
         * Generic data column, the meaning is {@link #MIMETYPE} specific, used for
         * TEXT data type
         * <P> Type: TEXT </P>
         * 备用通用文本列。
         */
        public static final String DATA4 = "data4";

        /**
         * Generic data column, the meaning is {@link #MIMETYPE} specific, used for
         * TEXT data type
         * <P> Type: TEXT </P>
         * 备用通用文本列。
         */
        public static final String DATA5 = "data5";
    }

    /**
     * 文本便签这种 MIME 类型的定义：把 {@link DataColumns} 的通用列映射为具体语义，
     * 并提供 ContentProvider 的 MIME 类型常量与 URI。
     * <p>被 {@link DataConstants#NOTE}、{@link net.micode.notes.model.Note} 写入数据、
     * {@link net.micode.notes.model.WorkingNote} 读取清单模式时使用。</p>
     */
    public static final class TextNote implements DataColumns {
        /**
         * Mode to indicate the text in check list mode or not
         * <P> Type: Integer 1:check list mode 0: normal mode </P>
         * 复用通用整型列 DATA1 表示是否为清单（check list）模式。
         */
        public static final String MODE = DATA1;

        /** MODE 列的取值：清单模式 */
        public static final int MODE_CHECK_LIST = 1;

        /** 目录型 MIME 类型：一组文本便签数据 */
        public static final String CONTENT_TYPE = "vnd.android.cursor.dir/text_note";

        /** 单项型 MIME 类型：一条文本便签数据，也是 data 表 mime_type 列的取值 */
        public static final String CONTENT_ITEM_TYPE = "vnd.android.cursor.item/text_note";

        /** 文本便签数据的 content URI */
        public static final Uri CONTENT_URI = Uri.parse("content://" + AUTHORITY + "/text_note");
    }

    /**
     * 通话记录便签这种 MIME 类型：把通用列映射为来电时间与号码，
     * 使同一个便签可以同时拥有正文和"来自哪个号码、何时来电"的附加数据。
     * <p>与 {@link net.micode.notes.data.Contact} 配合，在列表中显示来电人姓名。</p>
     */
    public static final class CallNote implements DataColumns {
        /**
         * Call date for this record
         * <P> Type: INTEGER (long) </P>
         * 复用通用整型列 DATA1 存放来电时间。
         */
        public static final String CALL_DATE = DATA1;

        /**
         * Phone number for this record
         * <P> Type: TEXT </P>
         * 复用通用文本列 DATA3 存放来电号码。
         */
        public static final String PHONE_NUMBER = DATA3;

        /** 目录型 MIME 类型：一组通话记录数据 */
        public static final String CONTENT_TYPE = "vnd.android.cursor.dir/call_note";

        /** 单项型 MIME 类型：一条通话记录数据，也是 data 表 mime_type 列的取值 */
        public static final String CONTENT_ITEM_TYPE = "vnd.android.cursor.item/call_note";

        /** 通话记录数据的 content URI */
        public static final Uri CONTENT_URI = Uri.parse("content://" + AUTHORITY + "/call_note");
    }
}
