package net.micode.notes.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

/** {@link ChatProtocol} 的单元测试。 */
public class ChatProtocolTest {

    /** 请求体包含模型、两条消息，特殊字符能原样还原。 */
    @Test
    public void buildRequestBodyContainsModelAndMessages() throws Exception {
        String text = "第一行\n\"引号\" \\ 反斜杠";
        JSONObject body = new JSONObject(ChatProtocol.buildRequestBody("m1", "sys", text));

        assertEquals("m1", body.getString("model"));
        JSONArray messages = body.getJSONArray("messages");
        assertEquals(2, messages.length());
        assertEquals("system", messages.getJSONObject(0).getString("role"));
        assertEquals("sys", messages.getJSONObject(0).getString("content"));
        assertEquals("user", messages.getJSONObject(1).getString("role"));
        assertEquals(text, messages.getJSONObject(1).getString("content"));
    }

    /** 正常应答取出内容并去掉首尾空白。 */
    @Test
    public void parseReplyTrimsContent() throws Exception {
        assertEquals("结果", ChatProtocol.parseReply(
                "{\"choices\":[{\"message\":{\"content\":\"\\n 结果 \\n\"}}]}"));
    }

    /** 结构不对、内容为空或为 null 都抛 AiException。 */
    @Test
    public void parseReplyRejectsBadInput() {
        String[] inputs = {
            null,
            "",
            "<html>502</html>",
            "{}",
            "{\"choices\":[]}",
            "{\"choices\":[{}]}",
            "{\"choices\":[{\"message\":{}}]}",
            "{\"choices\":[{\"message\":{\"content\":null}}]}",
            "{\"choices\":[{\"message\":{\"content\":123}}]}",
            "{\"choices\":[{\"message\":{\"content\":\"  \"}}]}"
        };
        for (String input : inputs) {
            try {
                ChatProtocol.parseReply(input);
                fail("should reject: " + input);
            } catch (AiException e) {
                assertEquals(AiException.Reason.BAD_RESPONSE, e.getReason());
            }
        }
    }

    /** 能取到 error.message 时返回它。 */
    @Test
    public void parseErrorMessageReadsErrorMessage() {
        assertEquals("bad key", ChatProtocol.parseErrorMessage(
                "{\"error\":{\"message\":\"bad key\",\"type\":\"auth\"}}"));
    }

    /** 取不到时返回原文。 */
    @Test
    public void parseErrorMessageFallsBackToBody() {
        assertEquals("Bad Gateway", ChatProtocol.parseErrorMessage("Bad Gateway"));
        assertEquals("{\"error\":\"x\"}", ChatProtocol.parseErrorMessage("{\"error\":\"x\"}"));
        assertEquals("", ChatProtocol.parseErrorMessage(""));
        assertEquals("", ChatProtocol.parseErrorMessage(null));
    }

    /** 原文超长时截断到 200 字符。 */
    @Test
    public void parseErrorMessageTruncatesLongBody() {
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            body.append('a');
        }
        assertEquals(body.substring(0, 200), ChatProtocol.parseErrorMessage(body.toString()));
    }
}
