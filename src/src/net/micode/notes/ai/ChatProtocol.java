package net.micode.notes.ai;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * OpenAI 兼容的 Chat Completions 接口的报文编解码，纯逻辑、无状态。
 */
public final class ChatProtocol {
    /** 取不到 error.message 时，原始报文最多保留的字符数 */
    static final int MAX_ERROR_LENGTH = 200;

    private static final String KEY_MESSAGES = "messages";
    private static final String KEY_MESSAGE = "message";
    private static final String KEY_CONTENT = "content";

    private ChatProtocol() {
    }

    /**
     * 组装请求体：一条系统消息加一条用户消息，不使用流式返回。
     * @param model 模型名
     * @param systemPrompt 系统提示词
     * @param userText 用户正文
     * @return JSON 字符串
     * @throws AiException 组装 JSON 失败
     */
    public static String buildRequestBody(String model, String systemPrompt, String userText)
            throws AiException {
        try {
            JSONArray messages = new JSONArray()
                    .put(buildMessage("system", systemPrompt))
                    .put(buildMessage("user", userText));
            return new JSONObject()
                    .put("model", model)
                    .put(KEY_MESSAGES, messages)
                    .put("stream", false)
                    .toString();
        } catch (JSONException e) {
            throw new AiException(AiException.Reason.BAD_RESPONSE, "cannot build request", e);
        }
    }

    /**
     * 组装一条对话消息。
     * @param role 角色
     * @param content 内容
     * @return 消息对象
     * @throws JSONException 写入字段失败
     */
    private static JSONObject buildMessage(String role, String content) throws JSONException {
        return new JSONObject().put("role", role).put(KEY_CONTENT, content);
    }

    /**
     * 从应答中取出 choices[0].message.content。
     * @param json 应答报文
     * @return 去掉首尾空白的回复文本
     * @throws AiException 报文结构不对或内容为空
     */
    public static String parseReply(String json) throws AiException {
        if (json == null) {
            throw new AiException(AiException.Reason.BAD_RESPONSE, "empty response");
        }
        try {
            Object content = new JSONObject(json).getJSONArray("choices").getJSONObject(0)
                    .getJSONObject(KEY_MESSAGE).opt(KEY_CONTENT);
            // content 可能是 JSON null，必须按类型判断，不能直接转成字符串 "null"
            String reply = content instanceof String ? ((String) content).trim() : "";
            if (reply.isEmpty()) {
                throw new AiException(AiException.Reason.BAD_RESPONSE, "empty content");
            }
            return reply;
        } catch (JSONException e) {
            throw new AiException(AiException.Reason.BAD_RESPONSE, "unexpected response", e);
        }
    }

    /**
     * 从错误应答中取出 error.message。
     * @param body 错误应答报文，可为 null
     * @return 服务端给出的说明；取不到时返回原文（截断到 200 字符）
     */
    public static String parseErrorMessage(String body) {
        if (body == null) {
            return "";
        }
        try {
            JSONObject error = new JSONObject(body).optJSONObject("error");
            Object message = error == null ? null : error.opt(KEY_MESSAGE);
            if (message instanceof String) {
                return (String) message;
            }
        } catch (JSONException e) {
            // 网关错误页等往往不是 JSON，这是预期情况，直接走下面的原文兜底
            return truncate(body);
        }
        return truncate(body);
    }

    /**
     * @param text 原文
     * @return 最多 {@link #MAX_ERROR_LENGTH} 个字符的前缀
     */
    private static String truncate(String text) {
        return text.length() > MAX_ERROR_LENGTH ? text.substring(0, MAX_ERROR_LENGTH) : text;
    }
}
