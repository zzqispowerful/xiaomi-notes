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
import android.util.Log;

import net.micode.notes.data.Notes;
import net.micode.notes.data.Notes.NoteColumns;
import net.micode.notes.gtask.exception.ActionFailureException;
import net.micode.notes.tool.GTaskStringUtils;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;


/**
 * 一个文件夹在 Google Tasks 中的对应物（远端任务列表 / GROUP），是 Node 的另一个子类。
 *
 * <p>职责：保存列表排序下标 mIndex 与子任务列表 mChildren，维护子任务的 priorSibling 与
 * parent 引用以支撑远端排序与移动；实现把自身转换成远端 create/update 动作 JSON、与本地
 * 文件夹 JSON 互转，并通过 getSyncAction 判定同步方向（文件夹冲突时一律以本地为准）。
 *
 * <p>主要协作类：子任务 Task、GTaskClient（提交 create/update/move 动作）、GTaskManager
 * （initGTaskList 构建列表与子任务树、syncFolder 处理文件夹同步）、GTaskStringUtils（前缀与
 * 系统文件夹名常量）、SqlNote（本地文件夹名与类型）。
 *
 * <p>应用位置：gtask.data 包中的远端数据模型，与 Task 同属 Node 继承体系下层，表达「一个
 * 文件夹」；不直接访问数据库或网络。
 */
public class TaskList extends Node {
    /** 日志标签，取本类简单类名。 */
    private static final String TAG = TaskList.class.getSimpleName();

    /** 列表在远端中的排序下标，写入 create 动作的 index 字段。 */
    private int mIndex;

    /** 本列表下的子任务，按远端顺序排列。 */
    private ArrayList<Task> mChildren;

    /**
     * 构造一个空列表：初始化子任务集合，并把排序下标设为 1。
     */
    public TaskList() {
        super();
        mChildren = new ArrayList<Task>();
        // 下标从 1 起（Google Tasks 的列表序号），构造时给一个默认起始值。
        mIndex = 1;
    }

    /**
     * 生成「在远端新建本列表」的动作 JSON，由 GTaskClient.createTaskList 提交。
     * @param actionId 本次同步批次内的动作序号
     * @return 描述 create 动作的 JSONObject
     * @throws ActionFailureException 拼装 JSON 失败时抛出（包裹底层 JSONException）
     */
    public JSONObject getCreateAction(int actionId) {
        JSONObject js = new JSONObject();

        try {
            // action_type
            js.put(GTaskStringUtils.GTASK_JSON_ACTION_TYPE,
                    GTaskStringUtils.GTASK_JSON_ACTION_TYPE_CREATE);

            // action_id
            js.put(GTaskStringUtils.GTASK_JSON_ACTION_ID, actionId);

            // index
            js.put(GTaskStringUtils.GTASK_JSON_INDEX, mIndex);

            // entity_delta
            JSONObject entity = new JSONObject();
            entity.put(GTaskStringUtils.GTASK_JSON_NAME, getName());
            // creator_id 同 Task，按远端接口要求写字符串字面量 "null"。
            entity.put(GTaskStringUtils.GTASK_JSON_CREATOR_ID, "null");
            // 实体类型固定 GROUP，表示这是一个列表（文件夹）而非任务。
            entity.put(GTaskStringUtils.GTASK_JSON_ENTITY_TYPE,
                    GTaskStringUtils.GTASK_JSON_TYPE_GROUP);
            js.put(GTaskStringUtils.GTASK_JSON_ENTITY_DELTA, entity);

        } catch (JSONException e) {
            // JSON 错误转成 ActionFailureException，中断本次同步。
            Log.e(TAG, e.toString());
            e.printStackTrace();
            throw new ActionFailureException("fail to generate tasklist-create jsonobject");
        }

        return js;
    }

    /**
     * 生成「把本列表更新到远端」的动作 JSON，由 GTaskClient.addUpdateNode 累积后提交。
     * @param actionId 本次同步批次内的动作序号
     * @return 描述 update 动作的 JSONObject
     * @throws ActionFailureException 拼装 JSON 失败时抛出（包裹底层 JSONException）
     */
    public JSONObject getUpdateAction(int actionId) {
        JSONObject js = new JSONObject();

        try {
            // action_type
            js.put(GTaskStringUtils.GTASK_JSON_ACTION_TYPE,
                    GTaskStringUtils.GTASK_JSON_ACTION_TYPE_UPDATE);

            // action_id
            js.put(GTaskStringUtils.GTASK_JSON_ACTION_ID, actionId);

            // id
            js.put(GTaskStringUtils.GTASK_JSON_ID, getGid());

            // entity_delta
            JSONObject entity = new JSONObject();
            // name 与 deleted 一起写入，实现远端重命名与软删除。
            entity.put(GTaskStringUtils.GTASK_JSON_NAME, getName());
            entity.put(GTaskStringUtils.GTASK_JSON_DELETED, getDeleted());
            js.put(GTaskStringUtils.GTASK_JSON_ENTITY_DELTA, entity);

        } catch (JSONException e) {
            // 同上：JSON 错误转为 ActionFailureException 上报。
            Log.e(TAG, e.toString());
            e.printStackTrace();
            throw new ActionFailureException("fail to generate tasklist-update jsonobject");
        }

        return js;
    }

    /**
     * 用远端列表 JSON 填充本列表字段；与 Task 一样用 has 逐字段判断，做局部更新。
     * @param js 远端列表实体 JSON，可为 null
     * @throws ActionFailureException 字段类型不符时抛出（包裹底层 JSONException）
     */
    public void setContentByRemoteJSON(JSONObject js) {
        if (js != null) {
            try {
                // 列表只关心 id、last_modified、name 三个字段；缺失的保持原值。
                // id
                if (js.has(GTaskStringUtils.GTASK_JSON_ID)) {
                    setGid(js.getString(GTaskStringUtils.GTASK_JSON_ID));
                }

                // last_modified
                if (js.has(GTaskStringUtils.GTASK_JSON_LAST_MODIFIED)) {
                    setLastModified(js.getLong(GTaskStringUtils.GTASK_JSON_LAST_MODIFIED));
                }

                // name
                if (js.has(GTaskStringUtils.GTASK_JSON_NAME)) {
                    setName(js.getString(GTaskStringUtils.GTASK_JSON_NAME));
                }

            } catch (JSONException e) {
                // 字段类型不符时转成 ActionFailureException，中断本次同步。
                Log.e(TAG, e.toString());
                e.printStackTrace();
                throw new ActionFailureException("fail to get tasklist content from jsonobject");
            }
        }
    }

    /**
     * 用本地文件夹 JSON（SqlNote.getContent 的输出）还原列表名：普通文件夹取 snippet，
     * 系统文件夹按 id 映射为固定名；所有名字都加上 MIUI_FOLDER_PREFFIX 前缀。
     * @param js 本地文件夹 JSON
     */
    public void setContentByLocalJSON(JSONObject js) {
        // 入参为空或缺少 meta_note 时无内容可解析，告警后直接返回。
        if (js == null || !js.has(GTaskStringUtils.META_HEAD_NOTE)) {
            Log.w(TAG, "setContentByLocalJSON: nothing is avaiable");
            return;
        }

        try {
            JSONObject folder = js.getJSONObject(GTaskStringUtils.META_HEAD_NOTE);

            // 按本地 type 分两类：普通文件夹用 snippet 作名字，系统文件夹按固定 id 命名。
            if (folder.getInt(NoteColumns.TYPE) == Notes.TYPE_FOLDER) {
                String name = folder.getString(NoteColumns.SNIPPET);
                // 前缀用于把本应用管理的远端列表与用户自建列表区分开。
                setName(GTaskStringUtils.MIUI_FOLDER_PREFFIX + name);
            } else if (folder.getInt(NoteColumns.TYPE) == Notes.TYPE_SYSTEM) {
                // 系统文件夹只有根文件夹与通话记录文件夹两种，按 id 给出约定名。
                if (folder.getLong(NoteColumns.ID) == Notes.ID_ROOT_FOLDER)
                    setName(GTaskStringUtils.MIUI_FOLDER_PREFFIX + GTaskStringUtils.FOLDER_DEFAULT);
                else if (folder.getLong(NoteColumns.ID) == Notes.ID_CALL_RECORD_FOLDER)
                    setName(GTaskStringUtils.MIUI_FOLDER_PREFFIX
                            + GTaskStringUtils.FOLDER_CALL_NOTE);
                else
                    Log.e(TAG, "invalid system folder");
            } else {
                Log.e(TAG, "error type");
            }
        } catch (JSONException e) {
            // 字段缺失或类型异常时记录日志但不抛出，列表名可能保持未设置。
            Log.e(TAG, e.toString());
            e.printStackTrace();
        }
    }

    /**
     * 把列表转换为可写回本地数据库的文件夹 JSON：去掉名字前缀还原文件夹名，
     * 并把 Default、Call_Note 两个约定名识别为系统文件夹，其余为普通文件夹。
     * @return 本地文件夹 JSON，组装失败时返回 null
     */
    public JSONObject getLocalJSONFromContent() {
        try {
            JSONObject js = new JSONObject();
            JSONObject folder = new JSONObject();

            String folderName = getName();
            // 去掉 MIUI_FOLDER_PREFFIX 前缀还原本地文件夹名；没有前缀则原样使用。
            if (getName().startsWith(GTaskStringUtils.MIUI_FOLDER_PREFFIX))
                folderName = folderName.substring(GTaskStringUtils.MIUI_FOLDER_PREFFIX.length(),
                        folderName.length());
            folder.put(NoteColumns.SNIPPET, folderName);
            // Default 与 Call_Note 是系统文件夹约定名，写 TYPE_SYSTEM；其余写 TYPE_FOLDER。
            if (folderName.equals(GTaskStringUtils.FOLDER_DEFAULT)
                    || folderName.equals(GTaskStringUtils.FOLDER_CALL_NOTE))
                folder.put(NoteColumns.TYPE, Notes.TYPE_SYSTEM);
            else
                folder.put(NoteColumns.TYPE, Notes.TYPE_FOLDER);

            js.put(GTaskStringUtils.META_HEAD_NOTE, folder);

            return js;
        } catch (JSONException e) {
            // JSON 组装出错时记录日志并返回 null。
            Log.e(TAG, e.toString());
            e.printStackTrace();
            return null;
        }
    }

    /**
     * 文件夹的同步决策状态机：比 Task 简单，不校验本地 note id。
     * 本地未改动时比较 sync_id 与 lastModified；本地有改动时先校验 gtask_id，
     * 且无论时间戳是否一致都以本地为准（冲突不合并，直接 UPDATE_REMOTE）。
     * @param c 指向本地 note 表对应行的 Cursor
     * @return SYNC_ACTION_* 常量之一
     */
    public int getSyncAction(Cursor c) {
        try {
            // 本地未改动：比较 sync_id 与远端 lastModified，相等无动作、不等则远端更新本地。
            if (c.getInt(SqlNote.LOCAL_MODIFIED_COLUMN) == 0) {
                // there is no local update
                if (c.getLong(SqlNote.SYNC_ID_COLUMN) == getLastModified()) {
                    // no update both side
                    return SYNC_ACTION_NONE;
                } else {
                    // apply remote to local
                    return SYNC_ACTION_UPDATE_LOCAL;
                }
            } else {
                // 本地有改动：先校验 gtask_id；文件夹冲突一律以本地为准，不做双向合并。
                // validate gtask id
                if (!c.getString(SqlNote.GTASK_ID_COLUMN).equals(getGid())) {
                    Log.e(TAG, "gtask id doesn't match");
                    return SYNC_ACTION_ERROR;
                }
                if (c.getLong(SqlNote.SYNC_ID_COLUMN) == getLastModified()) {
                    // local modification only
                    return SYNC_ACTION_UPDATE_REMOTE;
                } else {
                    // for folder conflicts, just apply local modification
                    return SYNC_ACTION_UPDATE_REMOTE;
                }
            }
        } catch (Exception e) {
            // 任意异常都记录日志，并落到末尾返回 ERROR。
            Log.e(TAG, e.toString());
            e.printStackTrace();
        }

        // 兜底返回错误状态。
        return SYNC_ACTION_ERROR;
    }

    /**
     * 返回本列表下的子任务数量。
     * @return 子任务个数
     */
    public int getChildTaskCount() {
        return mChildren.size();
    }

    /**
     * 把任务追加到列表末尾，并维护它的 priorSibling 与 parent 引用，
     * 供远端 create/move 动作排序使用；任务为空或已存在时不添加。
     * @param task 待追加的子任务
     * @return 是否成功加入列表
     */
    public boolean addChildTask(Task task) {
        boolean ret = false;
        // 只接受非空且尚未在本列表中的任务，避免重复添加。
        if (task != null && !mChildren.contains(task)) {
            // 前驱必须在添加之前取，添加之后末尾元素就是任务自己了。
            Task priorSibling = mChildren.isEmpty() ? null : mChildren.get(mChildren.size() - 1);
            ret = mChildren.add(task);
            // 添加成功后建立任务在子任务链中的前驱兄弟与父列表引用。
            if (ret) {
                // need to set prior sibling and parent
                task.setPriorSibling(priorSibling);
                task.setParent(this);
            }
        }
        return ret;
    }

    /**
     * 把任务插入到指定下标，并修正前后相邻任务的 priorSibling 引用以保持链表顺序。
     * @param task 待插入的子任务
     * @param index 插入位置，允许为 0..size（等于 size 表示插到末尾）
     * @return 下标合法时返回 true（任务已存在时不插入但仍返回 true）
     */
    public boolean addChildTask(Task task, int index) {
        // index 合法范围是 0..size；越界直接返回 false。
        if (index < 0 || index > mChildren.size()) {
            Log.e(TAG, "add child task: invalid index");
            return false;
        }

        int pos = mChildren.indexOf(task);
        // 仅当任务非空且原本不在列表中（indexOf 返回 -1）才插入。
        if (task != null && pos == -1) {
            mChildren.add(index, task);

            // 插入后修正相邻引用：preTask 为新任务前驱，afterTask 为原 index 处元素需回指新任务。
            // update the task list
            Task preTask = null;
            Task afterTask = null;
            if (index != 0)
                preTask = mChildren.get(index - 1);
            if (index != mChildren.size() - 1)
                afterTask = mChildren.get(index + 1);

            task.setPriorSibling(preTask);
            if (afterTask != null)
                afterTask.setPriorSibling(task);
        }

        return true;
    }

    /**
     * 从列表移除任务，并断开它与本列表的关联（清空 priorSibling 与 parent），
     * 随后修正后继任务的前驱引用。
     * @param task 待移除的子任务
     * @return 任务原本在列表中并被成功移除时返回 true
     */
    public boolean removeChildTask(Task task) {
        boolean ret = false;
        int index = mChildren.indexOf(task);
        // 只有任务确实在列表中（indexOf != -1）才执行移除。
        if (index != -1) {
            ret = mChildren.remove(task);

            // 移除成功后断开该任务与本列表的关联。
            if (ret) {
                // reset prior sibling and parent
                task.setPriorSibling(null);
                task.setParent(null);

                // 若后继存在，修正其 priorSibling：删的是首个则新首位前驱为 null，
                // 否则指向它现在的前一个元素，保持链表连续。
                // update the task list
                if (index != mChildren.size()) {
                    mChildren.get(index).setPriorSibling(
                            index == 0 ? null : mChildren.get(index - 1));
                }
            }
        }
        return ret;
    }

    /**
     * 把列表内的任务移动到新下标：用「先 remove 再按 index 插入」实现。
     * @param task 待移动的子任务
     * @param index 目标下标
     * @return 下标合法且任务在列表中时返回 true
     */
    public boolean moveChildTask(Task task, int index) {

        // 目标下标必须指向现存元素（0..size-1），不含 size 本身。
        if (index < 0 || index >= mChildren.size()) {
            Log.e(TAG, "move child task: invalid index");
            return false;
        }

        int pos = mChildren.indexOf(task);
        // 任务必须已在本列表中，否则无法移动。
        if (pos == -1) {
            Log.e(TAG, "move child task: the task should in the list");
            return false;
        }

        // 已在目标位置则无需操作；否则用「先删后按新位置插入」完成移动。
        if (pos == index)
            return true;
        return (removeChildTask(task) && addChildTask(task, index));
    }

    /**
     * 按远端 gid 线性查找子任务。
     * @param gid 远端全局 id
     * @return 命中的子任务，未找到返回 null
     */
    public Task findChildTaskByGid(String gid) {
        // 逐个比较 gid，命中即返回；找不到返回 null。
        for (int i = 0; i < mChildren.size(); i++) {
            Task t = mChildren.get(i);
            if (t.getGid().equals(gid)) {
                return t;
            }
        }
        return null;
    }

    /**
     * 返回任务在子任务列表中的下标。
     * @param task 待查任务
     * @return 下标，不在列表中时返回 -1
     */
    public int getChildTaskIndex(Task task) {
        return mChildren.indexOf(task);
    }

    /**
     * 按下标取子任务。
     * @param index 子任务下标
     * @return 对应任务，越界时返回 null
     */
    public Task getChildTaskByIndex(int index) {
        // 越界返回 null 而不是抛异常，便于调用方用 null 判断。
        if (index < 0 || index >= mChildren.size()) {
            Log.e(TAG, "getTaskByIndex: invalid index");
            return null;
        }
        return mChildren.get(index);
    }

    /**
     * 按远端 gid 查找子任务（增强 for 写法，与 findChildTaskByGid 等价）。
     * @param gid 远端全局 id
     * @return 命中的子任务，未找到返回 null
     */
    public Task getChilTaskByGid(String gid) {
        for (Task task : mChildren) {
            if (task.getGid().equals(gid))
                return task;
        }
        return null;
    }

    /**
     * 返回子任务列表本身。
     * @return 内部 mChildren 引用，调用方对其修改会直接影响本对象
     */
    public ArrayList<Task> getChildTaskList() {
        return this.mChildren;
    }

    /**
     * 设置列表排序下标。
     * @param index 远端排序下标
     */
    public void setIndex(int index) {
        this.mIndex = index;
    }

    /**
     * 获取列表排序下标。
     * @return 远端排序下标
     */
    public int getIndex() {
        return this.mIndex;
    }
}
