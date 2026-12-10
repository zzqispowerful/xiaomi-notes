/*
 * Copyright (c) 2010-2011, The MiCode Open Source Community (www.micode.net)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *        http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package net.micode.notes.gtask.data;

import android.database.Cursor;

import org.json.JSONObject;

/**
 * Google Tasks 同步节点的抽象基类，是 gtask.data 包中所有远端对象（任务与列表）的公共模型。
 *
 * <p>职责：保存一个同步节点共有的远端属性（gid、名称、最后修改时间、删除标记），
 * 并声明子类必须实现的「生成远端动作 JSON、与本地 JSON 互转、判定同步动作」等能力；
 * 同时集中定义 getSyncAction 可能返回的 SYNC_ACTION_* 动作常量。
 *
 * <p>主要协作类：子类 Task（一条便签对应一个远端任务）、TaskList（一个文件夹对应一个
 * 远端列表）、MetaData；同步总控 GTaskManager 通过 getSyncAction(Cursor) 决定每条记录
 * 该做何种同步动作，GTaskClient 通过 getCreateAction(int) 与 getUpdateAction(int)
 * 生成发往 Google Tasks 的动作 JSON。
 *
 * <p>应用位置：位于 Google Tasks 同步子系统的「数据模型层」，是本地数据库（NotesProvider
 * 经 ContentResolver 暴露的 note 表、data 表）与远端 JSON 之间的抽象桥梁；本类自身不直接
 * 访问数据库或网络，具体读写由 SqlNote、SqlData 与 GTaskClient 完成。
 */
public abstract class Node {
    // 以下 SYNC_ACTION_* 是 getSyncAction 的返回值，表示一次同步中「该对这条记录做什么」；
    // GTaskManager.doContentSync 用 switch 把这些动作分派到新增、删除、更新等具体操作。
    /** 两端都无改动，无需同步。 */
    public static final int SYNC_ACTION_NONE = 0;

    /** 本地新增，需要把节点创建到远端。 */
    public static final int SYNC_ACTION_ADD_REMOTE = 1;

    /** 远端新增，需要把节点创建到本地。 */
    public static final int SYNC_ACTION_ADD_LOCAL = 2;

    /** 本地已删除，需要删除远端对应节点。 */
    public static final int SYNC_ACTION_DEL_REMOTE = 3;

    /** 远端已删除，需要删除本地对应记录。 */
    public static final int SYNC_ACTION_DEL_LOCAL = 4;

    /** 仅本地有修改，需要用本地内容更新远端。 */
    public static final int SYNC_ACTION_UPDATE_REMOTE = 5;

    /** 仅远端有修改，需要用远端内容更新本地。 */
    public static final int SYNC_ACTION_UPDATE_LOCAL = 6;

    /** 两端都修改过，存在冲突，需按策略取舍。 */
    public static final int SYNC_ACTION_UPDATE_CONFLICT = 7;

    /** 判定过程出错（如 id 不匹配、捕获到异常），视为错误状态。 */
    public static final int SYNC_ACTION_ERROR = 8;

    /** 远端 Google Tasks 的全局唯一 id；本地新建、尚未同步到远端时为 null。 */
    private String mGid;

    /** 节点显示名称：对任务是便签标题，对列表是文件夹名。 */
    private String mName;

    /** 远端最后修改时间戳，用于与本地 SYNC_ID 比较判断是否有一端更新。 */
    private long mLastModified;

    /** 远端删除标记；更新动作会把它写入 entity_delta.deleted。 */
    private boolean mDeleted;

    /**
     * 构造一个默认节点：把各字段初始化为「尚无远端信息」的状态。
     * gid 为 null 表示尚未分配远端 id，名称为空串，时间戳为 0，删除标记为 false。
     */
    public Node() {
        mGid = null;
        mName = "";
        mLastModified = 0;
        mDeleted = false;
    }

    /**
     * 生成「在远端新建本节点」的动作 JSON，由 GTaskClient.createTask/createTaskList 提交。
     * @param actionId 本次同步批次内的动作序号
     * @return 描述 create 动作的 JSONObject
     */
    public abstract JSONObject getCreateAction(int actionId);

    /**
     * 生成「把本节点内容更新到远端」的动作 JSON，由 GTaskClient.addUpdateNode 累积后提交。
     * @param actionId 本次同步批次内的动作序号
     * @return 描述 update 动作的 JSONObject
     */
    public abstract JSONObject getUpdateAction(int actionId);

    /**
     * 用远端返回的 JSON 填充本节点字段（按字段是否存在做局部更新）。
     * @param js 远端实体 JSON，可为 null
     */
    public abstract void setContentByRemoteJSON(JSONObject js);

    /**
     * 用本地便签 JSON（SqlNote.getContent 的输出）填充本节点字段，用于把本地改动写回远端。
     * @param js 本地内容 JSON
     */
    public abstract void setContentByLocalJSON(JSONObject js);

    /**
     * 把本节点内容转换为可写入本地数据库的 JSON（SqlNote.setContent 的输入）。
     * @return 本地内容 JSON，内容为空时子类可返回 null
     */
    public abstract JSONObject getLocalJSONFromContent();

    /**
     * 依据本地数据库游标判定本节点应执行的同步动作，是同步决策的状态机入口。
     * @param c 指向本地 note 表当前行的 Cursor
     * @return SYNC_ACTION_* 常量之一
     */
    public abstract int getSyncAction(Cursor c);

    /**
     * 设置远端全局 id。
     * @param gid 远端 Google Tasks 分配的 id
     */
    public void setGid(String gid) {
        this.mGid = gid;
    }

    /**
     * 设置节点显示名称。
     * @param name 便签标题或文件夹名
     */
    public void setName(String name) {
        this.mName = name;
    }

    /**
     * 设置远端最后修改时间戳。
     * @param lastModified 远端时间戳
     */
    public void setLastModified(long lastModified) {
        this.mLastModified = lastModified;
    }

    /**
     * 设置远端删除标记。
     * @param deleted 是否已在远端删除
     */
    public void setDeleted(boolean deleted) {
        this.mDeleted = deleted;
    }

    /**
     * 获取远端全局 id。
     * @return 远端 id，未同步时为 null
     */
    public String getGid() {
        return this.mGid;
    }

    /**
     * 获取节点显示名称。
     * @return 便签标题或文件夹名
     */
    public String getName() {
        return this.mName;
    }

    /**
     * 获取远端最后修改时间戳。
     * @return 远端时间戳
     */
    public long getLastModified() {
        return this.mLastModified;
    }

    /**
     * 获取远端删除标记。
     * @return 是否已在远端删除
     */
    public boolean getDeleted() {
        return this.mDeleted;
    }

}
