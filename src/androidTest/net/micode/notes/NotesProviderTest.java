package net.micode.notes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import net.micode.notes.data.Notes;
import net.micode.notes.data.Notes.DataColumns;
import net.micode.notes.data.Notes.NoteColumns;
import net.micode.notes.data.Notes.TextNote;
import net.micode.notes.model.Note;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** {@link net.micode.notes.data.NotesProvider} 的搜索与版本号递增测试。 */
@RunWith(AndroidJUnit4.class)
public class NotesProviderTest {
    /** 本测试插入的便签 ID，结束时逐条删除 */
    private final List<Long> mNoteIds = new ArrayList<>();

    private Context mContext;
    private ContentResolver mResolver;

    /** 取得被测应用的上下文。 */
    @Before
    public void setUp() {
        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mResolver = mContext.getContentResolver();
    }

    /** 只删除自己插入的数据。 */
    @After
    public void tearDown() {
        for (long id : mNoteIds) {
            mResolver.delete(noteUri(id), null, null);
        }
    }

    /** 搜 '%' 只返回含百分号的便签。 */
    @Test
    public void searchPercentMatchesLiterally() {
        long with = insertNote("进度 100% 完成");
        long without = insertNote("没有特殊字符");

        assertSearch("%", with, without);
    }

    /** 搜 'a_b' 不匹配 'axb'。 */
    @Test
    public void searchUnderscoreMatchesLiterally() {
        long with = insertNote("变量 a_b");
        long without = insertNote("变量 axb");

        assertSearch("a_b", with, without);
        assertSearch("_", with, without);
    }

    /** 反斜杠是 ESCAPE 字符，本身也要能搜到。 */
    @Test
    public void searchBackslashMatchesLiterally() {
        long with = insertNote("路径 c:\\temp");
        long without = insertNote("路径 c:/temp");

        assertSearch("\\", with, without);
    }

    /** 参数含引号、'$'、反斜杠时更新不抛异常，version 加 1。 */
    @Test
    public void updateWithSpecialArgsIncreasesVersion() {
        String text = "it's \"quoted\" $1 \\ end";
        long id = insertNote(text);
        long version = getVersion(id);

        int count = mResolver.update(Notes.CONTENT_NOTE_URI, bgColor(1),
                NoteColumns.ID + "=? AND " + NoteColumns.SNIPPET + "=?",
                new String[] { String.valueOf(id), text });

        assertEquals(1, count);
        assertEquals(version + 1, getVersion(id));
    }

    /** 单条 URI 带 selection 参数时同样绑定生效。 */
    @Test
    public void updateItemWithSelectionIncreasesVersion() {
        long id = insertNote("item");
        long version = getVersion(id);

        mResolver.update(noteUri(id), bgColor(2), NoteColumns.SNIPPET + "<>?",
                new String[] { "x' OR '1'='1" });

        assertEquals(version + 1, getVersion(id));
    }

    /** selection 非空而 selectionArgs 为 null 时不再空指针。 */
    @Test
    public void updateWithSelectionWithoutArgsIncreasesVersion() {
        long id = insertNote("no args");
        long version = getVersion(id);

        mResolver.update(Notes.CONTENT_NOTE_URI, bgColor(3), NoteColumns.ID + "=" + id, null);

        assertEquals(version + 1, getVersion(id));
    }

    /**
     * 按应用保存便签的方式插入一条：先建 note 记录，再插文本数据（触发器写摘要）。
     * @param text 正文
     * @return 便签 ID
     */
    private long insertNote(String text) {
        long id = Note.getNewNoteId(mContext, Notes.ID_ROOT_FOLDER);
        mNoteIds.add(id);
        ContentValues values = new ContentValues();
        values.put(DataColumns.NOTE_ID, id);
        values.put(DataColumns.MIME_TYPE, TextNote.CONTENT_ITEM_TYPE);
        values.put(DataColumns.CONTENT, text);
        assertNotNull(mResolver.insert(Notes.CONTENT_DATA_URI, values));
        return id;
    }

    /**
     * 走应用内搜索 URI，断言命中目标、不含反例，且每条结果都确实包含关键字。
     * 库里可能有别的便签，所以不比较结果总数。
     */
    private void assertSearch(String keyword, long expected, long unexpected) {
        Uri uri = Uri.parse("content://" + Notes.AUTHORITY + "/search").buildUpon()
                .appendQueryParameter("pattern", keyword).build();
        Set<Long> ids = new HashSet<>();
        try (Cursor cursor = mResolver.query(uri, null, null, null, null)) {
            assertNotNull(cursor);
            while (cursor.moveToNext()) {
                long id = cursor.getLong(cursor.getColumnIndexOrThrow(NoteColumns.ID));
                ids.add(id);
                assertTrue(getSnippet(id).contains(keyword));
            }
        }
        assertTrue(ids.contains(expected));
        assertFalse(ids.contains(unexpected));
    }

    /** @return 便签当前的 version */
    private long getVersion(long id) {
        try (Cursor cursor = queryNote(id, NoteColumns.VERSION)) {
            return cursor.getLong(0);
        }
    }

    /** @return 便签摘要 */
    private String getSnippet(long id) {
        try (Cursor cursor = queryNote(id, NoteColumns.SNIPPET)) {
            return cursor.getString(0);
        }
    }

    /** @return 已定位到该便签那一行的游标 */
    private Cursor queryNote(long id, String column) {
        Cursor cursor = mResolver.query(noteUri(id), new String[] { column }, null, null, null);
        assertNotNull(cursor);
        assertTrue(cursor.moveToFirst());
        return cursor;
    }

    /** @return 单条便签的 URI */
    private static Uri noteUri(long id) {
        return ContentUris.withAppendedId(Notes.CONTENT_NOTE_URI, id);
    }

    /** @return 一个无害的更新内容 */
    private static ContentValues bgColor(int color) {
        ContentValues values = new ContentValues();
        values.put(NoteColumns.BG_COLOR_ID, color);
        return values;
    }
}
