package net.micode.notes;

import static org.junit.Assert.assertNotNull;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;

import net.micode.notes.data.Notes;
import net.micode.notes.data.Notes.DataColumns;
import net.micode.notes.data.Notes.NoteColumns;
import net.micode.notes.data.Notes.TextNote;
import net.micode.notes.model.Note;

import java.util.ArrayList;
import java.util.List;

/** 仪器测试用的便签/文件夹构造器，记下自己建过的记录以便只清理它们。 */
final class NoteFixtures {
    private final Context mContext;
    private final ContentResolver mResolver;
    private final List<Long> mIds = new ArrayList<>();

    NoteFixtures(Context context) {
        mContext = context;
        mResolver = context.getContentResolver();
    }

    /** @return 新建的用户文件夹 ID */
    long createFolder(String name) {
        ContentValues values = new ContentValues();
        values.put(NoteColumns.SNIPPET, name);
        values.put(NoteColumns.TYPE, Notes.TYPE_FOLDER);
        Uri uri = mResolver.insert(Notes.CONTENT_NOTE_URI, values);
        long id = ContentUris.parseId(uri);
        mIds.add(id);
        return id;
    }

    /** @return 在指定文件夹中新建的文本便签 ID */
    long createNote(long folderId, String text) {
        long id = Note.getNewNoteId(mContext, folderId);
        mIds.add(id);
        ContentValues values = new ContentValues();
        values.put(DataColumns.NOTE_ID, id);
        values.put(DataColumns.MIME_TYPE, TextNote.CONTENT_ITEM_TYPE);
        values.put(DataColumns.CONTENT, text);
        assertNotNull(mResolver.insert(Notes.CONTENT_DATA_URI, values));
        return id;
    }

    /** @return 本对象建过的全部记录 ID */
    List<Long> ids() {
        return mIds;
    }

    /** 逐条删除建过的记录（无论现在位于哪个文件夹）。 */
    void deleteAll() {
        for (long id : mIds) {
            mResolver.delete(ContentUris.withAppendedId(Notes.CONTENT_NOTE_URI, id), null, null);
        }
    }
}
