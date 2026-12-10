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
 * 表示 Google Tasks 同步过程中「网络或登录相关失败」的受检异常。
 *
 * <p>职责：当登录 Google Tasks、发起 HTTP 请求、拉取或提交远端列表等因网络或账号原因失败时抛出，
 * 迫使调用方显式处理，从而让同步流程能够区分「网络问题」与「内部逻辑错误」。
 *
 * <p>主要协作类：由 remote 包的 GTaskClient、GTaskSyncService 以及 GTaskManager.sync 抛出或声明；
 * GTaskManager.sync 捕获它并返回网络错误状态；doContentSync 等内部方法向上声明 throws。
 *
 * <p>应用位置：gtask.exception 包中的异常类型之一；继承 Exception（受检异常），
 * 因此所有会触发远端通信的调用链都必须显式声明或捕获它。
 */
public class NetworkFailureException extends Exception {
    /** 序列化版本号，保证跨版本反序列化兼容。 */
    private static final long serialVersionUID = 2107610287180234136L;

    /** 构造一个不带错误信息的异常。 */
    public NetworkFailureException() {
        super();
    }

    /**
     * 构造带错误信息的异常。
     * @param paramString 错误描述
     */
    public NetworkFailureException(String paramString) {
        super(paramString);
    }

    /**
     * 构造带错误信息和底层原因的异常。
     * @param paramString 错误描述
     * @param paramThrowable 触发本异常的原始异常
     */
    public NetworkFailureException(String paramString, Throwable paramThrowable) {
        super(paramString, paramThrowable);
    }
}
