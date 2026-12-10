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

package net.micode.notes.gtask.exception;

/**
 * 表示 Google Tasks 同步过程中「逻辑或内部动作失败」的非受检异常。
 *
 * <p>职责：当 JSON 拼装、内容解析、数据库写入结果不符合预期等「程序自身出错」时抛出，
 * 用于把同步流程从出错点快速中断并逐层上报。
 *
 * <p>主要协作类：由 gtask.data 包（SqlNote、SqlData、Task、TaskList 的
 * getCreateAction、getUpdateAction、setContentByRemoteJSON 等方法）以及 remote 包的
 * GTaskManager、GTaskClient 抛出；GTaskManager.sync 捕获它并返回内部错误状态。
 *
 * <p>应用位置：gtask.exception 包中的异常类型之一；与受检异常 NetworkFailureException 相对，
 * 它继承 RuntimeException，调用方无需显式声明或捕获。
 */
public class ActionFailureException extends RuntimeException {
    /** 序列化版本号，保证跨版本反序列化兼容。 */
    private static final long serialVersionUID = 4425249765923293627L;

    /** 构造一个不带错误信息的异常。 */
    public ActionFailureException() {
        super();
    }

    /**
     * 构造带错误信息的异常。
     * @param paramString 错误描述
     */
    public ActionFailureException(String paramString) {
        super(paramString);
    }

    /**
     * 构造带错误信息和底层原因的异常。
     * @param paramString 错误描述
     * @param paramThrowable 触发本异常的原始异常
     */
    public ActionFailureException(String paramString, Throwable paramThrowable) {
        super(paramString, paramThrowable);
    }
}
