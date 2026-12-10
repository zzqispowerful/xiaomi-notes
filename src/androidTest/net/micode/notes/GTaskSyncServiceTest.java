package net.micode.notes;

import static org.junit.Assert.assertEquals;

import android.app.Service;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import net.micode.notes.gtask.remote.GTaskSyncService;

import org.junit.Test;
import org.junit.runner.RunWith;

/** {@link GTaskSyncService} 被系统重启时的行为测试。 */
@RunWith(AndroidJUnit4.class)
public class GTaskSyncServiceTest {

    /** 系统重启服务时 intent 为 null：不崩溃，且不要求再次重启。 */
    @Test
    public void nullIntentDoesNotCrash() {
        GTaskSyncService service = new GTaskSyncService();

        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(null, 0, 1));
    }
}
