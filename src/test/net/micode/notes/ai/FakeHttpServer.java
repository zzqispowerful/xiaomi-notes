package net.micode.notes.ai;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 只处理一个请求的本地假 HTTP 服务。
 * <p>没有使用 JDK 的 com.sun.net.httpserver：Android 单元测试按 android.jar 编译，里面没有该包。</p>
 */
final class FakeHttpServer {
    private final ServerSocket mSocket;
    private final int mStatus;
    private final String mResponse;

    private volatile String mRequestHead = "";
    private volatile String mRequestBody = "";

    /**
     * 在回环地址的随机端口上启动。
     * @param status 应答状态码
     * @param response 应答正文
     * @throws IOException 无法监听端口
     */
    FakeHttpServer(int status, String response) throws IOException {
        mStatus = status;
        mResponse = response;
        mSocket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                serve();
            }
        });
        thread.setDaemon(true);
        thread.start();
    }

    /** @return 客户端应访问的地址 */
    String getUrl() {
        return "http://127.0.0.1:" + mSocket.getLocalPort() + "/chat/completions";
    }

    /** @return 收到的请求行与请求头；没收到请求时为空串 */
    String getRequestHead() {
        return mRequestHead;
    }

    /** @return 收到的请求正文 */
    String getRequestBody() {
        return mRequestBody;
    }

    /** 停止监听。 */
    void close() throws IOException {
        mSocket.close();
    }

    /** 接收一个请求并按预设内容应答。 */
    private void serve() {
        try (Socket client = mSocket.accept();
                InputStream in = new BufferedInputStream(client.getInputStream());
                OutputStream out = client.getOutputStream()) {
            readRequest(in);
            byte[] body = mResponse.getBytes(StandardCharsets.UTF_8);
            String head = "HTTP/1.1 " + mStatus + " Test\r\nContent-Length: " + body.length
                    + "\r\nConnection: close\r\n\r\n";
            out.write(head.getBytes(StandardCharsets.US_ASCII));
            out.write(body);
            out.flush();
        } catch (IOException e) {
            // 测试结束时关闭监听会走到这里；真正的故障会让客户端侧的断言失败
            mRequestBody = "";
        }
    }

    /** 读出请求头，再按 Content-Length 读出正文。 */
    private void readRequest(InputStream in) throws IOException {
        StringBuilder head = new StringBuilder();
        int length = 0;
        String line = readLine(in);
        while (!line.isEmpty()) {
            head.append(line).append('\n');
            if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
                length = Integer.parseInt(line.substring(line.indexOf(':') + 1).trim());
            }
            line = readLine(in);
        }
        byte[] body = new byte[length];
        int offset = 0;
        while (offset < length) {
            int read = in.read(body, offset, length - offset);
            if (read < 0) {
                break;
            }
            offset += read;
        }
        mRequestHead = head.toString();
        mRequestBody = new String(body, StandardCharsets.UTF_8);
    }

    /** @return 去掉 CRLF 的一行 */
    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int b = in.read();
        while (b != -1 && b != '\n') {
            if (b != '\r') {
                line.write(b);
            }
            b = in.read();
        }
        return new String(line.toByteArray(), StandardCharsets.US_ASCII);
    }
}
