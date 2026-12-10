package net.micode.notes.tool;

import net.micode.notes.data.Notes.NoteColumns;

/**
 * 便签列表的排序方式（只引用编译期常量，可在 JVM 上单元测试）。
 * <p>
 * 枚举顺序与资源数组 {@code note_sort_order_entries} 的顺序一一对应，
 * 排序对话框按下标互相换算。
 */
public enum NoteSortOrder {

    /** 最近修改的在前（默认） */
    MODIFIED(NoteColumns.MODIFIED_DATE + " DESC"),

    /** 最近创建的在前 */
    CREATED(NoteColumns.CREATED_DATE + " DESC"),

    /**
     * 按内容首字排序。列表显示摘要时会去掉清单勾选标记（√、□）和开头空白，
     * 排序键也要同样处理，否则清单便签会全部挤在标记符号下面。
     */
    CONTENT("LTRIM(REPLACE(REPLACE(" + NoteColumns.SNIPPET + ",'√',''),'□',''),"
            + "' \t\r\n') COLLATE LOCALIZED ASC");

    /** 本排序方式独有的 ORDER BY 片段 */
    private final String mClause;

    NoteSortOrder(String clause) {
        mClause = clause;
    }

    /**
     * 取完整的 ORDER BY 子句。类型降序固定排在最前，保证文件夹永远在便签前面。
     *
     * @return 可直接作为 ContentResolver 查询 sortOrder 参数的字符串
     */
    public String getOrderBy() {
        return NoteColumns.TYPE + " DESC," + mClause;
    }

    /**
     * 取写入偏好设置的值。
     *
     * @return 枚举名
     */
    public String getStoredValue() {
        return name();
    }

    /**
     * 从偏好设置中的值还原排序方式。
     *
     * @param value 存储值，可能为 null 或无法识别
     * @return 匹配的排序方式；无法识别时返回默认的 {@link #MODIFIED}
     */
    public static NoteSortOrder fromStoredValue(String value) {
        for (NoteSortOrder order : values()) {
            if (order.getStoredValue().equals(value)) {
                return order;
            }
        }
        return MODIFIED;
    }
}
