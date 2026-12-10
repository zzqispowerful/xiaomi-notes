package net.micode.notes;

import static org.junit.Assert.assertNull;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import net.micode.notes.data.Contact;

import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;

/** 回归测试：没有读取联系人权限时，打开通话记录文件夹不应崩溃。 */
@RunWith(AndroidJUnit4.class)
public class ContactPermissionTest {

    @Test
    public void getContactWithoutPermissionReturnsNull() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        // 已手动授权的设备上无法构造前置条件，跳过
        Assume.assumeTrue(context.checkSelfPermission(Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED);

        assertNull(Contact.getContact(context, "13800000000"));
    }
}
