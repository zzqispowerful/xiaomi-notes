package net.micode.notes.ai;

/**
 * 正文与 AI 结果的纯文本处理：决定发送多少正文，以及按动作把结果合并回正文。
 */
public final class AiTextMerger {
    /** 单次请求最多发送的正文字符数 */
    public static final int MAX_INPUT_LENGTH = 8000;

    private static final String NEW_LINE = "\n";

    private AiTextMerger() {
    }

    /**
     * 计算实际发送的正文长度。截断点落在代理对（如 emoji）中间时退后一位，避免产生半个字符。
     * @param body 正文
     * @return 应发送的前缀长度
     */
    public static int inputLength(String body) {
        if (body.length() <= MAX_INPUT_LENGTH) {
            return body.length();
        }
        return Character.isHighSurrogate(body.charAt(MAX_INPUT_LENGTH - 1))
                ? MAX_INPUT_LENGTH - 1 : MAX_INPUT_LENGTH;
    }

    /**
     * 按动作合并正文与结果。
     * @param action 动作
     * @param body 当前正文，可为空串
     * @param result 模型返回的结果
     * @return 新的正文
     */
    public static String merge(AiAction action, String body, String result) {
        switch (action) {
            case TITLE:
                return prependTitle(body, result);
            case POLISH:
                return replaceSentPart(body, result);
            case SUMMARIZE:
            case CONTINUE:
            default:
                return joinLines(body, result);
        }
    }

    /**
     * 把标题插到开头。便签列表用第一行当标题，所以结果中的换行要压成空格。
     * @param body 正文
     * @param title 标题
     * @return 标题单独成第一行的正文
     */
    private static String prependTitle(String body, String title) {
        String line = title.replace("\r", "").replace(NEW_LINE, " ").trim();
        return joinLines(line, body);
    }

    /**
     * 用润色结果替换发送出去的那一段。超长正文中没有发送的部分必须原样保留，否则会丢内容。
     * @param body 正文
     * @param result 润色结果
     * @return 新的正文
     */
    private static String replaceSentPart(String body, String result) {
        int sent = inputLength(body);
        String rest = body.substring(sent);
        if (rest.isEmpty()) {
            return result;
        }
        // 结果已被去掉首尾空白，原来位于分界处的换行需要补回来
        boolean endsLine = body.substring(0, sent).endsWith(NEW_LINE);
        return endsLine ? joinLines(result, rest) : result + rest;
    }

    /**
     * 连接两段文本，保证两者之间恰好换行：任一段为空或交界处已有换行时不再添加。
     * @param head 前一段
     * @param tail 后一段
     * @return 连接结果
     */
    private static String joinLines(String head, String tail) {
        if (head.isEmpty() || tail.isEmpty() || head.endsWith(NEW_LINE)
                || tail.startsWith(NEW_LINE)) {
            return head + tail;
        }
        return head + NEW_LINE + tail;
    }
}
