package net.micode.notes.ai;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * 调用 Chat Completions 接口的最小 HTTP 客户端（阻塞式，必须在后台线程使用）。
 * <p>不依赖任何 android.* 类，便于用本地假服务做单元测试；因此这里也不强制 https，
 * 该限制由 {@link AiConfig} 负责。任何异常信息中都不会带出 API Key。</p>
 */
public class AiClient {
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 60_000;
    private static final int BUFFER_SIZE = 4096;

    /** 异常信息中用来顶替 API Key 的占位符 */
    private static final String REDACTED = "***";

    private final String mEndpoint;
    private final String mApiKey;
    private final String mModel;

    /**
     * @param endpoint 完整的接口地址（以 /chat/completions 结尾）
     * @param apiKey API Key
     * @param model 模型名
     */
    public AiClient(String endpoint, String apiKey, String model) {
        mEndpoint = endpoint;
        mApiKey = apiKey;
        mModel = model;
    }

    /**
     * 发起一次对话请求。
     * @param systemPrompt 系统提示词
     * @param userText 用户正文
     * @return 模型回复
     * @throws AiException 网络错误、非 2xx 状态或应答无法解析
     */
    public String chat(String systemPrompt, String userText) throws AiException {
        checkApiKey();
        byte[] request = ChatProtocol.buildRequestBody(mModel, systemPrompt, userText)
                .getBytes(StandardCharsets.UTF_8);
        HttpURLConnection connection = null;
        try {
            connection = openConnection();
            try (OutputStream out = connection.getOutputStream()) {
                out.write(request);
            }
            return readReply(connection);
        } catch (IOException | IllegalArgumentException e) {
            // IllegalArgumentException：地址中端口越界等，同样按连接失败处理
            throw new AiException(AiException.Reason.NETWORK, "request failed", e);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /**
     * 请求头不接受换行等控制字符，而系统抛出的异常会把整个请求头值（即 Key）写进信息里，
     * 所以要在设置请求头之前自行拦下。
     * @throws AiException Key 含有非可见 ASCII 字符
     */
    private void checkApiKey() throws AiException {
        for (int i = 0; i < mApiKey.length(); i++) {
            char c = mApiKey.charAt(i);
            if (c < ' ' || c > '~') {
                throw new AiException(AiException.Reason.INVALID_KEY, "illegal character in key");
            }
        }
    }

    /**
     * 打开并配置一个 POST 连接。
     * @return 尚未发送数据的连接
     * @throws IOException 地址非法或无法打开
     */
    private HttpURLConnection openConnection() throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(mEndpoint).openConnection();
        connection.setRequestMethod("POST");
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        // 不跟随重定向：避免 Authorization 头被带到别的主机
        connection.setInstanceFollowRedirects(false);
        connection.setDoOutput(true);
        connection.setRequestProperty("Authorization", "Bearer " + mApiKey);
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        connection.setRequestProperty("Accept", "application/json");
        return connection;
    }

    /**
     * 按状态码读取应答。
     * @param connection 已发送请求的连接
     * @return 模型回复
     * @throws IOException 读取失败
     * @throws AiException 非 2xx 状态或应答无法解析
     */
    private String readReply(HttpURLConnection connection) throws IOException, AiException {
        int status = connection.getResponseCode();
        if (status < HttpURLConnection.HTTP_OK || status >= HttpURLConnection.HTTP_MULT_CHOICE) {
            // 先脱敏再解析、解析后再脱敏一次：服务端可能原样回显 Key（含 JSON 转义的写法）
            String body = redact(readAll(connection.getErrorStream()));
            throw new AiException(status, redact(ChatProtocol.parseErrorMessage(body)));
        }
        String body = readAll(connection.getInputStream());
        try {
            return ChatProtocol.parseReply(body);
        } catch (AiException e) {
            if (!mApiKey.isEmpty() && body.contains(mApiKey)) {
                // 底层 JSON 异常会引用原文，原文里有 Key 时只能丢弃 cause
                throw new AiException(e.getReason(), e.getMessage());
            }
            throw e;
        }
    }

    /**
     * @param text 任意文本
     * @return 把其中出现的 API Key 换成占位符后的文本
     */
    private String redact(String text) {
        return mApiKey.isEmpty() ? text : text.replace(mApiKey, REDACTED);
    }

    /**
     * 按 UTF-8 读完整个流并关闭。
     * @param stream 输入流；错误应答没有正文时为 null
     * @return 流内容
     * @throws IOException 读取失败
     */
    private static String readAll(InputStream stream) throws IOException {
        if (stream == null) {
            return "";
        }
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[BUFFER_SIZE];
            int length;
            while ((length = in.read(buffer)) != -1) {
                out.write(buffer, 0, length);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
