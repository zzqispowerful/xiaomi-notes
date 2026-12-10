package net.micode.notes.ai;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** {@link AiTextMerger} 的单元测试。 */
public class AiTextMergerTest {

    /** 追加类动作：空正文、有无结尾换行。 */
    @Test
    public void appendAddsExactlyOneNewLine() {
        for (AiAction action : new AiAction[] { AiAction.SUMMARIZE, AiAction.CONTINUE }) {
            assertEquals("结果", AiTextMerger.merge(action, "", "结果"));
            assertEquals("正文\n结果", AiTextMerger.merge(action, "正文", "结果"));
            assertEquals("正文\n结果", AiTextMerger.merge(action, "正文\n", "结果"));
        }
    }

    /** 标题单独成第一行。 */
    @Test
    public void titleBecomesFirstLine() {
        assertEquals("标题", AiTextMerger.merge(AiAction.TITLE, "", "标题"));
        assertEquals("标题\n正文", AiTextMerger.merge(AiAction.TITLE, "正文", "标题"));
        assertEquals("标题\n正文", AiTextMerger.merge(AiAction.TITLE, "\n正文", "标题"));
        assertEquals("两行 标题\n正文",
                AiTextMerger.merge(AiAction.TITLE, "正文", "两行\r\n标题"));
    }

    /** 润色直接替换正文。 */
    @Test
    public void polishReplacesBody() {
        assertEquals("新", AiTextMerger.merge(AiAction.POLISH, "旧正文\n", "新"));
        assertEquals("新", AiTextMerger.merge(AiAction.POLISH, "", "新"));
    }

    /** 超长正文润色时，没有发送的部分必须保留。 */
    @Test
    public void polishKeepsUnsentPart() {
        String sent = repeat('a', AiTextMerger.MAX_INPUT_LENGTH);
        assertEquals("新尾巴", AiTextMerger.merge(AiAction.POLISH, sent + "尾巴", "新"));

        String sentLine = repeat('a', AiTextMerger.MAX_INPUT_LENGTH - 1) + "\n";
        assertEquals("新\n尾巴", AiTextMerger.merge(AiAction.POLISH, sentLine + "尾巴", "新"));
    }

    /** 发送长度的边界，以及不拆开代理对。 */
    @Test
    public void inputLengthIsLimited() {
        int max = AiTextMerger.MAX_INPUT_LENGTH;
        assertEquals(0, AiTextMerger.inputLength(""));
        assertEquals(max, AiTextMerger.inputLength(repeat('a', max)));
        assertEquals(max, AiTextMerger.inputLength(repeat('a', max + 1)));
        assertEquals(max - 1,
                AiTextMerger.inputLength(repeat('a', max - 1) + "😀"));
    }

    /**
     * @param c 字符
     * @param count 次数
     * @return 由 count 个 c 组成的字符串
     */
    private static String repeat(char c, int count) {
        StringBuilder text = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            text.append(c);
        }
        return text.toString();
    }
}
