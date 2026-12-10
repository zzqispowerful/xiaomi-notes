package net.micode.notes.tool;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import net.micode.notes.data.Notes;

import org.junit.Test;

/** {@link TrashPolicy} 的单元测试。 */
public class TrashPolicyTest {
    private static final long ROOT = Notes.ID_ROOT_FOLDER;
    private static final long FOLDER = 12;

    /** 只有正数 ID 可以移动，系统文件夹不行。 */
    @Test
    public void onlyUserRecordsAreMovable() {
        assertTrue(TrashPolicy.isMovable(1));
        assertTrue(TrashPolicy.isMovable(Long.MAX_VALUE));
        assertFalse(TrashPolicy.isMovable(Notes.ID_ROOT_FOLDER));
        assertFalse(TrashPolicy.isMovable(Notes.ID_TEMPARAY_FOLDER));
        assertFalse(TrashPolicy.isMovable(Notes.ID_CALL_RECORD_FOLDER));
        assertFalse(TrashPolicy.isMovable(Notes.ID_TRASH_FOLER));
        assertFalse(TrashPolicy.isMovable(Long.MIN_VALUE));
    }

    /** 原文件夹仍在且不在回收站：回原处。 */
    @Test
    public void existingFolderIsKept() {
        assertEquals(FOLDER, TrashPolicy.resolveRestoreFolder(FOLDER, Notes.TYPE_FOLDER, ROOT));
    }

    /** 原文件夹已删除或已在回收站：回根目录。 */
    @Test
    public void missingOrTrashedFolderFallsBackToRoot() {
        assertEquals(ROOT, TrashPolicy.resolveRestoreFolder(FOLDER, null, ROOT));
        assertEquals(ROOT, TrashPolicy.resolveRestoreFolder(FOLDER, Notes.TYPE_FOLDER,
                Notes.ID_TRASH_FOLER));
    }

    /** 原文件夹的 ID 被便签复用时不能把便签放到便签里。 */
    @Test
    public void reusedIdThatIsNotAFolderFallsBackToRoot() {
        assertEquals(ROOT, TrashPolicy.resolveRestoreFolder(FOLDER, Notes.TYPE_NOTE, ROOT));
    }

    /** 系统文件夹作为原位置：通话记录保留，其余回根目录。 */
    @Test
    public void systemOrigins() {
        assertEquals(Notes.ID_CALL_RECORD_FOLDER, TrashPolicy.resolveRestoreFolder(
                Notes.ID_CALL_RECORD_FOLDER, Notes.TYPE_SYSTEM, ROOT));
        assertEquals(ROOT, TrashPolicy.resolveRestoreFolder(ROOT, Notes.TYPE_SYSTEM, ROOT));
        assertEquals(ROOT, TrashPolicy.resolveRestoreFolder(
                Notes.ID_TEMPARAY_FOLDER, Notes.TYPE_SYSTEM, ROOT));
        assertEquals(ROOT, TrashPolicy.resolveRestoreFolder(
                Notes.ID_TRASH_FOLER, Notes.TYPE_SYSTEM, ROOT));
        assertEquals(ROOT, TrashPolicy.resolveRestoreFolder(-100, null, ROOT));
    }
}
