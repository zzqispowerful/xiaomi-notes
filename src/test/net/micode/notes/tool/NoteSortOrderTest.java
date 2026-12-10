package net.micode.notes.tool;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** {@link NoteSortOrder} 的单元测试。 */
public class NoteSortOrderTest {

    /** 每种排序方式存下去再读回来都是自己。 */
    @Test
    public void storedValueRoundTrips() {
        for (NoteSortOrder order : NoteSortOrder.values()) {
            assertEquals(order, NoteSortOrder.fromStoredValue(order.getStoredValue()));
        }
    }

    /** 没存过、空串、无法识别和大小写不符的值都回到默认。 */
    @Test
    public void invalidValueFallsBackToModified() {
        for (String value : new String[] { null, "", "TITLE", "created", " CREATED " }) {
            assertEquals(NoteSortOrder.MODIFIED, NoteSortOrder.fromStoredValue(value));
        }
    }

    /** 无论哪种方式，类型降序都排在最前，文件夹永远在便签前面。 */
    @Test
    public void foldersAlwaysComeFirst() {
        for (NoteSortOrder order : NoteSortOrder.values()) {
            assertTrue(order.getOrderBy().startsWith("type DESC,"));
        }
    }

    /** 时间排序用对应的列倒序。 */
    @Test
    public void dateOrdersUseTheirColumns() {
        assertEquals("type DESC,modified_date DESC", NoteSortOrder.MODIFIED.getOrderBy());
        assertEquals("type DESC,created_date DESC", NoteSortOrder.CREATED.getOrderBy());
    }

    /** 内容排序按本地化规则比较摘要，并忽略清单勾选标记。 */
    @Test
    public void contentOrderIsLocalizedAndIgnoresCheckMarks() {
        String orderBy = NoteSortOrder.CONTENT.getOrderBy();

        assertTrue(orderBy.contains("snippet"));
        assertTrue(orderBy.endsWith("COLLATE LOCALIZED ASC"));
        assertTrue(orderBy.contains("'√'"));
        assertTrue(orderBy.contains("'□'"));
    }
}
