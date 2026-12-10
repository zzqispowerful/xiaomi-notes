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
import android.text.TextUtils;
import android.util.Log;

import net.micode.notes.data.Notes;
import net.micode.notes.data.Notes.DataColumns;
import net.micode.notes.data.Notes.DataConstants;
import net.micode.notes.data.Notes.NoteColumns;
import net.micode.notes.gtask.exception.ActionFailureException;
import net.micode.notes.tool.GTaskStringUtils;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;


/**
 * 一条便签在 Google Tasks 中的对应物（远端任务），是 Node 的主要子类。
 *
 * <p>职责：保存便签标题（name）、正文（notes）、完成标记，以及一份本地便签内容快照
 * mMetaInfo；实现把自身转换成远端 create/update 动作 JSON、与本地 JSON 互转，并通过
 * getSyncAction 依据本地 Cursor 与远端时间戳判定同步方向。
 *
 * <p>主要协作类：父列表 TaskList（管理子任务顺序与 priorSibling）、MetaData（提供 mMetaInfo）、
 * GTaskClient（提交 getCreateAction/getUpdateAction 生成的动作）、GTaskManager（构造任务树
 * 并调用 getSyncAction）、SqlNote（本地内容 JSON 的来源与去处）、GTaskStringUtils（JSON 键名）。
 *
 * <p>应用位置：gtask.data 包中的远端数据模型，位于 Node 继承体系下层，是同步子系统表达
 * 「一条便签」的核心类型；不直接访问数据库或网络。
 */
public class Task extends Node {
    /** 日志标签，取本类简单类名。 */
    private static final String TAG = Task.class.getSimpleName();

    /** 远端「已完成」标记，由远端 JSON 的 completed 字段读入。 */
    private boolean mCompleted;

    /** 便签正文；对子类 MetaData 而言用来承载本地内容 JSON 文本。 */
    private String mNotes;

    /** 本地便签内容快照（由 MetaData 提供），用于把本地独有字段带回远端。 */
    private JSONObject mMetaInfo;

    /** 同一列表中的前一个兄弟任务，用于生成 create/move 动作的 prior_sibling_id。 */
    private Task mPriorSibling;

    /** 所属任务列表（文件夹），create 动作的 parent_id 与 list_id 都取自它。 */
    private TaskList mParent;

    /**
     * 构造一个空任务：除继承字段由 super() 初始化外，正文与各类引用均置空。
     */
    public Task() {
        super();
        // 尚未同步的新任务：正文、元信息、兄弟与父列表引用都先置空。
        mCompleted = false;
        mNotes = null;
        mPriorSibling = null;
        mParent = null;
        mMetaInfo = null;
    }

    /**
     * 生成「在远端新建本任务」的动作 JSON，由 GTaskClient.createTask 提交。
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
            js.put(GTaskStringUtils.GTASK_JSON_INDEX, mParent.getChildTaskIndex(this));

            // entity_delta
            JSONObject entity = new JSONObject();
            entity.put(GTaskStringUtils.GTASK_JSON_NAME, getName());
            // creator_id 按远端接口要求写字符串字面量 "null"，不是 JSON 的 null 值。
            entity.put(GTaskStringUtils.GTASK_JSON_CREATOR_ID, "null");
            // 实体类型固定为 TASK，表示这是一条任务而非列表。
            entity.put(GTaskStringUtils.GTASK_JSON_ENTITY_TYPE,
                    GTaskStringUtils.GTASK_JSON_TYPE_TASK);
            // notes 可选：没有正文时不写该字段，避免覆盖远端已有值。
            if (getNotes() != null) {
                entity.put(GTaskStringUtils.GTASK_JSON_NOTES, getNotes());
            }
            js.put(GTaskStringUtils.GTASK_JSON_ENTITY_DELTA, entity);

            // parent_id
            js.put(GTaskStringUtils.GTASK_JSON_PARENT_ID, mParent.getGid());

            // 目标父节点类型固定 GROUP：任务挂在列表下，parent_id 与 list_id 都取父列表 gid。
            // dest_parent_type
            js.put(GTaskStringUtils.GTASK_JSON_DEST_PARENT_TYPE,
                    GTaskStringUtils.GTASK_JSON_TYPE_GROUP);

            // list_id
            js.put(GTaskStringUtils.GTASK_JSON_LIST_ID, mParent.getGid());

            // 有前驱兄弟才写 prior_sibling_id；省略则表示插到列表首位。
            // prior_sibling_id
            if (mPriorSibling != null) {
                js.put(GTaskStringUtils.GTASK_JSON_PRIOR_SIBLING_ID, mPriorSibling.getGid());
            }

        } catch (JSONException e) {
            // 拼装失败统一转成 ActionFailureException 向上抛出，中断本次同步。
            Log.e(TAG, e.toString());
            e.printStackTrace();
            throw new ActionFailureException("fail to generate task-create jsonobject");
        }

        return js;
    }

    /**
     * 生成「把本任务内容更新到远端」的动作 JSON，由 GTaskClient.addUpdateNode 累积后提交。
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
            entity.put(GTaskStringUtils.GTASK_JSON_NAME, getName());
            // notes 同样是可选字段：为空时不写，避免误清空远端正文。
            if (getNotes() != null) {
                entity.put(GTaskStringUtils.GTASK_JSON_NOTES, getNotes());
            }
            // deleted 标记随更新动作写入，实现远端软删除。
            entity.put(GTaskStringUtils.GTASK_JSON_DELETED, getDeleted());
            js.put(GTaskStringUtils.GTASK_JSON_ENTITY_DELTA, entity);

        } catch (JSONException e) {
            // 同上：JSON 错误转为 ActionFailureException 上报。
            Log.e(TAG, e.toString());
            e.printStackTrace();
            throw new ActionFailureException("fail to generate task-update jsonobject");
        }

        return js;
    }

    /**
     * 用远端任务 JSON 填充本任务字段；每个字段都用 has 先判断存在与否，做局部更新，
     * 因为远端返回的实体可能只包含部分字段。
     * @param js 远端任务实体 JSON，可为 null
     * @throws ActionFailureException 字段类型不符时抛出（包裹底层 JSONException）
     */
    public void setContentByRemoteJSON(JSONObject js) {
        if (js != null) {
            try {
                // 逐字段用 has 判断，兼容只返回部分字段的远端响应：缺失字段保持原值。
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

                // notes
                if (js.has(GTaskStringUtils.GTASK_JSON_NOTES)) {
                    setNotes(js.getString(GTaskStringUtils.GTASK_JSON_NOTES));
                }

                // deleted
                if (js.has(GTaskStringUtils.GTASK_JSON_DELETED)) {
                    setDeleted(js.getBoolean(GTaskStringUtils.GTASK_JSON_DELETED));
                }

                // completed
                if (js.has(GTaskStringUtils.GTASK_JSON_COMPLETED)) {
                    setCompleted(js.getBoolean(GTaskStringUtils.GTASK_JSON_COMPLETED));
                }
            } catch (JSONException e) {
                // 字段类型不符时转成 ActionFailureException，中断本次同步。
                Log.e(TAG, e.toString());
                e.printStackTrace();
                throw new ActionFailureException("fail to get task content from jsonobject");
            }
        }
    }

    /**
     * 用本地便签 JSON（SqlNote.getContent 的输出）设置任务名：从 meta_data 中找出
     * mime_type 为文本便签的那条 data，把它的 content 作为远端任务名。
     * @param js 本地内容 JSON
     */
    public void setContentByLocalJSON(JSONObject js) {
        // 入参为空或缺少 meta_note/meta_data 时无内容可解析，告警后直接返回。
        if (js == null || !js.has(GTaskStringUtils.META_HEAD_NOTE)
                || !js.has(GTaskStringUtils.META_HEAD_DATA)) {
            Log.w(TAG, "setContentByLocalJSON: nothing is avaiable");
            return;
        }

        try {
            JSONObject note = js.getJSONObject(GTaskStringUtils.META_HEAD_NOTE);
            JSONArray dataArray = js.getJSONArray(GTaskStringUtils.META_HEAD_DATA);

            // 只处理普通便签；文件夹或系统文件夹类型直接返回，不设任务名。
            if (note.getInt(NoteColumns.TYPE) != Notes.TYPE_NOTE) {
                Log.e(TAG, "invalid type");
                return;
            }

            // 遍历 data 子行，找到第一条文本便签就把其正文设为任务名并停止（便签名取自首行文本）。
            for (int i = 0; i < dataArray.length(); i++) {
                JSONObject data = dataArray.getJSONObject(i);
                // TextUtils.equals 可安全比较可能为 null 的字符串；content 即便签正文。
                if (TextUtils.equals(data.getString(DataColumns.MIME_TYPE), DataConstants.NOTE)) {
                    setName(data.getString(DataColumns.CONTENT));
                    break;
                }
            }

        } catch (JSONException e) {
            // 字段缺失或类型异常时记录日志但不抛出，任务名可能保持未设置。
            Log.e(TAG, e.toString());
            e.printStackTrace();
        }
    }

    /**
     * 把任务内容转换为可写回本地数据库的 JSON：分「网页端新建（无元信息）」与
     * 「已同步任务（有元信息快照）」两种情况分别构造。
     * @return 本地内容 JSON；标题为空或解析失败时返回 null
     */
    public JSONObject getLocalJSONFromContent() {
        String name = getName();
        try {
            if (mMetaInfo == null) {
                // new task created from web
                // 没有标题的空任务无法生成本地便签，直接返回 null。
                if (name == null) {
                    Log.w(TAG, "the note seems to be an empty one");
                    return null;
                }

                // 网页端新建：用任务名构造一条最小便签——一个文本 data 行加普通便签类型。
                JSONObject js = new JSONObject();
                JSONObject note = new JSONObject();
                JSONArray dataArray = new JSONArray();
                JSONObject data = new JSONObject();
                data.put(DataColumns.CONTENT, name);
                dataArray.put(data);
                js.put(GTaskStringUtils.META_HEAD_DATA, dataArray);
                note.put(NoteColumns.TYPE, Notes.TYPE_NOTE);
                js.put(GTaskStringUtils.META_HEAD_NOTE, note);
                return js;
            } else {
                // synced task
                // 已同步任务：在原本地内容 JSON 上就地更新文本 data 的正文，保留其余本地字段。
                JSONObject note = mMetaInfo.getJSONObject(GTaskStringUtils.META_HEAD_NOTE);
                JSONArray dataArray = mMetaInfo.getJSONArray(GTaskStringUtils.META_HEAD_DATA);

                // 把最新任务名写回文本便签 data 行的 content，改完第一条即停止。
                for (int i = 0; i < dataArray.length(); i++) {
                    JSONObject data = dataArray.getJSONObject(i);
                    if (TextUtils.equals(data.getString(DataColumns.MIME_TYPE), DataConstants.NOTE)) {
                        data.put(DataColumns.CONTENT, getName());
                        break;
                    }
                }

                // 确保类型字段为普通便签，然后返回这份被就地修改过的元信息 JSON。
                note.put(NoteColumns.TYPE, Notes.TYPE_NOTE);
                return mMetaInfo;
            }
        } catch (JSONException e) {
            // 解析或写入出错时记录日志并返回 null。
            Log.e(TAG, e.toString());
            e.printStackTrace();
            return null;
        }
    }

    /**
     * 从 MetaData 的 notes（本地内容 JSON 文本）解析出元信息对象，
     * 供 getLocalJSONFromContent 与 getSyncAction 使用。
     * @param metaData 存有本地内容快照的元信息便签
     */
    public void setMetaInfo(MetaData metaData) {
        // 元信息为空或 notes 为空时不处理；解析失败把 mMetaInfo 置空，回退到「网页端新建」分支。
        if (metaData != null && metaData.getNotes() != null) {
            try {
                // notes 本身是一段 JSON 文本，这里重新解析成 JSONObject。
                mMetaInfo = new JSONObject(metaData.getNotes());
            } catch (JSONException e) {
                Log.w(TAG, e.toString());
                mMetaInfo = null;
            }
        }
    }

    /**
     * 同步决策状态机：结合元信息里的本地 note id、本地 Cursor 的 local_modified/sync_id/
     * gtask_id，以及远端 lastModified，判定本任务该执行哪种 SYNC_ACTION。
     *
     * <p>判定顺序：元信息缺失 → 用本地内容更新远端（并重建元信息）；元信息无本地 id 或
     * id 不匹配 → 用远端内容更新本地；本地未改动时比较 sync_id 与 lastModified，
     * 相等则无动作、不等则远端更新本地；本地有改动时先校验 gtask_id，相等且时间戳相等
     * 说明仅本地改 → 更新远端，时间戳不等说明两端都改 → 冲突。任何异常都返回 ERROR。
     *
     * @param c 指向本地 note 表对应行的 Cursor
     * @return SYNC_ACTION_* 常量之一
     */
    public int getSyncAction(Cursor c) {
        try {
            // 先取出元信息中的本地 note 段（同步时记下的本地 id）；取不到说明元信息已丢失。
            JSONObject noteInfo = null;
            if (mMetaInfo != null && mMetaInfo.has(GTaskStringUtils.META_HEAD_NOTE)) {
                noteInfo = mMetaInfo.getJSONObject(GTaskStringUtils.META_HEAD_NOTE);
            }

            // 元信息缺失：按本地内容更新远端，并借此重新生成元信息（见 updateRemoteMeta）。
            if (noteInfo == null) {
                Log.w(TAG, "it seems that note meta has been deleted");
                return SYNC_ACTION_UPDATE_REMOTE;
            }

            // 元信息里没有本地 id：该远端任务未与本地记录关联，按远端内容更新本地。
            if (!noteInfo.has(NoteColumns.ID)) {
                Log.w(TAG, "remote note id seems to be deleted");
                return SYNC_ACTION_UPDATE_LOCAL;
            }

            // 本地 id 与游标中的 id 不一致：对应关系已失效，按远端内容更新本地。
            // validate the note id now
            if (c.getLong(SqlNote.ID_COLUMN) != noteInfo.getLong(NoteColumns.ID)) {
                Log.w(TAG, "note id doesn't match");
                return SYNC_ACTION_UPDATE_LOCAL;
            }

            // 本地未改动（local_modified==0）：比较 sync_id 与远端 lastModified 判断哪端更新。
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
                // 本地有改动：先确认 gid 一致，再据 sync_id 判断是「仅本地改」还是「两端都改」。
                // validate gtask id
                if (!c.getString(SqlNote.GTASK_ID_COLUMN).equals(getGid())) {
                    Log.e(TAG, "gtask id doesn't match");
                    return SYNC_ACTION_ERROR;
                }
                if (c.getLong(SqlNote.SYNC_ID_COLUMN) == getLastModified()) {
                    // local modification only
                    return SYNC_ACTION_UPDATE_REMOTE;
                } else {
                    // 时间戳不一致说明两端都改过 → 冲突，交由上层策略（暂以本地为准）处理。
                    return SYNC_ACTION_UPDATE_CONFLICT;
                }
            }
        } catch (Exception e) {
            // 任意异常（列缺失、空指针等）都记录日志，并落到末尾返回 ERROR。
            Log.e(TAG, e.toString());
            e.printStackTrace();
        }

        // 兜底：判定过程异常时返回错误状态。
        return SYNC_ACTION_ERROR;
    }

    /**
     * 判断该任务是否值得保留：有元信息，或标题、正文去空白后非空即可；
     * 三者皆空的任务会被 GTaskManager.initGTaskList 丢弃。
     * @return 值得保留时返回 true
     */
    public boolean isWorthSaving() {
        // 用 trim 后长度判断，避免纯空白标题或正文被当成有效内容。
        return mMetaInfo != null || (getName() != null && getName().trim().length() > 0)
                || (getNotes() != null && getNotes().trim().length() > 0);
    }

    /**
     * 设置远端「已完成」标记。
     * @param completed 是否已完成
     */
    public void setCompleted(boolean completed) {
        this.mCompleted = completed;
    }

    /**
     * 设置便签正文（MetaData 中借它承载本地内容 JSON 文本）。
     * @param notes 正文文本
     */
    public void setNotes(String notes) {
        this.mNotes = notes;
    }

    /**
     * 设置同一列表中的前驱兄弟任务。
     * @param priorSibling 前驱任务，为 null 表示位于列表首位
     */
    public void setPriorSibling(Task priorSibling) {
        this.mPriorSibling = priorSibling;
    }

    /**
     * 设置所属任务列表（文件夹）。
     * @param parent 父列表
     */
    public void setParent(TaskList parent) {
        this.mParent = parent;
    }

    /**
     * 获取远端「已完成」标记。
     * @return 是否已完成
     */
    public boolean getCompleted() {
        return this.mCompleted;
    }

    /**
     * 获取便签正文。
     * @return 正文文本，可能为 null
     */
    public String getNotes() {
        return this.mNotes;
    }

    /**
     * 获取前驱兄弟任务。
     * @return 前驱任务，可能为 null
     */
    public Task getPriorSibling() {
        return this.mPriorSibling;
    }

    /**
     * 获取所属任务列表（文件夹）。
     * @return 父列表，可能为 null
     */
    public TaskList getParent() {
        return this.mParent;
    }

}
