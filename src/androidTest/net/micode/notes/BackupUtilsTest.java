package net.micode.notes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import net.micode.notes.data.Notes;
import net.micode.notes.tool.BackupUtils;
import net.micode.notes.tool.TrashManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

/** {@link BackupUtils#exportToText()} 在分区存储系统上的测试。 */
@RunWith(AndroidJUnit4.class)
public class BackupUtilsTest {
    private Context mContext;
    private NoteFixtures mFixtures;
    private File mExported;

    /** 取得被测应用的上下文。 */
    @Before
    public void setUp() {
        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mFixtures = new NoteFixtures(mContext);
    }

    /** 删除测试便签和含测试内容的导出文件。 */
    @After
    public void tearDown() {
        mFixtures.deleteAll();
        if (mExported != null) {
            assertTrue(mExported.delete());
        }
    }

    /** 导出成功，文件是 UTF-8，含根目录和文件夹里的中文，不含回收站内容。 */
    @Test
    public void exportWritesChineseTextAndSkipsTrash() throws IOException {
        mFixtures.createNote(Notes.ID_ROOT_FOLDER, "导出测试：根目录里的中文便签");
        long folder = mFixtures.createFolder("导出测试文件夹");
        mFixtures.createNote(folder, "导出测试：文件夹里的中文便签");
        long trashed = mFixtures.createNote(folder, "导出测试：已删除的便签");
        TrashManager.moveToTrash(mContext.getContentResolver(), Collections.singleton(trashed));
        BackupUtils backup = BackupUtils.getInstance(mContext);

        assertEquals(BackupUtils.STATE_SUCCESS, backup.exportToText());

        mExported = new File(backup.getExportedTextFileDir(), backup.getExportedTextFileName());
        assertTrue(mExported.getAbsolutePath()
                .startsWith(mContext.getExternalFilesDir(null).getAbsolutePath()));
        String text = read(mExported);
        assertTrue(text.contains("导出测试：根目录里的中文便签"));
        assertTrue(text.contains("导出测试文件夹"));
        assertTrue(text.contains("导出测试：文件夹里的中文便签"));
        assertFalse(text.contains("导出测试：已删除的便签"));
    }

    /** @return 按 UTF-8 读出的文件全文 */
    private static String read(File file) throws IOException {
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            byte[] bytes = new byte[(int) input.length()];
            input.readFully(bytes);
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }
}
