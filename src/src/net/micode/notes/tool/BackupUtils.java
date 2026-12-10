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

package net.micode.notes.tool;

import android.content.Context;
import android.database.Cursor;
import android.os.Environment;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.util.Log;

import net.micode.notes.R;
import net.micode.notes.data.Notes;
import net.micode.notes.data.Notes.DataColumns;
import net.micode.notes.data.Notes.DataConstants;
import net.micode.notes.data.Notes.NoteColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UnsupportedEncodingException;


/**
 * 便签备份（导出为文本）工具类。
 * <p>
 * 采用单例模式，将数据库中的所有便签（含文件夹结构与通话记录）导出为
 * 便于用户阅读的纯文本文件（UTF-8），保存到应用专属外部目录。真正的导出逻辑由内部类
 * {@link TextExport} 完成。导出结果以 {@link #STATE_SUCCESS} 等状态码表示。
 * </p>
 */
public class BackupUtils {
    private static final String TAG = "BackupUtils";
    /** 导出文件使用的字符编码 */
    private static final String EXPORT_CHARSET = "UTF-8";
    // Singleton stuff
    // 单例实例。
    private static BackupUtils sInstance;

    /**
     * 获取单例实例（线程安全）。
     *
     * @param context 上下文
     * @return BackupUtils 单例
     */
    public static synchronized BackupUtils getInstance(Context context) {
        if (sInstance == null) {
            sInstance = new BackupUtils(context);
        }
        return sInstance;
    }

    /**
     * Following states are signs to represents backup or restore
     * status
     */
    // Currently, the sdcard is not mounted
    // 状态码：SD 卡未挂载。
    public static final int STATE_SD_CARD_UNMOUONTED           = 0;
    // The backup file not exist
    // 状态码：备份文件不存在。
    public static final int STATE_BACKUP_FILE_NOT_EXIST        = 1;
    // The data is not well formated, may be changed by other programs
    // 状态码：数据格式损坏（可能被其它程序改动）。
    public static final int STATE_DATA_DESTROIED               = 2;
    // Some run-time exception which causes restore or backup fails
    // 状态码：运行期异常导致备份/恢复失败。
    public static final int STATE_SYSTEM_ERROR                 = 3;
    // Backup or restore success
    // 状态码：备份/恢复成功。
    public static final int STATE_SUCCESS                      = 4;

    // 实际执行导出的内部对象。
    private TextExport mTextExport;

    /**
     * 私有构造方法，创建内部导出对象。
     *
     * @param context 上下文
     */
    private BackupUtils(Context context) {
        mTextExport = new TextExport(context);
    }

    /**
     * 判断外部存储（SD 卡）是否可用。
     *
     * @return 可用返回 true
     */
    private static boolean externalStorageAvailable() {
        return Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState());
    }

    /**
     * 将全部便签导出为文本文件。
     *
     * @return 导出状态码
     */
    public int exportToText() {
        return mTextExport.exportToText();
    }

    /**
     * 获取导出文件的文件名。
     *
     * @return 文件名
     */
    public String getExportedTextFileName() {
        return mTextExport.mFileName;
    }

    /**
     * 获取导出文件所在目录。
     *
     * @return 目录的绝对路径
     */
    public String getExportedTextFileDir() {
        return mTextExport.mFileDirectory;
    }

    /**
     * 真正执行文本导出的内部类。
     * <p>
     * 按"文件夹 -> 文件夹内便签 -> 根目录便签"的顺序查询数据库，
     * 把每条便签的日期与内容按资源中定义的格式写入 PrintStream。
     * </p>
     */
    private static class TextExport {
        // 查询便签表需要的列：ID、修改时间、摘要、类型。
        private static final String[] NOTE_PROJECTION = {
                NoteColumns.ID,
                NoteColumns.MODIFIED_DATE,
                NoteColumns.SNIPPET,
                NoteColumns.TYPE
        };

        // NOTE_PROJECTION 中各列的下标。
        private static final int NOTE_COLUMN_ID = 0;

        private static final int NOTE_COLUMN_MODIFIED_DATE = 1;

        private static final int NOTE_COLUMN_SNIPPET = 2;

        // 查询便签数据表需要的列：正文、MIME 类型及 DATA1~DATA4 附加字段。
        private static final String[] DATA_PROJECTION = {
                DataColumns.CONTENT,
                DataColumns.MIME_TYPE,
                DataColumns.DATA1,
                DataColumns.DATA2,
                DataColumns.DATA3,
                DataColumns.DATA4,
        };

        // DATA_PROJECTION 中各列的下标。
        private static final int DATA_COLUMN_CONTENT = 0;

        private static final int DATA_COLUMN_MIME_TYPE = 1;

        // 通话记录中 DATA1 存通话日期，DATA4 存电话号码。
        private static final int DATA_COLUMN_CALL_DATE = 2;

        private static final int DATA_COLUMN_PHONE_NUMBER = 4;

        // 从资源数组读取的导出文本格式模板（文件夹名、便签日期、便签内容各一条）。
        private final String [] TEXT_FORMAT;
        private static final int FORMAT_FOLDER_NAME          = 0;
        private static final int FORMAT_NOTE_DATE            = 1;
        private static final int FORMAT_NOTE_CONTENT         = 2;

        // 上下文。
        private Context mContext;
        // 导出结果文件名与所在目录，供外部读取。
        private String mFileName;
        private String mFileDirectory;

        /**
         * 构造导出对象，读取导出格式模板并初始化文件名/目录。
         *
         * @param context 上下文
         */
        public TextExport(Context context) {
            TEXT_FORMAT = context.getResources().getStringArray(R.array.format_for_exported_note);
            mContext = context;
            mFileName = "";
            mFileDirectory = "";
        }

        /**
         * 按索引获取导出格式模板。
         *
         * @param id 模板索引（FORMAT_* 常量）
         * @return 格式字符串
         */
        private String getFormat(int id) {
            return TEXT_FORMAT[id];
        }

        /**
         * 把指定文件夹下的所有便签导出到文本流。
         *
         * @param folderId 文件夹 ID
         * @param ps       目标打印流
         */
        private void exportFolderToText(String folderId, PrintStream ps) {
            // Query notes belong to this folder
            // 查询父 ID 为该文件夹的所有便签。
            Cursor notesCursor = mContext.getContentResolver().query(Notes.CONTENT_NOTE_URI,
                    NOTE_PROJECTION, NoteColumns.PARENT_ID + "=?", new String[] {
                        folderId
                    }, null);

            if (notesCursor != null) {
                if (notesCursor.moveToFirst()) {
                    do {
                        // Print note's last modified date
                        // 先打印该便签的最后修改日期。
                        ps.println(String.format(getFormat(FORMAT_NOTE_DATE), DateFormat.format(
                                mContext.getString(R.string.format_datetime_mdhm),
                                notesCursor.getLong(NOTE_COLUMN_MODIFIED_DATE))));
                        // Query data belong to this note
                        // 再导出该便签的正文内容。
                        String noteId = notesCursor.getString(NOTE_COLUMN_ID);
                        exportNoteToText(noteId, ps);
                    } while (notesCursor.moveToNext());
                }
                notesCursor.close();
            }
        }

        /**
         * 把指定便签的正文数据导出到文本流。
         *
         * @param noteId 便签 ID
         * @param ps     目标打印流
         */
        private void exportNoteToText(String noteId, PrintStream ps) {
            // 查询该便签对应的所有数据行（正文、通话记录等）。
            Cursor dataCursor = mContext.getContentResolver().query(Notes.CONTENT_DATA_URI,
                    DATA_PROJECTION, DataColumns.NOTE_ID + "=?", new String[] {
                        noteId
                    }, null);

            if (dataCursor != null) {
                if (dataCursor.moveToFirst()) {
                    do {
                        String mimeType = dataCursor.getString(DATA_COLUMN_MIME_TYPE);
                        // 通话记录类型：依次输出号码、通话时间、附件位置。
                        if (DataConstants.CALL_NOTE.equals(mimeType)) {
                            // Print phone number
                            String phoneNumber = dataCursor.getString(DATA_COLUMN_PHONE_NUMBER);
                            long callDate = dataCursor.getLong(DATA_COLUMN_CALL_DATE);
                            String location = dataCursor.getString(DATA_COLUMN_CONTENT);

                            if (!TextUtils.isEmpty(phoneNumber)) {
                                ps.println(String.format(getFormat(FORMAT_NOTE_CONTENT),
                                        phoneNumber));
                            }
                            // Print call date
                            ps.println(String.format(getFormat(FORMAT_NOTE_CONTENT), DateFormat
                                    .format(mContext.getString(R.string.format_datetime_mdhm),
                                            callDate)));
                            // Print call attachment location
                            if (!TextUtils.isEmpty(location)) {
                                ps.println(String.format(getFormat(FORMAT_NOTE_CONTENT),
                                        location));
                            }
                        } else if (DataConstants.NOTE.equals(mimeType)) {
                            // 普通文本类型：直接输出正文。
                            String content = dataCursor.getString(DATA_COLUMN_CONTENT);
                            if (!TextUtils.isEmpty(content)) {
                                ps.println(String.format(getFormat(FORMAT_NOTE_CONTENT),
                                        content));
                            }
                        }
                    } while (dataCursor.moveToNext());
                }
                dataCursor.close();
            }
            // print a line separator between note
            // 在两条便签之间写入一个换行分隔符（LINE_SEPARATOR + LETTER_NUMBER 字节序列）。
            try {
                ps.write(new byte[] {
                        Character.LINE_SEPARATOR, Character.LETTER_NUMBER
                });
            } catch (IOException e) {
                Log.e(TAG, e.toString());
            }
        }

        /**
         * Note will be exported as text which is user readable
         * <p>
         * 执行完整导出流程：检查存储、创建文件、遍历文件夹与根目录便签并写入。
         * </p>
         *
         * @return 导出状态码
         */
        public int exportToText() {
            // SD 卡未挂载则无法导出。
            if (!externalStorageAvailable()) {
                Log.d(TAG, "Media was not mounted");
                return STATE_SD_CARD_UNMOUONTED;
            }

            // 打印流为 null 时 try-with-resources 不会对它调用 close
            try (PrintStream ps = getExportToTextPrintStream()) {
                if (ps == null) {
                    Log.e(TAG, "get print stream error");
                    return STATE_SYSTEM_ERROR;
                }
                exportFolders(ps);
                exportRootNotes(ps);
                // PrintStream 不抛 IOException，写盘失败（如空间不足）只能靠 checkError 发现
                if (ps.checkError()) {
                    Log.e(TAG, "write exported file error");
                    return STATE_SYSTEM_ERROR;
                }
            }
            return STATE_SUCCESS;
        }

        /**
         * 导出各文件夹（含通话记录文件夹）及其中的便签。
         *
         * @param ps 目标打印流
         */
        private void exportFolders(PrintStream ps) {
            // First export folder and its notes
            // 查询所有文件夹（排除回收站）以及通话记录文件夹。
            try (Cursor folderCursor = mContext.getContentResolver().query(
                    Notes.CONTENT_NOTE_URI,
                    NOTE_PROJECTION,
                    "(" + NoteColumns.TYPE + "=" + Notes.TYPE_FOLDER + " AND "
                            + NoteColumns.PARENT_ID + "<>" + Notes.ID_TRASH_FOLER + ") OR "
                            + NoteColumns.ID + "=" + Notes.ID_CALL_RECORD_FOLDER, null, null)) {
                while (folderCursor != null && folderCursor.moveToNext()) {
                    // Print folder's name
                    String folderName;
                    // 通话记录文件夹使用固定的显示名，其它文件夹用摘要字段作名称。
                    if (folderCursor.getLong(NOTE_COLUMN_ID) == Notes.ID_CALL_RECORD_FOLDER) {
                        folderName = mContext.getString(R.string.call_record_folder_name);
                    } else {
                        folderName = folderCursor.getString(NOTE_COLUMN_SNIPPET);
                    }
                    if (!TextUtils.isEmpty(folderName)) {
                        ps.printf(getFormat(FORMAT_FOLDER_NAME), folderName);
                        ps.println();
                    }
                    exportFolderToText(folderCursor.getString(NOTE_COLUMN_ID), ps);
                }
            }
        }

        /**
         * 导出根目录下未归入任何文件夹的便签（父 ID 为 0，回收站中的便签自然不在其中）。
         *
         * @param ps 目标打印流
         */
        private void exportRootNotes(PrintStream ps) {
            // Export notes in root's folder
            try (Cursor noteCursor = mContext.getContentResolver().query(
                    Notes.CONTENT_NOTE_URI,
                    NOTE_PROJECTION,
                    NoteColumns.TYPE + "=" + Notes.TYPE_NOTE + " AND " + NoteColumns.PARENT_ID
                            + "=" + Notes.ID_ROOT_FOLDER, null, null)) {
                while (noteCursor != null && noteCursor.moveToNext()) {
                    ps.println(String.format(getFormat(FORMAT_NOTE_DATE), DateFormat.format(
                            mContext.getString(R.string.format_datetime_mdhm),
                            noteCursor.getLong(NOTE_COLUMN_MODIFIED_DATE))));
                    // Query data belong to this note
                    exportNoteToText(noteCursor.getString(NOTE_COLUMN_ID), ps);
                }
            }
        }

        /**
         * Get a print stream pointed to the file {@generateExportedTextFile}
         * <p>
         * 创建（或覆盖）导出文件并返回指向它的 UTF-8 打印流。
         * </p>
         *
         * @return 打印流；文件创建或打开失败时返回 null
         */
        private PrintStream getExportToTextPrintStream() {
            File file = generateFileMountedOnSDcard(mContext, R.string.file_path,
                    R.string.file_name_txt_format);
            if (file == null) {
                Log.e(TAG, "create file to exported failed");
                return null;
            }
            mFileName = file.getName();
            mFileDirectory = file.getParent();
            try {
                return new PrintStream(file, EXPORT_CHARSET);
            } catch (FileNotFoundException | UnsupportedEncodingException e) {
                Log.e(TAG, "open exported file failed", e);
                return null;
            }
        }
    }

    /**
     * Generate the text file to store imported data
     * <p>
     * 在应用专属外部目录（无需任何权限，分区存储下也可写）中确定导出文件的位置；
     * 子目录不存在时先创建，文件名按当前日期格式化生成。
     * </p>
     *
     * @param context             上下文
     * @param filePathResId       子目录路径字符串资源 ID
     * @param fileNameFormatResId 文件名格式字符串资源 ID
     * @return 导出文件（尚未创建内容）；目录不可用时返回 null
     */
    // S5324：导出是用户主动发起的操作，目的就是让用户能取到这个文件，所以放在外部目录；
    // 用应用专属目录而不是存储卡根目录以缩小暴露范围（Android 10 及以下，有存储权限的应用仍可读）
    @SuppressWarnings("java:S5324")
    private static File generateFileMountedOnSDcard(Context context, int filePathResId, int fileNameFormatResId) {
        File root = context.getExternalFilesDir(null);
        if (root == null) {
            Log.e(TAG, "external files dir is not available");
            return null;
        }
        File fileDir = new File(root, context.getString(filePathResId));
        if (!fileDir.isDirectory() && !fileDir.mkdirs()) {
            Log.e(TAG, "create export directory failed: " + fileDir);
            return null;
        }
        // 在目录后追加按日期格式化的文件名。
        return new File(fileDir, context.getString(
                fileNameFormatResId,
                DateFormat.format(context.getString(R.string.format_date_ymd),
                        System.currentTimeMillis())));
    }
}


