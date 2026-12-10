package net.micode.notes.tool;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** {@link TextStats} 的单元测试。 */
public class TextStatsTest {

    /** null、空串、纯空白和纯标点都是 0。 */
    @Test
    public void emptyAndPunctuationOnlyCountZero() {
        assertEquals(0, TextStats.countWords(null));
        assertEquals(0, TextStats.countWords(""));
        assertEquals(0, TextStats.countWords(" \n\t　"));
        assertEquals(0, TextStats.countWords("，。！？……（）,.!?()[]*"));
    }

    /** 中文逐字计数。 */
    @Test
    public void eachChineseCharacterCountsOne() {
        assertEquals(6, TextStats.countWords("今天天气很好！"));
    }

    /** 连续字母数字算一个词，空白和标点分隔。 */
    @Test
    public void lettersAndDigitsCountPerRun() {
        assertEquals(2, TextStats.countWords("hello, world"));
        assertEquals(1, TextStats.countWords("abc123def"));
        assertEquals(2, TextStats.countWords("3.14"));
    }

    /** 中英混排时汉字会结束前面的单词。 */
    @Test
    public void mixedText() {
        // MIUI(1) 便签(2) 2(1) 个(1) widget(1)
        assertEquals(6, TextStats.countWords("MIUI便签2个widget"));
    }

    /** 假名和谚文逐字计数，假名区块里的中点不算。 */
    @Test
    public void kanaAndHangulCountPerCharacter() {
        assertEquals(4, TextStats.countWords("ひら・カナ"));
        assertEquals(2, TextStats.countWords("한글"));
        assertEquals(2, TextStats.countWords("ｶﾅ"));
    }

    /** 增补平面汉字占两个 char，但只算一个字。 */
    @Test
    public void supplementaryCharactersCountOnce() {
        String extensionB = new String(Character.toChars(0x20000));
        String mathBoldA = new String(Character.toChars(0x1D400));

        assertEquals(2, TextStats.countWords(extensionB + extensionB));
        assertEquals(1, TextStats.countWords(mathBoldA + mathBoldA));
    }

    /** 表情不计数。 */
    @Test
    public void emojiIsNotCounted() {
        String smile = new String(Character.toChars(0x1F600));

        assertEquals(1, TextStats.countWords(smile + "好" + smile));
    }

    /** 分解形式的重音字母不会把单词切开。 */
    @Test
    public void combiningMarkDoesNotSplitWord() {
        assertEquals(1, TextStats.countWords("cafés"));
    }

    /** 清单模式的勾选标记不计。 */
    @Test
    public void checkListMarksAreNotCounted() {
        assertEquals(0, TextStats.countWords("√ □ "));
        assertEquals(4, TextStats.countWords("√ 牛奶\n□ 面包\n"));
    }

    /** 不成对的代理字符不会导致异常，也不计数。 */
    @Test
    public void loneSurrogateIsIgnored() {
        assertEquals(1, TextStats.countWords("a\uD840"));
    }
}
