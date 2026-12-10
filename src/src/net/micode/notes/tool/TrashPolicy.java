package net.micode.notes.tool;

import net.micode.notes.data.Notes;

/**
 * 回收站的判断规则（只引用编译期常量，可在 JVM 上单元测试）。
 * 数据库读写由 {@link TrashManager} 完成。
 */
public final class TrashPolicy {

    private TrashPolicy() {
    }

    /**
     * 判断一条记录是否允许移入回收站或从中彻底删除。
     * @param id note 表记录 ID
     * @return 系统文件夹（ID 小于等于 0）返回 false
     */
    public static boolean isMovable(long id) {
        return id > Notes.ID_ROOT_FOLDER;
    }

    /**
     * 决定回收站中的便签应恢复到哪个文件夹。
     * @param originId       删除前记录的原文件夹 ID
     * @param originType     原文件夹当前的 type；记录已不存在时为 null
     * @param originParentId 原文件夹当前的父 ID；记录不存在时忽略
     * @return 原文件夹仍可用时返回它，否则返回根目录
     */
    public static long resolveRestoreFolder(long originId, Integer originType,
            long originParentId) {
        // 通话记录文件夹是系统内置的，永远存在
        if (originId == Notes.ID_CALL_RECORD_FOLDER) {
            return originId;
        }
        // 数据库会复用已删除记录的 ID，所以还要确认该 ID 现在仍是一个文件夹
        boolean usable = isMovable(originId)
                && originType != null && originType == Notes.TYPE_FOLDER
                && originParentId != Notes.ID_TRASH_FOLER;
        return usable ? originId : Notes.ID_ROOT_FOLDER;
    }
}
