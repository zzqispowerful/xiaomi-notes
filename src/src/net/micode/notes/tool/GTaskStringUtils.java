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

package net.micode.notes.tool;

/**
 * Google Tasks（GTask）非官方同步协议所用的 JSON 字段名与同步专用常量集合。
 * <p>
 * 位于工具层 net.micode.notes.tool，不含任何逻辑，只集中定义字符串常量：
 * 供 {@link net.micode.notes.gtask.remote.GTaskClient} 拼装 / 解析协议报文，
 * 也被 gtask.data 包的 Node、Task、TaskList、MetaData 在「远端 JSON 与本地便签 JSON」
 * 转换时引用，避免字段名硬编码散落各处。
 * </p>
 */
public class GTaskStringUtils {

    // 单次操作在请求中的唯一编号（action_id）
    public final static String GTASK_JSON_ACTION_ID = "action_id";

    // 请求 / 响应中承载「操作数组」的字段名（action_list）
    public final static String GTASK_JSON_ACTION_LIST = "action_list";

    // 操作类型字段名（action_type），取值见下面各 GTASK_JSON_ACTION_TYPE_* 常量
    public final static String GTASK_JSON_ACTION_TYPE = "action_type";

    // 操作类型取值：新建一条任务或一个任务列表
    public final static String GTASK_JSON_ACTION_TYPE_CREATE = "create";

    // 操作类型取值：拉取指定列表下的全部任务
    public final static String GTASK_JSON_ACTION_TYPE_GETALL = "get_all";

    // 操作类型取值：移动任务（跨列表或调整列表内顺序）
    public final static String GTASK_JSON_ACTION_TYPE_MOVE = "move";

    // 操作类型取值：更新已有节点的内容或删除标记
    public final static String GTASK_JSON_ACTION_TYPE_UPDATE = "update";

    // 新建实体时的创建者 id 字段名；协议里本项目固定填字符串 "null"
    public final static String GTASK_JSON_CREATOR_ID = "creator_id";

    // 子实体字段名（child_entity）
    public final static String GTASK_JSON_CHILD_ENTITY = "child_entity";

    // 客户端版本号字段名：登录时由服务端 _setup 返回，之后每个请求都要带上
    public final static String GTASK_JSON_CLIENT_VERSION = "client_version";

    // 任务是否已完成的标记字段名（completed）
    public final static String GTASK_JSON_COMPLETED = "completed";

    // 当前列表 id 字段名（current_list_id）
    public final static String GTASK_JSON_CURRENT_LIST_ID = "current_list_id";

    // 默认列表 id 字段名（default_list_id）
    public final static String GTASK_JSON_DEFAULT_LIST_ID = "default_list_id";

    // 逻辑删除标记字段名（deleted），并非物理删除
    public final static String GTASK_JSON_DELETED = "deleted";

    // 跨列表移动时「目标列表」id 字段名
    public final static String GTASK_JSON_DEST_LIST = "dest_list";

    // 移动操作的「目标父节点」id 字段名
    public final static String GTASK_JSON_DEST_PARENT = "dest_parent";

    // 目标父节点类型字段名，取值见 GTASK_JSON_TYPE_GROUP
    public final static String GTASK_JSON_DEST_PARENT_TYPE = "dest_parent_type";

    // 存放实体内容增量（名称、备注、删除标记等）的字段名
    public final static String GTASK_JSON_ENTITY_DELTA = "entity_delta";

    // 实体类型字段名，取值见 GTASK_JSON_TYPE_TASK / GTASK_JSON_TYPE_GROUP
    public final static String GTASK_JSON_ENTITY_TYPE = "entity_type";

    // get_all 时是否包含已删除项；本项目固定传 false，只取未删除任务
    public final static String GTASK_JSON_GET_DELETED = "get_deleted";

    // 节点在远端 Google Tasks 中的全局 id（本应用称 gid）字段名
    public final static String GTASK_JSON_ID = "id";

    // 任务在列表中的位置序号字段名（index）
    public final static String GTASK_JSON_INDEX = "index";

    // 远端最后修改时间戳字段名，用于和本地 SYNC_ID 比较判定同步方向
    public final static String GTASK_JSON_LAST_MODIFIED = "last_modified";

    // 最近同步点字段名（latest_sync_point）
    public final static String GTASK_JSON_LATEST_SYNC_POINT = "latest_sync_point";

    // 所属任务列表 id 字段名（list_id）
    public final static String GTASK_JSON_LIST_ID = "list_id";

    // 登录响应 _setup JSON 里「任务列表数组」的字段名
    public final static String GTASK_JSON_LISTS = "lists";

    // 节点名称字段名：便签标题或文件夹名
    public final static String GTASK_JSON_NAME = "name";

    // 新建操作成功后，响应里返回的新节点 id 字段名
    public final static String GTASK_JSON_NEW_ID = "new_id";

    // 任务备注字段名；本项目把本地便签的完整 JSON 序列化后存进这里作为元数据
    public final static String GTASK_JSON_NOTES = "notes";

    // 父节点 id 字段名（parent_id）
    public final static String GTASK_JSON_PARENT_ID = "parent_id";

    // 前一个兄弟节点 id 字段名，用于在协议里维持任务的先后顺序
    public final static String GTASK_JSON_PRIOR_SIBLING_ID = "prior_sibling_id";

    // 响应里「逐条操作结果数组」的字段名，结果顺序与请求的 action_list 对应
    public final static String GTASK_JSON_RESULTS = "results";

    // 移动操作的「来源列表」id 字段名
    public final static String GTASK_JSON_SOURCE_LIST = "source_list";

    // 响应里「任务数组」的字段名
    public final static String GTASK_JSON_TASKS = "tasks";

    // 实体 type 字段名（注意与本地便签的 type 字段含义不同）
    public final static String GTASK_JSON_TYPE = "type";

    // 实体类型取值：任务列表（分组 / 文件夹）
    public final static String GTASK_JSON_TYPE_GROUP = "GROUP";

    // 实体类型取值：单条任务
    public final static String GTASK_JSON_TYPE_TASK = "TASK";

    // 用户字段名（user）
    public final static String GTASK_JSON_USER = "user";

    // 本应用在 Google Tasks 里创建的文件夹名统一前缀，用来和用户自建列表区分（常量名沿用源码拼写 PREFFIX）
    public final static String MIUI_FOLDER_PREFFIX = "[MIUI_Notes]";

    // 根目录（默认便签夹）在远端对应的名称后缀，完整名为前缀 + Default
    public final static String FOLDER_DEFAULT = "Default";

    // 通话记录文件夹在远端对应的名称后缀
    public final static String FOLDER_CALL_NOTE = "Call_Note";

    // 专门存放便签元数据（MetaData）的特殊列表名后缀，同步时不作为普通便签处理
    public final static String FOLDER_META = "METADATA";

    // 元数据 JSON 内记录「本元数据对应哪个远端任务 gid」的键名
    public final static String META_HEAD_GTASK_ID = "meta_gid";

    // 本地便签 JSON 里记录便签主体（note 表各字段）的键名
    public final static String META_HEAD_NOTE = "meta_note";

    // 本地便签 JSON 里记录便签内容数据（data 表多行）的键名
    public final static String META_HEAD_DATA = "meta_data";

    // 元数据任务的固定名称，用文字提醒用户 / Web 端不要改动或删除它
    public final static String META_NOTE_NAME = "[META INFO] DON'T UPDATE AND DELETE";

}
