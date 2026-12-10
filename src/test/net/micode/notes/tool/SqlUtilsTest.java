package net.micode.notes.tool;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** {@link SqlUtils} 的单元测试。 */
public class SqlUtilsTest {
    private static final String UPDATE = "UPDATE note SET version=version+1";

    /** 普通文本不变，三种特殊字符被转义。 */
    @Test
    public void escapeLikeEscapesWildcards() {
        assertEquals("", SqlUtils.escapeLike(""));
        assertEquals("abc 便签", SqlUtils.escapeLike("abc 便签"));
        assertEquals("100\\%", SqlUtils.escapeLike("100%"));
        assertEquals("a\\_b", SqlUtils.escapeLike("a_b"));
        assertEquals("c:\\\\dir", SqlUtils.escapeLike("c:\\dir"));
        assertEquals("\\\\\\%\\_", SqlUtils.escapeLike("\\%_"));
    }

    /** id 和条件都没有时更新全部行。 */
    @Test
    public void sqlWithoutFilterUpdatesAllRows() {
        assertEquals(UPDATE, SqlUtils.buildIncreaseVersionSql(-1, null));
        assertEquals(UPDATE, SqlUtils.buildIncreaseVersionSql(0, ""));
    }

    /** 只有 id、只有条件、两者都有。 */
    @Test
    public void sqlCombinesIdAndSelection() {
        assertEquals(UPDATE + " WHERE _id=5", SqlUtils.buildIncreaseVersionSql(5, null));
        assertEquals(UPDATE + " WHERE widget_id=?",
                SqlUtils.buildIncreaseVersionSql(-1, "widget_id=?"));
        assertEquals(UPDATE + " WHERE _id=5 AND (a=? OR b=?)",
                SqlUtils.buildIncreaseVersionSql(5, "a=? OR b=?"));
    }

    /** 参数原样传递（引号、$、反斜杠不做任何改写）。 */
    @Test
    public void bindArgsKeepValues() {
        String[] args = { "it's \"x\"", "$1", "a\\b" };
        assertArrayEquals(args, SqlUtils.buildBindArgs("a=? AND b=? AND c=?", args));
    }

    /** 参数为 null 或没有条件时给空数组。 */
    @Test
    public void bindArgsAreEmptyWhenUnused() {
        assertArrayEquals(new Object[0], SqlUtils.buildBindArgs("type=0", null));
        assertArrayEquals(new Object[0], SqlUtils.buildBindArgs(null, new String[] { "1" }));
        assertArrayEquals(new Object[0], SqlUtils.buildBindArgs("", new String[] { "1" }));
    }
}
