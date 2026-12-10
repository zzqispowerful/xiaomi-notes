package net.micode.notes.ai;

/**
 * AI 请求失败时抛出的异常。用 {@link Reason} 区分失败原因，界面层据此挑选本地化提示；
 * {@code getMessage()} 只放技术细节（HTTP 错误时是服务端返回的说明），不得包含 API Key。
 */
public class AiException extends Exception {
    private static final long serialVersionUID = 1L;

    /** 失败原因分类 */
    public enum Reason {
        /** 连不上、超时等网络层错误 */
        NETWORK,
        /** 服务端返回了非 2xx 状态码 */
        HTTP,
        /** 返回内容不是预期结构，或结果为空 */
        BAD_RESPONSE,
        /** API Key 含有无法放进请求头的字符 */
        INVALID_KEY
    }

    private final Reason mReason;
    private final int mStatusCode;

    /**
     * @param reason 失败原因
     * @param message 技术细节
     */
    public AiException(Reason reason, String message) {
        super(message);
        mReason = reason;
        mStatusCode = 0;
    }

    /**
     * @param reason 失败原因
     * @param message 技术细节
     * @param cause 底层异常
     */
    public AiException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        mReason = reason;
        mStatusCode = 0;
    }

    /**
     * 构造一个 HTTP 状态错误。
     * @param statusCode HTTP 状态码
     * @param message 服务端返回的错误说明
     */
    public AiException(int statusCode, String message) {
        super(message);
        mReason = Reason.HTTP;
        mStatusCode = statusCode;
    }

    /**
     * @return 失败原因
     */
    public Reason getReason() {
        return mReason;
    }

    /**
     * @return HTTP 状态码；不是 HTTP 错误时为 0
     */
    public int getStatusCode() {
        return mStatusCode;
    }
}
