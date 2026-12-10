package net.micode.notes.tool;

import net.micode.notes.data.Notes.NoteColumns;
import net.micode.notes.data.NotesDatabaseHelper.TABLE;

/**
 * 拼装 SQL 用到的纯逻辑（只引用编译期常量，可在 JVM 上单元测试）。
 */
public final class SqlUtils {
    /** LIKE 语句中 ESCAPE 子句使用的转义字符 */
    private static final char LIKE_ESCAPE_CHAR = '\\';

    private SqlUtils() {
    }

    /**
     * 转义 LIKE 模式中的特殊字符，使用户输入按字面匹配。
     * 使用时 SQL 必须带 {@code ESCAPE '\'}。
     * @param text 用户输入
     * @return 给 '\'、'%'、'_' 加上转义字符后的文本
     */
    public static String escapeLike(String text) {
        StringBuilder escaped = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == LIKE_ESCAPE_CHAR || c == '%' || c == '_') {
                escaped.append(LIKE_ESCAPE_CHAR);
            }
            escaped.append(c);
        }
        return escaped.toString();
    }

    /**
     * 拼出把便签 version 列 +1 的语句。selection 中的 '?' 原样保留，由 execSQL 绑定参数。
     * @param id 单条便签 ID；小于等于 0 时只按 selection 过滤
     * @param selection 调用方的 WHERE 条件，可为 null 或空
     * @return UPDATE 语句；id 与 selection 都没有时更新全部行
     */
    public static String buildIncreaseVersionSql(long id, String selection) {
        StringBuilder sql = new StringBuilder("UPDATE ").append(TABLE.NOTE)
                .append(" SET ").append(NoteColumns.VERSION)
                .append('=').append(NoteColumns.VERSION).append("+1");
        boolean hasSelection = selection != null && !selection.isEmpty();
        if (id > 0) {
            sql.append(" WHERE ").append(NoteColumns.ID).append('=').append(id);
            if (hasSelection) {
                // 加括号防止调用方条件里的 OR 与 ID 条件发生优先级混淆
                sql.append(" AND (").append(selection).append(')');
            }
        } else if (hasSelection) {
            sql.append(" WHERE ").append(selection);
        }
        return sql.toString();
    }

    /**
     * 整理与 {@link #buildIncreaseVersionSql(long, String)} 配套的绑定参数。
     * execSQL 不接受 null 数组；没有条件时语句里没有占位符，也不能传入参数。
     * @param selection 调用方的 WHERE 条件
     * @param selectionArgs 条件的实参，可为 null
     * @return 非 null 的绑定参数数组
     */
    public static Object[] buildBindArgs(String selection, String[] selectionArgs) {
        if (selection == null || selection.isEmpty() || selectionArgs == null) {
            return new Object[0];
        }
        Object[] bindArgs = new Object[selectionArgs.length];
        System.arraycopy(selectionArgs, 0, bindArgs, 0, selectionArgs.length);
        return bindArgs;
    }
}
