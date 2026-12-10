package net.micode.notes.tool;

/**
 * 便签字数统计（纯 Java，可在 JVM 上单元测试）。
 * <p>
 * 规则：每个中日韩文字算 1 字；连续的字母数字串算 1 个词，也计为 1 字；
 * 标点、符号（包括清单勾选标记）和空白不计。
 */
public final class TextStats {

    /** 半角片假名区间的起点 */
    private static final int HALFWIDTH_KATAKANA_FIRST = 0xFF66;

    /** 半角片假名区间的终点（其后的两个浊点符号不单独算字） */
    private static final int HALFWIDTH_KATAKANA_LAST = 0xFF9D;

    private TextStats() {
    }

    /**
     * 统计一段文本的字数。按 code point 遍历，增补平面字符（如扩展 B 区汉字）只算一次。
     *
     * @param text 待统计文本，可为 null
     * @return 字数；null 或空文本返回 0
     */
    public static int countWords(CharSequence text) {
        if (text == null) {
            return 0;
        }
        int count = 0;
        boolean inWord = false;
        int index = 0;
        while (index < text.length()) {
            int codePoint = Character.codePointAt(text, index);
            index += Character.charCount(codePoint);
            if (isCjk(codePoint)) {
                count++;
                inWord = false;
            } else if (Character.isLetterOrDigit(codePoint)) {
                // 只在一串字母数字的开头计数
                count += inWord ? 0 : 1;
                inWord = true;
            } else if (!isCombiningMark(codePoint)) {
                // 组合记号（如分解形式的重音）依附于前一个字符，不能打断单词
                inWord = false;
            }
        }
        return count;
    }

    /**
     * 判断是否为逐字计数的中日韩文字。
     * 不用 Character.UnicodeScript，是因为它要到 Android API 24 才有。
     *
     * @param codePoint 字符码点
     * @return 汉字、假名或谚文返回 true
     */
    private static boolean isCjk(int codePoint) {
        if (Character.isIdeographic(codePoint)) {
            return true;
        }
        // 假名区块里混有标点（如中点），必须同时是字母才算
        if (!Character.isLetter(codePoint)) {
            return false;
        }
        if (codePoint >= HALFWIDTH_KATAKANA_FIRST && codePoint <= HALFWIDTH_KATAKANA_LAST) {
            return true;
        }
        Character.UnicodeBlock block = Character.UnicodeBlock.of(codePoint);
        return block == Character.UnicodeBlock.HIRAGANA
                || block == Character.UnicodeBlock.KATAKANA
                || block == Character.UnicodeBlock.KATAKANA_PHONETIC_EXTENSIONS
                || block == Character.UnicodeBlock.HANGUL_SYLLABLES
                || block == Character.UnicodeBlock.HANGUL_JAMO
                || block == Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO;
    }

    /**
     * 判断是否为组合记号。
     *
     * @param codePoint 字符码点
     * @return 三类组合记号返回 true
     */
    private static boolean isCombiningMark(int codePoint) {
        int type = Character.getType(codePoint);
        return type == Character.NON_SPACING_MARK
                || type == Character.COMBINING_SPACING_MARK
                || type == Character.ENCLOSING_MARK;
    }
}
