package net.micode.notes.tool;

import android.appwidget.AppWidgetManager;
import android.content.ContentProviderOperation;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.OperationApplicationException;
import android.database.Cursor;
import android.net.Uri;
import android.os.RemoteException;
import android.util.Log;

import net.micode.notes.data.Notes;
import net.micode.notes.data.Notes.NoteColumns;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

/**
 * 回收站操作：移入、恢复、彻底删除、清空。
 * <p>
 * 回收站就是系统文件夹 {@link Notes#ID_TRASH_FOLER}，移入时把原文件夹记在
 * {@link NoteColumns#ORIGIN_PARENT_ID}。所有方法都访问数据库，调用方自行决定线程。
 * </p>
 */
public final class TrashManager {
    private static final String TAG = "TrashManager";

    /** 「父文件夹是某个 ID」的查询条件 */
    private static final String PARENT_SELECTION = NoteColumns.PARENT_ID + "=?";

    private TrashManager() {
    }

    /**
     * 把记录移入回收站并记下原文件夹。系统文件夹、不存在或已在回收站的记录会被跳过。
     * 传入文件夹时，其中的便签由数据库触发器一并移入（同步模式删除文件夹用）。
     *
     * @param resolver 内容解析器
     * @param noteIds  待移入的记录 ID
     * @return 提交成功返回 true
     */
    public static boolean moveToTrash(ContentResolver resolver, Set<Long> noteIds) {
        ArrayList<ContentProviderOperation> operations = new ArrayList<>();
        for (long id : noteIds) {
            if (!TrashPolicy.isMovable(id)) {
                Log.e(TAG, "Don't trash system folder " + id);
                continue;
            }
            long[] row = queryNote(resolver, id, NoteColumns.PARENT_ID);
            // 不存在的记录跳过；已在回收站的不能再写一次，否则原文件夹会被记成回收站
            if (row.length > 0 && row[0] != Notes.ID_TRASH_FOLER) {
                operations.add(newUpdate(id)
                        .withValue(NoteColumns.PARENT_ID, Notes.ID_TRASH_FOLER)
                        .withValue(NoteColumns.ORIGIN_PARENT_ID, row[0])
                        .withValue(NoteColumns.LOCAL_MODIFIED, 1)
                        .build());
            }
        }
        return apply(resolver, operations);
    }

    /**
     * 本地（未开启同步）模式删除文件夹：便签移入回收站，空文件夹物理删除。
     * 这些便签之后恢复时回到根目录。同步模式请改用 {@link #moveToTrash}，
     * 让整个文件夹留在回收站里等同步逻辑删除云端数据。
     *
     * @param resolver 内容解析器
     * @param folderId 用户文件夹 ID
     * @return 文件夹已删除返回 true
     */
    public static boolean trashFolder(ContentResolver resolver, long folderId) {
        if (!TrashPolicy.isMovable(folderId)) {
            Log.e(TAG, "Don't delete system folder " + folderId);
            return false;
        }
        Set<Long> children = new HashSet<>();
        // 子便签列表查询失败或便签没有移走时不能删文件夹，否则级联触发器会把它们物理删除
        if (!collectChildIds(resolver, folderId, children) || !moveToTrash(resolver, children)) {
            return false;
        }
        forgetOrigin(resolver, folderId);
        return resolver.delete(noteUri(folderId),
                NoteColumns.TYPE + "=" + Notes.TYPE_FOLDER, null) > 0;
    }

    /**
     * 从回收站恢复：原文件夹仍可用则回原处，否则回根目录；不在回收站的记录会被跳过。
     * 同时解除桌面小部件绑定，因为删除期间该小部件可能已经绑定了新便签。
     *
     * @param resolver 内容解析器
     * @param ids      待恢复的记录 ID
     * @return 提交成功返回 true
     */
    public static boolean restore(ContentResolver resolver, Set<Long> ids) {
        ArrayList<ContentProviderOperation> operations = new ArrayList<>();
        for (long id : ids) {
            long[] row = queryNote(resolver, id,
                    NoteColumns.PARENT_ID, NoteColumns.ORIGIN_PARENT_ID);
            if (row.length == 0 || row[0] != Notes.ID_TRASH_FOLER) {
                continue;
            }
            // 原文件夹记录用完即清零，避免下次被触发器移入回收站时沿用旧值
            operations.add(newUpdate(id)
                    .withValue(NoteColumns.PARENT_ID, findRestoreFolder(resolver, row[1]))
                    .withValue(NoteColumns.ORIGIN_PARENT_ID, Notes.ID_ROOT_FOLDER)
                    .withValue(NoteColumns.WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                    .withValue(NoteColumns.WIDGET_TYPE, Notes.TYPE_WIDGET_INVALIDE)
                    .withValue(NoteColumns.LOCAL_MODIFIED, 1)
                    .build());
        }
        return apply(resolver, operations);
    }

    /**
     * 彻底删除回收站中的记录，正文数据由触发器级联删除。不在回收站的记录不受影响。
     *
     * @param resolver 内容解析器
     * @param ids      待删除的记录 ID
     * @return 提交成功返回 true
     */
    public static boolean deleteForever(ContentResolver resolver, Set<Long> ids) {
        ArrayList<ContentProviderOperation> operations = new ArrayList<>();
        for (long id : ids) {
            if (TrashPolicy.isMovable(id)) {
                operations.add(ContentProviderOperation.newDelete(noteUri(id))
                        .withSelection(PARENT_SELECTION, trashArgs())
                        .build());
            }
        }
        return apply(resolver, operations);
    }

    /**
     * 清空回收站。
     *
     * @param resolver 内容解析器
     * @return 直接删除的记录数
     */
    public static int emptyTrash(ContentResolver resolver) {
        return resolver.delete(Notes.CONTENT_NOTE_URI, PARENT_SELECTION, trashArgs());
    }

    /**
     * 查出原文件夹的现状，交给 {@link TrashPolicy} 决定恢复位置。
     *
     * @param resolver 内容解析器
     * @param originId 记录的原文件夹 ID
     * @return 恢复目标文件夹 ID
     */
    private static long findRestoreFolder(ContentResolver resolver, long originId) {
        long[] folder = queryNote(resolver, originId, NoteColumns.TYPE, NoteColumns.PARENT_ID);
        if (folder.length == 0) {
            return TrashPolicy.resolveRestoreFolder(originId, null, Notes.ID_ROOT_FOLDER);
        }
        return TrashPolicy.resolveRestoreFolder(originId, (int) folder[0], folder[1]);
    }

    /**
     * 文件夹即将物理删除时，把回收站里指向它的原文件夹记录改为根目录。
     * 否则它的 ID 被新文件夹复用后，便签会恢复到不相干的文件夹里。
     *
     * @param resolver 内容解析器
     * @param folderId 即将删除的文件夹 ID
     */
    private static void forgetOrigin(ContentResolver resolver, long folderId) {
        ContentValues values = new ContentValues();
        values.put(NoteColumns.ORIGIN_PARENT_ID, Notes.ID_ROOT_FOLDER);
        resolver.update(Notes.CONTENT_NOTE_URI, values,
                PARENT_SELECTION + " AND " + NoteColumns.ORIGIN_PARENT_ID + "=?",
                new String[] { String.valueOf(Notes.ID_TRASH_FOLER), String.valueOf(folderId) });
    }

    /**
     * 读取一条记录的若干整数列。用条件查询而不是单条 URI，因为后者不接受负数 ID。
     *
     * @param resolver 内容解析器
     * @param id       记录 ID
     * @param columns  要读取的列
     * @return 与 columns 顺序一致的值；记录不存在或查询失败时返回空数组
     */
    private static long[] queryNote(ContentResolver resolver, long id, String... columns) {
        try (Cursor cursor = resolver.query(Notes.CONTENT_NOTE_URI, columns,
                NoteColumns.ID + "=?", new String[] { String.valueOf(id) }, null)) {
            if (cursor == null || !cursor.moveToFirst()) {
                return new long[0];
            }
            long[] values = new long[columns.length];
            for (int i = 0; i < columns.length; i++) {
                values[i] = cursor.getLong(i);
            }
            return values;
        }
    }

    /**
     * 查询文件夹下的记录 ID。
     *
     * @param resolver 内容解析器
     * @param folderId 文件夹 ID
     * @param ids      接收结果的集合
     * @return 查询成功返回 true；失败返回 false（与「空文件夹」区分开）
     */
    private static boolean collectChildIds(ContentResolver resolver, long folderId,
            Set<Long> ids) {
        try (Cursor cursor = resolver.query(Notes.CONTENT_NOTE_URI,
                new String[] { NoteColumns.ID }, PARENT_SELECTION,
                new String[] { String.valueOf(folderId) }, null)) {
            if (cursor == null) {
                Log.e(TAG, "Query folder failed " + folderId);
                return false;
            }
            while (cursor.moveToNext()) {
                ids.add(cursor.getLong(0));
            }
            return true;
        }
    }

    /**
     * 批量提交操作。
     *
     * @param resolver   内容解析器
     * @param operations 操作列表，可为空
     * @return 成功返回 true
     */
    private static boolean apply(ContentResolver resolver,
            ArrayList<ContentProviderOperation> operations) {
        if (operations.isEmpty()) {
            return true;
        }
        try {
            resolver.applyBatch(Notes.AUTHORITY, operations);
            return true;
        } catch (RemoteException | OperationApplicationException e) {
            Log.e(TAG, "Apply trash operations failed", e);
            return false;
        }
    }

    /** @return 更新单条记录的操作构造器 */
    private static ContentProviderOperation.Builder newUpdate(long id) {
        return ContentProviderOperation.newUpdate(noteUri(id));
    }

    /** @return 单条记录的 URI */
    private static Uri noteUri(long id) {
        return ContentUris.withAppendedId(Notes.CONTENT_NOTE_URI, id);
    }

    /** @return 配合 {@link #PARENT_SELECTION} 查回收站内容的参数 */
    private static String[] trashArgs() {
        return new String[] { String.valueOf(Notes.ID_TRASH_FOLER) };
    }
}
