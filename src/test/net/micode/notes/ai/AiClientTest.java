package net.micode.notes.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;

/** 用本地假服务测试 {@link AiClient}。 */
public class AiClientTest {
    private static final String KEY = "test-key-123456";

    private FakeHttpServer mServer;

    /** 关闭假服务。 */
    @After
    public void tearDown() throws IOException {
        if (mServer != null) {
            mServer.close();
        }
    }

    /** 成功：请求头、请求体正确，返回回复内容。 */
    @Test
    public void chatReturnsReply() throws Exception {
        start(200, "{\"choices\":[{\"message\":{\"content\":\" 你好 \"}}]}");

        assertEquals("你好", newClient(KEY).chat("系统", "正文"));
        assertTrue(mServer.getRequestHead().startsWith("POST /chat/completions "));
        assertTrue(mServer.getRequestHead().contains("Authorization: Bearer " + KEY + "\n"));
        JSONObject body = new JSONObject(mServer.getRequestBody());
        assertEquals("m1", body.getString("model"));
        assertEquals("正文",
                body.getJSONArray("messages").getJSONObject(1).getString("content"));
    }

    /** 401：带状态码和服务端说明，且回显的 Key 被抹掉。 */
    @Test
    public void unauthorizedReportsStatusWithoutKey() throws IOException {
        start(401, "{\"error\":{\"message\":\"Invalid key " + KEY + "\"}}");

        AiException e = expectFailure(newClient(KEY));
        assertEquals(AiException.Reason.HTTP, e.getReason());
        assertEquals(401, e.getStatusCode());
        assertEquals("Invalid key ***", e.getMessage());
        assertFalse(stackTrace(e).contains(KEY));
    }

    /** 重定向不跟随，按 HTTP 错误处理。 */
    @Test
    public void redirectIsNotFollowed() throws IOException {
        start(302, "");

        assertEquals(302, expectFailure(newClient(KEY)).getStatusCode());
    }

    /** 2xx 但不是 JSON。 */
    @Test
    public void nonJsonResponseIsRejected() throws IOException {
        start(200, "<html>oops</html>");

        assertEquals(AiException.Reason.BAD_RESPONSE, expectFailure(newClient(KEY)).getReason());
    }

    /** 非 JSON 应答里带有 Key 时，异常链里也不能出现。 */
    @Test
    public void nonJsonResponseEchoingKeyDoesNotLeak() throws IOException {
        start(200, "echo " + KEY);

        assertFalse(stackTrace(expectFailure(newClient(KEY))).contains(KEY));
    }

    /** Key 含换行时在发请求前失败，异常里不带 Key。 */
    @Test
    public void illegalKeyIsRejectedBeforeSending() throws IOException {
        start(200, "");

        AiException e = expectFailure(newClient(KEY + "\nX"));

        assertEquals(AiException.Reason.INVALID_KEY, e.getReason());
        assertFalse(stackTrace(e).contains(KEY));
        assertEquals("", mServer.getRequestHead());
    }

    /** 服务连不上按网络错误处理。 */
    @Test
    public void unreachableServerIsNetworkError() throws IOException {
        start(200, "");
        mServer.close();

        assertEquals(AiException.Reason.NETWORK, expectFailure(newClient(KEY)).getReason());
    }

    /** 启动本用例的假服务。 */
    private void start(int status, String response) throws IOException {
        mServer = new FakeHttpServer(status, response);
    }

    /** @return 指向假服务的客户端 */
    private AiClient newClient(String key) {
        return new AiClient(mServer.getUrl(), key, "m1");
    }

    /** @return 请求抛出的异常；没抛则测试失败 */
    private static AiException expectFailure(AiClient client) {
        try {
            client.chat("s", "u");
        } catch (AiException e) {
            return e;
        }
        fail("expected AiException");
        return null;
    }

    /** @return 含全部 cause 的堆栈文本 */
    private static String stackTrace(Throwable e) {
        StringWriter writer = new StringWriter();
        e.printStackTrace(new PrintWriter(writer, true));
        return writer.toString();
    }
}
