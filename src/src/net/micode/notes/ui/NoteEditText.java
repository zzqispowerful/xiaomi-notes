/*
 * Copyright (c) 2010-2011, The MiCode Open Source Community (www.micode.net)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *        http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package net.micode.notes.ui;

import android.content.Context;
import android.graphics.Rect;
import android.text.Layout;
import android.text.Selection;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.URLSpan;
import android.util.AttributeSet;
import android.util.Log;
import android.view.ContextMenu;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.view.MenuItem.OnMenuItemClickListener;
import android.view.MotionEvent;
import android.widget.EditText;

import net.micode.notes.R;

import java.util.HashMap;
import java.util.Map;

/**
 * 清单（check list）模式下每一条待办项使用的自定义输入框，继承自 EditText。
 *
 * 职责：按下时按触摸坐标把光标定位到点击的字符位置；拦截删除键与回车键，在行首退格时把本行
 * 合并到上一行、回车时把光标之后的文本拆成新的一行；为选中区域内的 URLSpan（电话、网页、邮箱
 * 链接）生成上下文菜单，点击后打开对应链接。
 *
 * 主要协作类：NoteEditActivity 实现内部接口 OnTextViewChangeListener，接收删除 / 回车 / 文本变化
 * 回调；本类由 note_edit_list_item 布局加载，多个实例被放进 NoteEditActivity 的 mEditTextList，
 * 并通过 setIndex 记住各自下标。在整个应用中位于 UI 层，是笔记编辑页清单模式的输入控件。
 */
public class NoteEditText extends EditText {
    // 日志输出用的 TAG
    private static final String TAG = "NoteEditText";
    // 本输入框在清单列表 mEditTextList 中的下标，回调时用于告知监听者要删除 / 插入哪一行
    private int mIndex;
    // 按下删除键瞬间记录的光标起始位置，在 onKeyUp 里据此判断是否为「行首退格」
    private int mSelectionStartBeforeDelete;

    // 链接 URL 的协议前缀，用于在上下文菜单中区分链接类型（电话）
    private static final String SCHEME_TEL = "tel:" ;
    // 网页链接前缀；注意只登记了 http:，https: 开头的链接会落到「其他」类型
    private static final String SCHEME_HTTP = "http:" ;
    // 邮件链接前缀
    private static final String SCHEME_EMAIL = "mailto:" ;

    // 协议前缀 -> 上下文菜单标题字符串资源 id 的映射，用于给不同类型的链接显示不同菜单文案
    private static final Map<String, Integer> sSchemaActionResMap = new HashMap<String, Integer>();
    // 静态初始化：把三种协议前缀与对应的菜单文案资源 id 登记到 sSchemaActionResMap
    static {
        sSchemaActionResMap.put(SCHEME_TEL, R.string.note_link_tel);
        sSchemaActionResMap.put(SCHEME_HTTP, R.string.note_link_web);
        sSchemaActionResMap.put(SCHEME_EMAIL, R.string.note_link_email);
    }

    /**
     * Call by the {@link NoteEditActivity} to delete or add edit text
     */
/**
 * 清单输入框向编辑页报告结构变化的回调接口，由 NoteEditActivity 实现。
 *
 * 设计目的：单个 NoteEditText 只知道自己这一行，无法增删清单项，因此把「删除本行、在当前行后
 * 插入新行、显示 / 隐藏本行的勾选框」等操作通过本接口上抛给持有 mEditTextList 的 Activity 处理。
 * 在整个应用中位于 UI 层，是自定义控件与编辑页之间的解耦接口。
 */
    public interface OnTextViewChangeListener {
        /**
         * Delete current edit text when {@link KeyEvent#KEYCODE_DEL} happens
         * and the text is null
         */
        /**
         * 删除第 index 行清单项，并把该行剩余文本合并到相邻行。
         * @param index 触发删除的输入框在清单中的下标
         * @param text  被删除行删除前剩余的文本，由监听者拼接到上一行
         */
        void onEditTextDelete(int index, String text);

        /**
         * Add edit text after current edit text when {@link KeyEvent#KEYCODE_ENTER}
         * happen
         */
        /**
         * 在第 index 行之后插入一个新的清单项，内容为 text。
         * @param index 新行插入位置的下标
         * @param text  回车后从当前行光标处截出的、作为新行初始内容的文本
         */
        void onEditTextEnter(int index, String text);

        /**
         * Hide or show item option when text change
         */
        /**
         * 通知监听者第 index 行是否有文本，用于显示 / 隐藏该行的勾选框。
         * @param index   发生变化的输入框下标
         * @param hasText true 表示该行需要显示勾选框，false 表示隐藏
         */
        void onTextChange(int index, boolean hasText);
    }

    // 回调监听者（通常是 NoteEditActivity），在删除 / 回车 / 文本变化时被调用；未设置时按键走默认行为
    private OnTextViewChangeListener mOnTextViewChangeListener;

    /**
     * 仅带 Context 的构造方法，供代码里直接 new 使用；把清单下标 mIndex 初始化为 0。
     * @param context 上下文
     */
    public NoteEditText(Context context) {
        super(context, null);
        mIndex = 0;
    }

    /**
     * 设置本输入框在清单列表中的下标；清单增删行后由 NoteEditActivity 重新编号。
     * @param index 新的下标
     */
    public void setIndex(int index) {
        mIndex = index;
    }

    /**
     * 注入回调监听者，由 NoteEditActivity 在 getListItem 创建每一行时设置。
     * @param listener 监听者；传 null 表示不启用清单的删除 / 回车合并行为
     */
    public void setOnTextViewChangeListener(OnTextViewChangeListener listener) {
        mOnTextViewChangeListener = listener;
    }

    /**
     * 由 XML 布局加载时调用的构造方法，使用系统默认的 editTextStyle。
     * @param context 上下文
     * @param attrs   XML 中声明的属性集合
     */
    public NoteEditText(Context context, AttributeSet attrs) {
        super(context, attrs, android.R.attr.editTextStyle);
    }

    /**
     * 带默认样式资源的三参构造方法，交给父类完成初始化。
     * @param context  上下文
     * @param attrs    XML 中声明的属性集合
     * @param defStyle 默认样式资源 id
     */
    public NoteEditText(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        // TODO Auto-generated constructor stub
    }

    /**
     * 重写触摸事件：仅在 ACTION_DOWN 时把触摸坐标换算成文本内偏移并设置光标，
     * 使点击带链接的富文本时选区能落在链接范围内；其余动作交回父类处理。
     * @param event 触摸事件
     * @return 父类 onTouchEvent 的结果，表示事件是否被消费
     */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN:

                // 把相对本 View 的触摸坐标换算成相对文本内容的坐标：先减去左 / 上内边距，
                // 再加上滚动偏移，这样后面用 Layout 计算行号与字符偏移才准确
                int x = (int) event.getX();
                int y = (int) event.getY();
                x -= getTotalPaddingLeft();
                y -= getTotalPaddingTop();
                x += getScrollX();
                y += getScrollY();

                // 借助 Layout 把换算后的坐标转成文本内偏移：先按 y 求行号，再在该行按 x 求最近字符位置
                Layout layout = getLayout();
                int line = layout.getLineForVertical(y);
                int off = layout.getOffsetForHorizontal(line, x);
                // 把光标放到计算出的偏移处；这样点击链接文字时选区落在链接范围内，便于 onCreateContextMenu 命中 URLSpan
                Selection.setSelection(getText(), off);
                break;
        }

        return super.onTouchEvent(event);
    }

    /**
     * 按键按下拦截：回车键在已设置监听者时返回 false（不让父类插入换行，改由 onKeyUp 拆行）；
     * 删除键按下时先记录光标起始位置，供 onKeyUp 判断退格是否发生在行首。
     * @param keyCode 按键码
     * @param event   按键事件
     * @return 交给父类 onKeyDown 的结果；回车且已设置监听者时直接返回 false
     */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_ENTER:
                if (mOnTextViewChangeListener != null) {
                    return false;
                }
                break;
            case KeyEvent.KEYCODE_DEL:
                // 文本被删除之前保存光标位置；onKeyDown 阶段内容尚未改变，才能拿到「退格之前」的选区
                mSelectionStartBeforeDelete = getSelectionStart();
                break;
            default:
                break;
        }
        return super.onKeyDown(keyCode, event);
    }

    /**
     * 按键抬起拦截，是清单合并 / 拆分的核心：
     * 删除键且光标原本在行首（且不是第一行）时回调 onEditTextDelete 合并到上一行；
     * 回车键时把光标之后的文本截出来，回调 onEditTextEnter 在其后插入一个新清单项。
     * @param keyCode 按键码
     * @param event   按键事件
     * @return 删除已由监听者处理时返回 true 消费事件，否则返回父类 onKeyUp 结果
     */
    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        switch(keyCode) {
            case KeyEvent.KEYCODE_DEL:
                if (mOnTextViewChangeListener != null) {
                    // 「退格发生在行首」：删除前光标在 0 且不是第一行，说明本行应与上一行合并
                    if (0 == mSelectionStartBeforeDelete && mIndex != 0) {
                        mOnTextViewChangeListener.onEditTextDelete(mIndex, getText().toString());
                        return true;
                    }
                } else {
                    Log.d(TAG, "OnTextViewChangeListener was not seted");
                }
                break;
            case KeyEvent.KEYCODE_ENTER:
                if (mOnTextViewChangeListener != null) {
                    // 以当前光标为界把这一行拆成两半：光标左侧留在本行，右侧文本交给新插入的一行
                    int selectionStart = getSelectionStart();
                    // 取出光标之后的文本，作为新清单项的初始内容
                    String text = getText().subSequence(selectionStart, length()).toString();
                    // 本行只保留光标之前的文本，避免回车在本行插入换行符
                    setText(getText().subSequence(0, selectionStart));
                    // 新行应插到当前行的下一位置，故下标传 mIndex+1
                    mOnTextViewChangeListener.onEditTextEnter(mIndex + 1, text);
                } else {
                    Log.d(TAG, "OnTextViewChangeListener was not seted");
                }
                break;
            default:
                break;
        }
        return super.onKeyUp(keyCode, event);
    }

    /**
     * 焦点变化时通知 Activity 显示或隐藏本行的勾选框：失去焦点且本行为空时隐藏，其余情况显示。
     * @param focused               是否获得焦点
     * @param direction             焦点移动方向
     * @param previouslyFocusedRect 之前获得焦点的视图区域
     */
    @Override
    protected void onFocusChanged(boolean focused, int direction, Rect previouslyFocusedRect) {
        if (mOnTextViewChangeListener != null) {
            // 空行且失去焦点时隐藏勾选框，避免空白行上也显示一个可勾选的复选框
            if (!focused && TextUtils.isEmpty(getText())) {
                mOnTextViewChangeListener.onTextChange(mIndex, false);
            } else {
                mOnTextViewChangeListener.onTextChange(mIndex, true);
            }
        }
        super.onFocusChanged(focused, direction, previouslyFocusedRect);
    }

    /**
     * 创建上下文菜单：当选区恰好命中一个 URLSpan（电话 / 网页 / 邮箱）时，依据其 URL 的协议前缀
     * 选择对应菜单文案，点击菜单项即触发该链接。
     * @param menu 系统传入、供添加菜单项的上下文菜单
     */
    @Override
    protected void onCreateContextMenu(ContextMenu menu) {
        if (getText() instanceof Spanned) {
            int selStart = getSelectionStart();
            int selEnd = getSelectionEnd();

            int min = Math.min(selStart, selEnd);
            int max = Math.max(selStart, selEnd);

            // 取选区 [min,max] 内覆盖的所有 URLSpan；仅当恰好命中 1 个时才生成菜单
            final URLSpan[] urls = ((Spanned) getText()).getSpans(min, max, URLSpan.class);
            // 选区内多于一个链接时无法确定用户想打开哪一个，这里直接不添加菜单
            if (urls.length == 1) {
                int defaultResId = 0;
                for(String schema: sSchemaActionResMap.keySet()) {
                    // 用 indexOf 判断 URL 中是否包含某个协议前缀，命中即取对应的菜单文案资源 id
                    if(urls[0].getURL().indexOf(schema) >= 0) {
                        defaultResId = sSchemaActionResMap.get(schema);
                        break;
                    }
                }

                // 三种协议前缀都没匹配上，使用「其他链接」的通用文案
                if (defaultResId == 0) {
                    defaultResId = R.string.note_link_other;
                }

                // 添加一个菜单项并挂上点击监听，点击时直接调用 URLSpan.onClick 打开链接
                menu.add(0, 0, 0, defaultResId).setOnMenuItemClickListener(
                        // 匿名内部类：菜单点击时触发上面选中的那个 URLSpan
                        new OnMenuItemClickListener() {
                            // 点击回调：打开链接并消费该菜单事件
                            public boolean onMenuItemClick(MenuItem item) {
                                // goto a new intent
                                // 把点击交给 URLSpan 自身处理：它会按 URL 发出拨号 / 打开网页 / 发邮件等 Intent
                                urls[0].onClick(NoteEditText.this);
                                return true;
                            }
                        });
            }
        }
        super.onCreateContextMenu(menu);
    }
}
