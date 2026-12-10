package net.micode.notes.ai;

import net.micode.notes.R;

/**
 * AI 助手支持的几种动作。每个动作自带菜单文字、结果弹窗中「应用结果」按钮的文字，
 * 以及发给大模型的系统提示词。提示词不属于界面文字，因此直接写在这里而不进资源文件。
 */
public enum AiAction {
    /** 总结摘要：结果追加到正文末尾 */
    SUMMARIZE(R.string.ai_action_summarize, R.string.ai_apply_append,
            "你是便签助手。请用简洁的几句话总结用户给出的便签内容。"),

    /** 生成标题：结果作为第一行插到正文开头 */
    TITLE(R.string.ai_action_title, R.string.ai_apply_prepend,
            "你是便签助手。请为用户给出的便签内容拟一个简短的标题，只有一行，不加引号和句号。"),

    /** 润色改写：结果替换正文 */
    POLISH(R.string.ai_action_polish, R.string.ai_apply_replace,
            "你是便签助手。请润色改写用户给出的便签内容，使表达通顺准确，保持原意和段落结构。"),

    /** 续写：结果追加到正文末尾 */
    CONTINUE(R.string.ai_action_continue, R.string.ai_apply_append,
            "你是便签助手。请顺着用户给出的便签内容自然地继续往下写，不要重复原文。");

    /** 所有提示词共用的输出要求：结果会直接写进便签，所以不能夹带解释 */
    private static final String OUTPUT_RULE = "只输出结果本身，不加任何解释，使用与原文一致的语言。";

    private final int mMenuTextId;
    private final int mApplyTextId;
    private final String mSystemPrompt;

    /**
     * @param menuTextId 动作列表中显示的文字资源 id
     * @param applyTextId 结果弹窗中「应用结果」按钮的文字资源 id
     * @param task 该动作特有的任务描述
     */
    AiAction(int menuTextId, int applyTextId, String task) {
        mMenuTextId = menuTextId;
        mApplyTextId = applyTextId;
        mSystemPrompt = task;
    }

    /**
     * @return 动作列表中显示的文字资源 id
     */
    public int getMenuTextId() {
        return mMenuTextId;
    }

    /**
     * @return 结果弹窗中「应用结果」按钮的文字资源 id
     */
    public int getApplyTextId() {
        return mApplyTextId;
    }

    /**
     * @return 发给大模型的完整系统提示词（任务描述加统一的输出要求）
     */
    public String getSystemPrompt() {
        return mSystemPrompt + OUTPUT_RULE;
    }
}
