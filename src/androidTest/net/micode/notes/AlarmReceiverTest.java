package net.micode.notes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assume.assumeTrue;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import net.micode.notes.data.Notes;
import net.micode.notes.tool.TrashManager;
import net.micode.notes.ui.AlarmReceiver;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;

/** {@link AlarmReceiver} 到点后是否按便签状态发出通知。 */
@RunWith(AndroidJUnit4.class)
public class AlarmReceiverTest {
    /** 通知服务异步处理 notify，最长等这么久 */
    private static final long TIMEOUT_MILLIS = 5000;
    private static final long POLL_MILLIS = 100;
    /** 断言「不会出现」前的等待时间 */
    private static final long SETTLE_MILLIS = 1500;

    private Context mContext;
    private NotificationManager mManager;
    private NoteFixtures mFixtures;

    /** 取得上下文；Android 13+ 先授予通知权限。 */
    @Before
    public void setUp() {
        // getActiveNotifications 要 API 23
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.M);
        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mManager = mContext.getSystemService(NotificationManager.class);
        mFixtures = new NoteFixtures(mContext);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            InstrumentationRegistry.getInstrumentation().getUiAutomation().grantRuntimePermission(
                    mContext.getPackageName(), "android.permission.POST_NOTIFICATIONS");
        }
    }

    /** 撤掉本测试发出的通知并删除建过的便签。 */
    @After
    public void tearDown() {
        if (mFixtures == null) {
            return;
        }
        for (StatusBarNotification posted : mManager.getActiveNotifications()) {
            if (isFixtureTag(posted.getTag())) {
                mManager.cancel(posted.getTag(), posted.getId());
            }
        }
        mFixtures.deleteAll();
    }

    /** 存在的便签发出闹钟类通知，内容是首行摘要，并带点击和全屏意图。 */
    @Test
    public void existingNotePostsNotification() {
        long note = mFixtures.createNote(Notes.ID_ROOT_FOLDER, "提醒测试首行\n第二行");

        fire(note);

        Notification notification = awaitNotification(note);
        assertNotNull(notification);
        assertEquals("提醒测试首行",
                notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString());
        assertEquals(Notification.CATEGORY_ALARM, notification.category);
        assertNotNull(notification.contentIntent);
        assertNotNull(notification.fullScreenIntent);
    }

    /** 两条便签的通知互不覆盖。 */
    @Test
    public void differentNotesKeepSeparateNotifications() {
        long first = mFixtures.createNote(Notes.ID_ROOT_FOLDER, "提醒测试-甲");
        long second = mFixtures.createNote(Notes.ID_ROOT_FOLDER, "提醒测试-乙");

        fire(first);
        fire(second);

        assertNotNull(awaitNotification(first));
        assertNotNull(awaitNotification(second));
        assertNotNull(find(first));
    }

    /** 已彻底删除的便签不发通知。 */
    @Test
    public void missingNoteStaysSilent() {
        long note = mFixtures.createNote(Notes.ID_ROOT_FOLDER, "提醒测试-已删除");
        mContext.getContentResolver().delete(
                ContentUris.withAppendedId(Notes.CONTENT_NOTE_URI, note), null, null);

        fire(note);
        SystemClock.sleep(SETTLE_MILLIS);

        assertNull(find(note));
    }

    /** 回收站里的便签不发通知。 */
    @Test
    public void trashedNoteStaysSilent() {
        long note = mFixtures.createNote(Notes.ID_ROOT_FOLDER, "提醒测试-回收站");
        TrashManager.moveToTrash(mContext.getContentResolver(), Collections.singleton(note));

        fire(note);
        SystemClock.sleep(SETTLE_MILLIS);

        assertNull(find(note));
    }

    /** 像闹钟到点那样直接调用接收器。 */
    private void fire(long noteId) {
        Intent intent = new Intent(mContext, AlarmReceiver.class);
        intent.setData(ContentUris.withAppendedId(Notes.CONTENT_NOTE_URI, noteId));
        new AlarmReceiver().onReceive(mContext, intent);
    }

    /** @return 该便签的通知；超时仍没有则为 null */
    private Notification awaitNotification(long noteId) {
        long deadline = SystemClock.elapsedRealtime() + TIMEOUT_MILLIS;
        Notification notification = find(noteId);
        while (notification == null && SystemClock.elapsedRealtime() < deadline) {
            SystemClock.sleep(POLL_MILLIS);
            notification = find(noteId);
        }
        return notification;
    }

    /** @return 当前通知栏中以该便签 ID 为 tag 的通知，没有则为 null */
    private Notification find(long noteId) {
        for (StatusBarNotification posted : mManager.getActiveNotifications()) {
            if (String.valueOf(noteId).equals(posted.getTag())) {
                return posted.getNotification();
            }
        }
        return null;
    }

    /** @return 通知 tag 是否属于本测试建的便签 */
    private boolean isFixtureTag(String tag) {
        for (long id : mFixtures.ids()) {
            if (String.valueOf(id).equals(tag)) {
                return true;
            }
        }
        return false;
    }
}
