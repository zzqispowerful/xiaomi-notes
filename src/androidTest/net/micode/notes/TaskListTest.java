package net.micode.notes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import net.micode.notes.gtask.data.Task;
import net.micode.notes.gtask.data.TaskList;
import net.micode.notes.tool.GTaskStringUtils;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

/** 同步模型 {@link TaskList} / {@link Task} 的回归测试。 */
@RunWith(AndroidJUnit4.class)
public class TaskListTest {

    /** 连续追加时，每个任务的前驱是上一个任务，首个任务没有前驱。 */
    @Test
    public void addChildTaskBuildsPriorSiblingChain() {
        TaskList list = new TaskList();
        Task first = new Task();
        Task second = new Task();
        Task third = new Task();

        assertTrue(list.addChildTask(first));
        assertTrue(list.addChildTask(second));
        assertTrue(list.addChildTask(third));

        assertNull(first.getPriorSibling());
        assertSame(first, second.getPriorSibling());
        assertSame(second, third.getPriorSibling());
        assertSame(list, third.getParent());
    }

    /** 重复添加和添加 null 被拒绝，原有链不变。 */
    @Test
    public void addChildTaskRejectsDuplicateAndNull() {
        TaskList list = new TaskList();
        Task task = new Task();
        list.addChildTask(task);

        assertFalse(list.addChildTask(task));
        assertFalse(list.addChildTask(null));

        assertEquals(1, list.getChildTaskCount());
        assertNull(task.getPriorSibling());
    }

    /** null、空对象、缺字段的本地 JSON 都只告警，不抛异常也不改名字。 */
    @Test
    public void setContentByLocalJsonIgnoresIncompleteInput() throws JSONException {
        JSONObject onlyNote = new JSONObject()
                .put(GTaskStringUtils.META_HEAD_NOTE, new JSONObject());
        Task task = new Task();
        TaskList list = new TaskList();

        task.setContentByLocalJSON(null);
        task.setContentByLocalJSON(new JSONObject());
        task.setContentByLocalJSON(onlyNote);
        list.setContentByLocalJSON(null);
        list.setContentByLocalJSON(new JSONObject());

        assertEquals("", task.getName());
        assertEquals("", list.getName());
    }
}
