package net.micode.notes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import net.micode.notes.data.Notes;
import net.micode.notes.data.Notes.DataColumns;
import net.micode.notes.data.Notes.NoteColumns;
import net.micode.notes.tool.DataUtils;
import net.micode.notes.tool.TrashManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** {@link TrashManager} 在真实 ContentProvider 与触发器上的行为测试。 */
@RunWith(AndroidJUnit4.class)
public class TrashManagerTest {
    private ContentResolver mResolver;
    private NoteFixtures mFixtures;

    /** 取得被测应用的上下文。 */
    @Before
    public void setUp() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mResolver = context.getContentResolver();
        mFixtures = new NoteFixtures(context);
    }

    /** 只删除自己插入的数据。 */
    @After
    public void tearDown() {
        mFixtures.deleteAll();
    }

    /** 移入后原文件夹和搜索里都查不到，原位置被记下。 */
    @Test
    public void moveToTrashHidesNoteAndRecordsOrigin() {
        long folder = mFixtures.createFolder("回收站测试-移入");
        long note = mFixtures.createNote(folder, "回收站测试-移入内容");

        assertTrue(TrashManager.moveToTrash(mResolver, Collections.singleton(note)));

        assertFalse(childrenOf(folder).contains(note));
        assertFalse(childrenOf(Notes.ID_ROOT_FOLDER).contains(note));
        assertFalse(search("回收站测试-移入内容").contains(note));
        assertEquals(Notes.ID_TRASH_FOLER, column(note, NoteColumns.PARENT_ID));
        assertEquals(folder, column(note, NoteColumns.ORIGIN_PARENT_ID));
        assertEquals(1, column(note, NoteColumns.LOCAL_MODIFIED));
    }

    /** 重复移入不会把原位置覆盖成回收站。 */
    @Test
    public void movingTwiceKeepsOrigin() {
        long folder = mFixtures.createFolder("回收站测试-重复");
        long note = mFixtures.createNote(folder, "重复移入");

        TrashManager.moveToTrash(mResolver, Collections.singleton(note));
        TrashManager.moveToTrash(mResolver, Collections.singleton(note));

        assertEquals(folder, column(note, NoteColumns.ORIGIN_PARENT_ID));
    }

    /** 原文件夹还在时恢复到原处。 */
    @Test
    public void restoreReturnsToOriginalFolder() {
        long folder = mFixtures.createFolder("回收站测试-恢复");
        long note = mFixtures.createNote(folder, "恢复到原处");
        TrashManager.moveToTrash(mResolver, Collections.singleton(note));

        assertTrue(TrashManager.restore(mResolver, Collections.singleton(note)));

        assertEquals(folder, column(note, NoteColumns.PARENT_ID));
        assertTrue(childrenOf(folder).contains(note));
    }

    /** 本地删除文件夹：便签进回收站、文件夹消失，恢复后回根目录。 */
    @Test
    public void restoreAfterTrashFolderGoesToRoot() {
        long folder = mFixtures.createFolder("回收站测试-删文件夹");
        long inFolder = mFixtures.createNote(folder, "随文件夹删除");
        long deletedEarlier = mFixtures.createNote(folder, "先单独删除");
        TrashManager.moveToTrash(mResolver, Collections.singleton(deletedEarlier));

        assertTrue(TrashManager.trashFolder(mResolver, folder));

        assertFalse(DataUtils.existInNoteDatabase(mResolver, folder));
        assertEquals(Notes.ID_TRASH_FOLER, column(inFolder, NoteColumns.PARENT_ID));
        // 不再指向已删除的文件夹，避免 ID 复用后恢复错地方
        assertEquals(Notes.ID_ROOT_FOLDER, column(deletedEarlier, NoteColumns.ORIGIN_PARENT_ID));
        TrashManager.restore(mResolver, new HashSet<>(Arrays.asList(inFolder, deletedEarlier)));
        assertEquals(Notes.ID_ROOT_FOLDER, column(inFolder, NoteColumns.PARENT_ID));
        assertEquals(Notes.ID_ROOT_FOLDER, column(deletedEarlier, NoteColumns.PARENT_ID));
    }

    /** 原文件夹被别的途径物理删除后恢复到根目录。 */
    @Test
    public void restoreGoesToRootWhenFolderWasDeleted() {
        long folder = mFixtures.createFolder("回收站测试-原文件夹消失");
        long note = mFixtures.createNote(folder, "原文件夹消失");
        TrashManager.moveToTrash(mResolver, Collections.singleton(note));
        mResolver.delete(noteUri(folder), null, null);

        TrashManager.restore(mResolver, Collections.singleton(note));

        assertEquals(Notes.ID_ROOT_FOLDER, column(note, NoteColumns.PARENT_ID));
    }

    /** 同步模式删文件夹：整个文件夹进回收站，其中便签恢复时回根目录。 */
    @Test
    public void restoreGoesToRootWhenFolderIsInTrash() {
        long folder = mFixtures.createFolder("回收站测试-整个移入");
        long note = mFixtures.createNote(folder, "随文件夹整体移入");

        TrashManager.moveToTrash(mResolver, Collections.singleton(folder));

        assertEquals(Notes.ID_TRASH_FOLER, column(folder, NoteColumns.PARENT_ID));
        assertEquals(Notes.ID_TRASH_FOLER, column(note, NoteColumns.PARENT_ID));
        TrashManager.restore(mResolver, Collections.singleton(note));
        assertEquals(Notes.ID_ROOT_FOLDER, column(note, NoteColumns.PARENT_ID));
    }

    /** 彻底删除后 data 表记录也消失。 */
    @Test
    public void deleteForeverRemovesData() {
        long note = mFixtures.createNote(Notes.ID_ROOT_FOLDER, "彻底删除");
        TrashManager.moveToTrash(mResolver, Collections.singleton(note));
        assertEquals(1, dataCount(note));

        assertTrue(TrashManager.deleteForever(mResolver, Collections.singleton(note)));

        assertFalse(DataUtils.existInNoteDatabase(mResolver, note));
        assertEquals(0, dataCount(note));
    }

    /** 不在回收站的便签不会被「彻底删除」误删。 */
    @Test
    public void deleteForeverSkipsNotesOutsideTrash() {
        long note = mFixtures.createNote(Notes.ID_ROOT_FOLDER, "不在回收站");

        TrashManager.deleteForever(mResolver, Collections.singleton(note));

        assertTrue(DataUtils.existInNoteDatabase(mResolver, note));
    }

    /** 系统文件夹不受任何操作影响。 */
    @Test
    public void systemFoldersAreUntouched() {
        List<Integer> systemIds = Arrays.asList(Notes.ID_ROOT_FOLDER, Notes.ID_TEMPARAY_FOLDER,
                Notes.ID_CALL_RECORD_FOLDER, Notes.ID_TRASH_FOLER);
        Set<Long> ids = new HashSet<>();
        List<Long> parents = new ArrayList<>();
        for (long id : systemIds) {
            ids.add(id);
            parents.add(column(id, NoteColumns.PARENT_ID));
        }

        TrashManager.moveToTrash(mResolver, ids);
        TrashManager.restore(mResolver, ids);
        TrashManager.deleteForever(mResolver, ids);
        assertFalse(TrashManager.trashFolder(mResolver, Notes.ID_CALL_RECORD_FOLDER));

        for (int i = 0; i < systemIds.size(); i++) {
            assertEquals((long) parents.get(i),
                    column(systemIds.get(i), NoteColumns.PARENT_ID));
        }
    }

    /** 清空回收站；只有确认里面全是本测试的数据时才执行。 */
    @Test
    public void emptyTrashDeletesEverythingInTrash() {
        long note = mFixtures.createNote(Notes.ID_ROOT_FOLDER, "清空回收站");
        TrashManager.moveToTrash(mResolver, Collections.singleton(note));
        assumeTrue(mFixtures.ids().containsAll(childrenOf(Notes.ID_TRASH_FOLER)));

        TrashManager.emptyTrash(mResolver);

        assertTrue(childrenOf(Notes.ID_TRASH_FOLER).isEmpty());
        assertEquals(0, dataCount(note));
    }

    /** @return 记录某一整数列的当前值 */
    private long column(long id, String column) {
        try (Cursor cursor = mResolver.query(Notes.CONTENT_NOTE_URI, new String[] { column },
                NoteColumns.ID + "=?", new String[] { String.valueOf(id) }, null)) {
            assertTrue(cursor.moveToFirst());
            return cursor.getLong(0);
        }
    }

    /** @return 文件夹下的记录 ID */
    private Set<Long> childrenOf(long folderId) {
        return readIds(mResolver.query(Notes.CONTENT_NOTE_URI, new String[] { NoteColumns.ID },
                NoteColumns.PARENT_ID + "=?", new String[] { String.valueOf(folderId) }, null));
    }

    /** @return 应用内搜索命中的便签 ID */
    private Set<Long> search(String keyword) {
        Uri uri = Uri.parse("content://" + Notes.AUTHORITY + "/search").buildUpon()
                .appendQueryParameter("pattern", keyword).build();
        return readIds(mResolver.query(uri, null, null, null, null));
    }

    /** @return 游标第一列的全部值（会关闭游标） */
    private Set<Long> readIds(Cursor cursor) {
        Set<Long> ids = new HashSet<>();
        try (Cursor c = cursor) {
            while (c.moveToNext()) {
                ids.add(c.getLong(0));
            }
        }
        return ids;
    }

    /** @return 便签在 data 表中的行数 */
    private int dataCount(long noteId) {
        try (Cursor cursor = mResolver.query(Notes.CONTENT_DATA_URI,
                new String[] { DataColumns.ID }, DataColumns.NOTE_ID + "=?",
                new String[] { String.valueOf(noteId) }, null)) {
            return cursor.getCount();
        }
    }

    /** @return 单条记录的 URI */
    private static Uri noteUri(long id) {
        return ContentUris.withAppendedId(Notes.CONTENT_NOTE_URI, id);
    }
}
