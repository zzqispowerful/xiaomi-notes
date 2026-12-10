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

import android.app.Activity;
import android.app.AlertDialog;
import android.app.SearchManager;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Paint;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.text.Editable;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.text.style.BackgroundColorSpan;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.CompoundButton.OnCheckedChangeListener;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import net.micode.notes.R;
import net.micode.notes.ai.AiAssistant;
import net.micode.notes.data.Notes;
import net.micode.notes.data.Notes.TextNote;
import net.micode.notes.model.WorkingNote;
import net.micode.notes.model.WorkingNote.NoteSettingChangedListener;
import net.micode.notes.tool.DataUtils;
import net.micode.notes.tool.ResourceParser;
import net.micode.notes.tool.ResourceParser.TextAppearanceResources;
import net.micode.notes.tool.TextStats;
import net.micode.notes.tool.TrashManager;
import net.micode.notes.ui.DateTimePickerDialog.OnDateTimeSetListener;
import net.micode.notes.ui.NoteEditText.OnTextViewChangeListener;
import net.micode.notes.widget.NoteWidgetProvider_2x;
import net.micode.notes.widget.NoteWidgetProvider_4x;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * 笔记编辑页面（Activity）：展示并编辑单条笔记，是「列表 -> 编辑」流程的编辑端。
 *
 * 职责：依据启动 Intent 的 action（ACTION_VIEW 打开已有笔记 / ACTION_INSERT_OR_EDIT 新建笔记）
 * 初始化 WorkingNote；渲染正文、背景色、字体大小、提醒时间与清单（check list）模式；处理分享、
 * 发送到桌面、删除、设置闹钟提醒、AI 助手等菜单操作（右上角「⋮」或实体菜单键）；实时显示字数；在生命周期回调（onPause / onSaveInstanceState /
 * onBackPressed）里把编辑内容保存回数据库，并按需刷新桌面小部件。
 *
 * 主要协作类：WorkingNote（内存中的笔记模型，通过 NoteSettingChangedListener 回调本页刷新界面）、
 * DataUtils（数据库增删改查）、TrashManager（删除时移入回收站）、
 * ResourceParser / TextAppearanceResources（背景与字体资源映射）、
 * DateTimePickerDialog 与 NoteEditText（提醒时间选择、清单输入控件）、NotesListActivity（列表页，
 * 本页以 setResult(RESULT_OK) 通知其刷新）、AlarmScheduler 与 NoteWidgetProvider_2x / _4x
 * （提醒闹钟与桌面小部件）、OverflowMenu 与 TextStats（菜单按钮与字数统计）。在整个应用中位于 UI 层，与 NotesListActivity 共同构成主界面。
 */
public class NoteEditActivity extends Activity implements OnClickListener,
        NoteSettingChangedListener, OnTextViewChangeListener {
    /**
     * 编辑页头部区域的 ViewHolder，缓存标题栏上几个控件的引用，避免反复 findViewById。
     * 仅在本 Activity 内部使用，对应 note_edit.xml 的头部布局。
     */
    private class HeadViewHolder {
        // 显示笔记最后修改时间的文本
        public TextView tvModified;

        // 显示字数的文本
        public TextView tvWordCount;

        // 提醒（闹钟）图标
        public ImageView ivAlertIcon;

        // 显示提醒时间的文本（相对时间或「已过期」）
        public TextView tvAlertDate;

        // 打开背景色选择面板的按钮（图标）
        public ImageView ibSetBgColor;
    }

    // 背景色按钮 id -> 背景色常量；点击颜色按钮时据此查出要设置的颜色。随后的 static 块完成初始化
    private static final Map<Integer, Integer> sBgSelectorBtnsMap = new HashMap<Integer, Integer>();
    static {
        sBgSelectorBtnsMap.put(R.id.iv_bg_yellow, ResourceParser.YELLOW);
        sBgSelectorBtnsMap.put(R.id.iv_bg_red, ResourceParser.RED);
        sBgSelectorBtnsMap.put(R.id.iv_bg_blue, ResourceParser.BLUE);
        sBgSelectorBtnsMap.put(R.id.iv_bg_green, ResourceParser.GREEN);
        sBgSelectorBtnsMap.put(R.id.iv_bg_white, ResourceParser.WHITE);
    }

    // 背景色常量 -> 对应「选中态」图标 id；用于高亮当前选中的背景色。随后的 static 块完成初始化
    private static final Map<Integer, Integer> sBgSelectorSelectionMap = new HashMap<Integer, Integer>();
    static {
        sBgSelectorSelectionMap.put(ResourceParser.YELLOW, R.id.iv_bg_yellow_select);
        sBgSelectorSelectionMap.put(ResourceParser.RED, R.id.iv_bg_red_select);
        sBgSelectorSelectionMap.put(ResourceParser.BLUE, R.id.iv_bg_blue_select);
        sBgSelectorSelectionMap.put(ResourceParser.GREEN, R.id.iv_bg_green_select);
        sBgSelectorSelectionMap.put(ResourceParser.WHITE, R.id.iv_bg_white_select);
    }

    // 字号按钮 id -> 字号常量；点击字号按钮时据此查出目标字号。随后的 static 块完成初始化
    private static final Map<Integer, Integer> sFontSizeBtnsMap = new HashMap<Integer, Integer>();
    static {
        sFontSizeBtnsMap.put(R.id.ll_font_large, ResourceParser.TEXT_LARGE);
        sFontSizeBtnsMap.put(R.id.ll_font_small, ResourceParser.TEXT_SMALL);
        sFontSizeBtnsMap.put(R.id.ll_font_normal, ResourceParser.TEXT_MEDIUM);
        sFontSizeBtnsMap.put(R.id.ll_font_super, ResourceParser.TEXT_SUPER);
    }

    // 字号常量 -> 对应「选中态」图标 id；用于高亮当前选中的字号。随后的 static 块完成初始化
    private static final Map<Integer, Integer> sFontSelectorSelectionMap = new HashMap<Integer, Integer>();
    static {
        sFontSelectorSelectionMap.put(ResourceParser.TEXT_LARGE, R.id.iv_large_select);
        sFontSelectorSelectionMap.put(ResourceParser.TEXT_SMALL, R.id.iv_small_select);
        sFontSelectorSelectionMap.put(ResourceParser.TEXT_MEDIUM, R.id.iv_medium_select);
        sFontSelectorSelectionMap.put(ResourceParser.TEXT_SUPER, R.id.iv_super_select);
    }

    // 日志输出用的 TAG
    private static final String TAG = "NoteEditActivity";

    // 头部栏控件的持有者
    private HeadViewHolder mNoteHeaderHolder;

    // 标题栏整体视图，切换背景色时改它的背景
    private View mHeadViewPanel;

    // 背景色选择面板（点击面板外区域时收起）
    private View mNoteBgColorSelector;

    // 字号选择面板（点击面板外区域时收起）
    private View mFontSizeSelector;

    // 普通模式下的正文输入框
    private EditText mNoteEditor;

    // 正文区域容器，切换背景色时改它的背景
    private View mNoteEditorPanel;

    // 当前正在编辑的笔记模型，所有读写与保存都通过它完成
    private WorkingNote mWorkingNote;

    // 默认偏好设置，用于持久化用户选择的字号
    private SharedPreferences mSharedPrefs;
    // 当前字号常量（ResourceParser 中的 TEXT_SMALL / MEDIUM / LARGE / SUPER）
    private int mFontSizeId;

    // 偏好设置中存放字号的键名
    private static final String PREFERENCE_FONT_SIZE = "pref_font_size";

    // 发送到桌面的快捷方式标题最大字符数，超长则截断
    private static final int SHORTCUT_ICON_TITLE_MAX_LEN = 10;

    // 清单模式下标记「已勾选」的前缀字符（勾号），正文用它持久化勾选状态
    public static final String TAG_CHECKED = String.valueOf('\u221A');
    // 清单模式下标记「未勾选」的前缀字符（空方框）
    public static final String TAG_UNCHECKED = String.valueOf('\u25A1');

    // 清单模式下容纳各行 NoteEditText 的容器，增删清单项都作用于它
    private LinearLayout mEditTextList;

    // 从搜索结果进入时带过来的搜索词，用于在正文中高亮命中的关键字
    private String mUserQuery;
    // 由 mUserQuery 转义后编译出的正则，配合 Matcher 给正文加背景高亮
    private Pattern mPattern;

    // 挂在正文框和每个清单行上，任一处内容变化都重新统计字数
    private final TextWatcher mWordCountWatcher = new TextWatcher() {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            // 只关心变化后的结果
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
            // 只关心变化后的结果
        }

        @Override
        public void afterTextChanged(Editable s) {
            updateWordCount();
        }
    };

    // AI 助手控制器，通过下面的 NoteBody 实现读写正文
    private final AiAssistant mAiAssistant = new AiAssistant(this, new AiAssistant.NoteBody() {
        @Override
        public String getText() {
            return mNoteEditor.getText().toString();
        }

        @Override
        public void setText(String text) {
            mNoteEditor.setText(text);
            mNoteEditor.setSelection(mNoteEditor.getText().length());
            // 立即同步到 WorkingNote，之后由 onPause / onBackPressed 的 saveNote 落库
            getWorkingText();
        }

        @Override
        public boolean isCheckListMode() {
            return mWorkingNote.getCheckListMode() == TextNote.MODE_CHECK_LIST;
        }
    });

    /**
     * 生命周期：创建页面。设置布局，按启动 Intent 初始化笔记状态，最后初始化界面控件资源。
     * 若 savedInstanceState 为空且按 Intent 初始化失败（如笔记已不存在），直接 finish 结束页面。
     * @param savedInstanceState 上次保存的实例状态；非空时由 onRestoreInstanceState 负责恢复
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        this.setContentView(R.layout.note_edit);

        if (savedInstanceState == null && !initActivityState(getIntent())) {
            finish();
            return;
        }
        initResources();
    }

    /**
     * Current activity may be killed when the memory is low. Once it is killed, for another time
     * user load this activity, we should restore the former state
     */
    /**
     * 生命周期：Activity 被系统回收后重建时恢复现场。若保存状态里带有笔记 id，就按 ACTION_VIEW
     * 重新加载该笔记，避免回到列表页或丢失正在编辑的内容。
     * @param savedInstanceState 之前在 onSaveInstanceState 中保存的 Bundle
     */
    @Override
    protected void onRestoreInstanceState(Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        if (savedInstanceState != null && savedInstanceState.containsKey(Intent.EXTRA_UID)) {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.putExtra(Intent.EXTRA_UID, savedInstanceState.getLong(Intent.EXTRA_UID));
            if (!initActivityState(intent)) {
                finish();
                return;
            }
            Log.d(TAG, "Restoring from killed activity");
        }
    }

    /**
     * 根据 Intent 的 action 构造当前要编辑的 WorkingNote，是编辑页数据初始化的核心。
     * ACTION_VIEW：校验笔记存在后 load；ACTION_INSERT_OR_EDIT：处理新建、来电记录笔记复用，
     * 并按需设置软键盘显示策略；其余 action 视为不支持并结束页面。
     * @param intent 启动本页的 Intent，携带 action、笔记 id、文件夹 id、widget 信息等
     * @return 初始化成功返回 true；数据非法或不支持时返回 false 并由调用方 finish
     */
    private boolean initActivityState(Intent intent) {
        /**
         * If the user specified the {@link Intent#ACTION_VIEW} but not provided with id,
         * then jump to the NotesListActivity
         */
        mWorkingNote = null;
        // ACTION_VIEW：打开已有笔记（也包含从搜索结果进入），按笔记 id 校验并加载
        if (TextUtils.equals(Intent.ACTION_VIEW, intent.getAction())) {
            long noteId = intent.getLongExtra(Intent.EXTRA_UID, 0);
            mUserQuery = "";

            /**
             * Starting from the searched result
             */
            if (intent.hasExtra(SearchManager.EXTRA_DATA_KEY)) {
                noteId = Long.parseLong(intent.getStringExtra(SearchManager.EXTRA_DATA_KEY));
                // 系统搜索框放进来的是 CharSequence，用 getStringExtra 取会得到 null，高亮就丢了
                CharSequence query = intent.getCharSequenceExtra(SearchManager.USER_QUERY);
                mUserQuery = query == null ? "" : query.toString();
            }

            if (!DataUtils.visibleInNoteDatabase(getContentResolver(), noteId, Notes.TYPE_NOTE)) {
                Intent jump = new Intent(this, NotesListActivity.class);
                startActivity(jump);
                showToast(R.string.error_note_not_exist);
                finish();
                return false;
            } else {
                mWorkingNote = WorkingNote.load(this, noteId);
                if (mWorkingNote == null) {
                    Log.e(TAG, "load note failed with note id" + noteId);
                    finish();
                    return false;
                }
            }
            getWindow().setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
                            | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        } else if(TextUtils.equals(Intent.ACTION_INSERT_OR_EDIT, intent.getAction())) {
            // New note
            long folderId = intent.getLongExtra(Notes.INTENT_EXTRA_FOLDER_ID, 0);
            int widgetId = intent.getIntExtra(Notes.INTENT_EXTRA_WIDGET_ID,
                    AppWidgetManager.INVALID_APPWIDGET_ID);
            int widgetType = intent.getIntExtra(Notes.INTENT_EXTRA_WIDGET_TYPE,
                    Notes.TYPE_WIDGET_INVALIDE);
            int bgResId = intent.getIntExtra(Notes.INTENT_EXTRA_BACKGROUND_ID,
                    ResourceParser.getDefaultBgId(this));

            // Parse call-record note
            String phoneNumber = intent.getStringExtra(Intent.EXTRA_PHONE_NUMBER);
            long callDate = intent.getLongExtra(Notes.INTENT_EXTRA_CALL_DATE, 0);
            if (callDate != 0 && phoneNumber != null) {
                if (TextUtils.isEmpty(phoneNumber)) {
                    Log.w(TAG, "The call record number is null");
                }
                long noteId = 0;
                if ((noteId = DataUtils.getNoteIdByPhoneNumberAndCallDate(getContentResolver(),
                        phoneNumber, callDate)) > 0) {
                    mWorkingNote = WorkingNote.load(this, noteId);
                    if (mWorkingNote == null) {
                        Log.e(TAG, "load call note failed with note id" + noteId);
                        finish();
                        return false;
                    }
                } else {
                    mWorkingNote = WorkingNote.createEmptyNote(this, folderId, widgetId,
                            widgetType, bgResId);
                    mWorkingNote.convertToCallNote(phoneNumber, callDate);
                }
            } else {
                mWorkingNote = WorkingNote.createEmptyNote(this, folderId, widgetId, widgetType,
                        bgResId);
            }

            getWindow().setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                            | WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        } else {
            Log.e(TAG, "Intent not specified action, should not support");
            finish();
            return false;
        }
        mWorkingNote.setOnSettingStatusChangedListener(this);
        return true;
    }

    /**
     * 生命周期：回到前台时按当前 mWorkingNote 重新渲染整屏（正文、背景、时间、提醒、清单）。
     */
    @Override
    protected void onResume() {
        super.onResume();
        initNoteScreen();
    }

    /**
     * 把 WorkingNote 的状态同步到界面：设置字号；按是否清单模式切换编辑器；清除旧的背景选中
     * 标记并应用当前背景；填写修改时间；刷新提醒头部。
     */
    private void initNoteScreen() {
        mNoteEditor.setTextAppearance(this, TextAppearanceResources
                .getTexAppearanceResource(mFontSizeId));
        if (mWorkingNote.getCheckListMode() == TextNote.MODE_CHECK_LIST) {
            switchToListMode(mWorkingNote.getContent());
        } else {
            mNoteEditor.setText(getHighlightQueryResult(mWorkingNote.getContent(), mUserQuery));
            mNoteEditor.setSelection(mNoteEditor.getText().length());
        }
        for (Integer id : sBgSelectorSelectionMap.keySet()) {
            findViewById(sBgSelectorSelectionMap.get(id)).setVisibility(View.GONE);
        }
        mHeadViewPanel.setBackgroundResource(mWorkingNote.getTitleBgResId());
        mNoteEditorPanel.setBackgroundResource(mWorkingNote.getBgColorResId());

        mNoteHeaderHolder.tvModified.setText(DateUtils.formatDateTime(this,
                mWorkingNote.getModifiedDate(), DateUtils.FORMAT_SHOW_DATE
                        | DateUtils.FORMAT_NUMERIC_DATE | DateUtils.FORMAT_SHOW_TIME
                        | DateUtils.FORMAT_SHOW_YEAR));

        /**
         * TODO: Add the menu for setting alert. Currently disable it because the DateTimePicker
         * is not ready
         */
        showAlertHeader();
    }

    /**
     * 刷新头部提醒区域：有提醒时显示相对时间（已过期则显示「已过期」）与图标，否则隐藏两者。
     */
    private void showAlertHeader() {
        if (mWorkingNote.hasClockAlert()) {
            long time = System.currentTimeMillis();
            if (time > mWorkingNote.getAlertDate()) {
                mNoteHeaderHolder.tvAlertDate.setText(R.string.note_alert_expired);
            } else {
                mNoteHeaderHolder.tvAlertDate.setText(DateUtils.getRelativeTimeSpanString(
                        mWorkingNote.getAlertDate(), time, DateUtils.MINUTE_IN_MILLIS));
            }
            mNoteHeaderHolder.tvAlertDate.setVisibility(View.VISIBLE);
            mNoteHeaderHolder.ivAlertIcon.setVisibility(View.VISIBLE);
        } else {
            mNoteHeaderHolder.tvAlertDate.setVisibility(View.GONE);
            mNoteHeaderHolder.ivAlertIcon.setVisibility(View.GONE);
        };
    }

    /**
     * 生命周期：singleTop 复用本页时收到新 Intent，按新 Intent 重新初始化笔记状态。
     * @param intent 新的启动 Intent
     */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // 即将换成另一条笔记，进行中的 AI 请求结果不能写到新笔记上
        mAiAssistant.dismiss();
        initActivityState(intent);
        invalidateOptionsMenu();
    }

    /**
     * 生命周期：保存实例状态。对尚未落库的新笔记先保存以生成 id，再把笔记 id 写入 Bundle，
     * 供 Activity 被回收后重建时恢复。
     * @param outState 用于写入待保存状态的 Bundle
     */
    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        /**
         * For new note without note id, we should firstly save it to
         * generate a id. If the editing note is not worth saving, there
         * is no id which is equivalent to create new note
         */
        if (!mWorkingNote.existInDatabase()) {
            saveNote();
        }
        outState.putLong(Intent.EXTRA_UID, mWorkingNote.getNoteId());
        Log.d(TAG, "Save working note id: " + mWorkingNote.getNoteId() + " onSaveInstanceState");
    }

    /**
     * 重写触摸分发：当背景色或字号选择面板正显示、且点击落在面板之外时收起面板并消费事件，
     * 实现「点外部关闭浮层」；其余情况交回父类分发。
     * @param ev 触摸事件
     * @return 已收起面板时返回 true 消费事件，否则返回父类 dispatchTouchEvent 结果
     */
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (mNoteBgColorSelector.getVisibility() == View.VISIBLE
                && !inRangeOfView(mNoteBgColorSelector, ev)) {
            mNoteBgColorSelector.setVisibility(View.GONE);
            return true;
        }

        if (mFontSizeSelector.getVisibility() == View.VISIBLE
                && !inRangeOfView(mFontSizeSelector, ev)) {
            mFontSizeSelector.setVisibility(View.GONE);
            return true;
        }
        return super.dispatchTouchEvent(ev);
    }

    /**
     * 判断触摸点是否落在指定视图的屏幕矩形范围内，供 dispatchTouchEvent 判定点击是否在面板内。
     * @param view 待判定的视图
     * @param ev   触摸事件（使用其屏幕坐标）
     * @return 点在视图内返回 true，否则 false
     */
    private boolean inRangeOfView(View view, MotionEvent ev) {
        int []location = new int[2];
        view.getLocationOnScreen(location);
        int x = location[0];
        int y = location[1];
        if (ev.getX() < x
                || ev.getX() > (x + view.getWidth())
                || ev.getY() < y
                || ev.getY() > (y + view.getHeight())) {
                    return false;
                }
        return true;
    }

    /**
     * 初始化界面控件与偏好：绑定头部 / 编辑区 / 两个选择面板的 View，为各按钮设置点击监听，
     * 读取持久化的字号并对越界值做兜底，拿到清单容器 mEditTextList。
     */
    private void initResources() {
        mHeadViewPanel = findViewById(R.id.note_title);
        mNoteHeaderHolder = new HeadViewHolder();
        mNoteHeaderHolder.tvModified = (TextView) findViewById(R.id.tv_modified_date);
        mNoteHeaderHolder.ivAlertIcon = (ImageView) findViewById(R.id.iv_alert_icon);
        mNoteHeaderHolder.tvAlertDate = (TextView) findViewById(R.id.tv_alert_date);
        mNoteHeaderHolder.ibSetBgColor = (ImageView) findViewById(R.id.btn_set_bg_color);
        mNoteHeaderHolder.ibSetBgColor.setOnClickListener(this);
        mNoteEditor = (EditText) findViewById(R.id.note_edit_view);
        mNoteEditorPanel = findViewById(R.id.sv_note_edit);
        mNoteBgColorSelector = findViewById(R.id.note_bg_color_selector);
        for (int id : sBgSelectorBtnsMap.keySet()) {
            ImageView iv = (ImageView) findViewById(id);
            iv.setOnClickListener(this);
        }

        mFontSizeSelector = findViewById(R.id.font_size_selector);
        for (int id : sFontSizeBtnsMap.keySet()) {
            View view = findViewById(id);
            view.setOnClickListener(this);
        };
        mSharedPrefs = PreferenceManager.getDefaultSharedPreferences(this);
        mFontSizeId = mSharedPrefs.getInt(PREFERENCE_FONT_SIZE, ResourceParser.BG_DEFAULT_FONT_SIZE);
        /**
         * HACKME: Fix bug of store the resource id in shared preference.
         * The id may larger than the length of resources, in this case,
         * return the {@link ResourceParser#BG_DEFAULT_FONT_SIZE}
         */
        if(mFontSizeId >= TextAppearanceResources.getResourcesSize()) {
            mFontSizeId = ResourceParser.BG_DEFAULT_FONT_SIZE;
        }
        mEditTextList = (LinearLayout) findViewById(R.id.note_edit_list);
        OverflowMenu.attach(this, findViewById(R.id.btn_overflow));
        mNoteHeaderHolder.tvWordCount = (TextView) findViewById(R.id.tv_word_count);
        // 放在最后：回调会用到上面取得的控件
        mNoteEditor.addTextChangedListener(mWordCountWatcher);
    }

    /**
     * 按屏幕上正在显示的内容刷新头部字数：清单模式累加所有条目，否则统计正文框。
     * 以控件可见性判断模式，是因为模式切换回调执行时 WorkingNote 里还是旧模式。
     */
    private void updateWordCount() {
        int count = 0;
        if (mEditTextList.getVisibility() == View.VISIBLE) {
            for (int i = 0; i < mEditTextList.getChildCount(); i++) {
                EditText edit = (EditText) mEditTextList.getChildAt(i)
                        .findViewById(R.id.et_edit_text);
                count += TextStats.countWords(edit.getText());
            }
        } else {
            count = TextStats.countWords(mNoteEditor.getText());
        }
        mNoteHeaderHolder.tvWordCount.setText(
                getResources().getQuantityString(R.plurals.word_count, count, count));
    }

    /**
     * 生命周期：离开前台时保存笔记内容，并收起可能仍显示的设置面板，避免后台残留浮层。
     */
    @Override
    protected void onPause() {
        super.onPause();
        if(saveNote()) {
            Log.d(TAG, "Note data was saved with length:" + mWorkingNote.getContent().length());
        }
        clearSettingState();
    }

    /**
     * 生命周期：销毁页面时关闭 AI 对话框并作废进行中的请求，避免窗口泄漏。
     */
    @Override
    protected void onDestroy() {
        mAiAssistant.dismiss();
        super.onDestroy();
    }

    /**
     * 向桌面小部件广播更新：按 widgetType 选中 2x / 4x 的 AppWidgetProvider，带上 widgetId
     * 发送 ACTION_APPWIDGET_UPDATE，并置 RESULT_OK 通知列表页刷新。
     */
    private void updateWidget() {
        Intent intent = new Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE);
        if (mWorkingNote.getWidgetType() == Notes.TYPE_WIDGET_2X) {
            intent.setClass(this, NoteWidgetProvider_2x.class);
        } else if (mWorkingNote.getWidgetType() == Notes.TYPE_WIDGET_4X) {
            intent.setClass(this, NoteWidgetProvider_4x.class);
        } else {
            Log.e(TAG, "Unspported widget type");
            return;
        }

        intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, new int[] {
            mWorkingNote.getWidgetId()
        });

        sendBroadcast(intent);
        setResult(RESULT_OK, intent);
    }

    /**
     * OnClickListener 回调：统一处理「打开背景色面板 / 选择某个背景色 / 选择某个字号」三类点击。
     * 字号变化会写入 SharedPreferences 并即时刷新正文（清单模式需重建各行）。
     * @param v 被点击的视图
     */
    public void onClick(View v) {
        int id = v.getId();
        if (id == R.id.btn_set_bg_color) {
            mNoteBgColorSelector.setVisibility(View.VISIBLE);
            findViewById(sBgSelectorSelectionMap.get(mWorkingNote.getBgColorId())).setVisibility(
                    View.VISIBLE);
        } else if (sBgSelectorBtnsMap.containsKey(id)) {
            findViewById(sBgSelectorSelectionMap.get(mWorkingNote.getBgColorId())).setVisibility(
                    View.GONE);
            mWorkingNote.setBgColorId(sBgSelectorBtnsMap.get(id));
            mNoteBgColorSelector.setVisibility(View.GONE);
        } else if (sFontSizeBtnsMap.containsKey(id)) {
            findViewById(sFontSelectorSelectionMap.get(mFontSizeId)).setVisibility(View.GONE);
            mFontSizeId = sFontSizeBtnsMap.get(id);
            mSharedPrefs.edit().putInt(PREFERENCE_FONT_SIZE, mFontSizeId).commit();
            findViewById(sFontSelectorSelectionMap.get(mFontSizeId)).setVisibility(View.VISIBLE);
            if (mWorkingNote.getCheckListMode() == TextNote.MODE_CHECK_LIST) {
                getWorkingText();
                switchToListMode(mWorkingNote.getContent());
            } else {
                mNoteEditor.setTextAppearance(this,
                        TextAppearanceResources.getTexAppearanceResource(mFontSizeId));
            }
            mFontSizeSelector.setVisibility(View.GONE);
        }
    }

    /**
     * 重写返回键：若背景色 / 字号面板正显示，先只收起面板而不退出页面；否则保存笔记后正常返回。
     */
    @Override
    public void onBackPressed() {
        if(clearSettingState()) {
            return;
        }

        saveNote();
        super.onBackPressed();
    }

    /**
     * 收起当前显示的设置面板（背景色或字号），作为「返回 / 打开菜单前的收尾」动作。
     * @return 确实收起了某个面板返回 true，方便调用方据此拦截返回键；无可收起时返回 false
     */
    private boolean clearSettingState() {
        if (mNoteBgColorSelector.getVisibility() == View.VISIBLE) {
            mNoteBgColorSelector.setVisibility(View.GONE);
            return true;
        } else if (mFontSizeSelector.getVisibility() == View.VISIBLE) {
            mFontSizeSelector.setVisibility(View.GONE);
            return true;
        }
        return false;
    }

    /**
     * NoteSettingChangedListener 回调：WorkingNote 背景色变化后，高亮对应色块并刷新标题栏与正文背景。
     */
    public void onBackgroundColorChanged() {
        findViewById(sBgSelectorSelectionMap.get(mWorkingNote.getBgColorId())).setVisibility(
                View.VISIBLE);
        mNoteEditorPanel.setBackgroundResource(mWorkingNote.getBgColorResId());
        mHeadViewPanel.setBackgroundResource(mWorkingNote.getTitleBgResId());
    }

    /**
     * 生命周期：每次弹出选项菜单前按当前笔记状态重建菜单（「⋮」按钮也经由本方法）。来电记录笔记用专用菜单；
     * 依据清单模式切换「转为清单 / 转为普通」标题；依据是否已有提醒决定显示「设置提醒」还是
     * 「删除提醒」。
     * @param menu 系统传入、待填充的选项菜单
     * @return 固定返回 true 表示菜单已准备好
     */
    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        if (isFinishing()) {
            return true;
        }
        clearSettingState();
        menu.clear();
        if (mWorkingNote.getFolderId() == Notes.ID_CALL_RECORD_FOLDER) {
            getMenuInflater().inflate(R.menu.call_note_edit, menu);
        } else {
            getMenuInflater().inflate(R.menu.note_edit, menu);
        }
        if (mWorkingNote.getCheckListMode() == TextNote.MODE_CHECK_LIST) {
            menu.findItem(R.id.menu_list_mode).setTitle(R.string.menu_normal_mode);
        } else {
            menu.findItem(R.id.menu_list_mode).setTitle(R.string.menu_list_mode);
        }
        if (mWorkingNote.hasClockAlert()) {
            menu.findItem(R.id.menu_alert).setVisible(false);
        } else {
            menu.findItem(R.id.menu_delete_remind).setVisible(false);
        }
        return true;
    }

    /**
     * 生命周期：处理选项菜单点击，分发到新建、删除、字号、清单模式、AI 助手、分享、发送到桌面、
     * 设置 / 删除提醒等动作；删除操作先弹确认框。
     * @param item 被点击的菜单项
     * @return 固定返回 true 表示事件已消费
     */
    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        // 新增的菜单项用 if 判断：新版构建工具里资源 ID 不再是编译期常量，不宜写进 case
        if (item.getItemId() == R.id.menu_ai_assistant) {
            mAiAssistant.showActionMenu();
            return true;
        }
        switch (item.getItemId()) {
            case R.id.menu_new_note:
                createNewNote();
                break;
            case R.id.menu_delete:
                AlertDialog.Builder builder = new AlertDialog.Builder(this);
                builder.setTitle(getString(R.string.alert_title_delete));
                builder.setIcon(android.R.drawable.ic_dialog_alert);
                builder.setMessage(getString(R.string.alert_message_delete_note));
                builder.setPositiveButton(android.R.string.ok,
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface dialog, int which) {
                                deleteCurrentNote();
                                finish();
                            }
                        });
                builder.setNegativeButton(android.R.string.cancel, null);
                builder.show();
                break;
            case R.id.menu_font_size:
                mFontSizeSelector.setVisibility(View.VISIBLE);
                findViewById(sFontSelectorSelectionMap.get(mFontSizeId)).setVisibility(View.VISIBLE);
                break;
            case R.id.menu_list_mode:
                mWorkingNote.setCheckListMode(mWorkingNote.getCheckListMode() == 0 ?
                        TextNote.MODE_CHECK_LIST : 0);
                break;
            case R.id.menu_share:
                getWorkingText();
                sendTo(this, mWorkingNote.getContent());
                break;
            case R.id.menu_send_to_desktop:
                sendToDesktop();
                break;
            case R.id.menu_alert:
                setReminder();
                break;
            case R.id.menu_delete_remind:
                mWorkingNote.setAlertDate(0, false);
                break;
            default:
                break;
        }
        return true;
    }

    /**
     * 弹出日期时间选择对话框，用户确定后把选中的时间设为本笔记的提醒（闹钟）时间。
     */
    private void setReminder() {
        DateTimePickerDialog d = new DateTimePickerDialog(this, System.currentTimeMillis());
        d.setOnDateTimeSetListener(new OnDateTimeSetListener() {
            public void OnDateTimeSet(AlertDialog dialog, long date) {
                mWorkingNote.setAlertDate(date	, true);
            }
        });
        d.show();
    }

    /**
     * Share note to apps that support {@link Intent#ACTION_SEND} action
     * and {@text/plain} type
     */
    /**
     * 以 ACTION_SEND + text/plain 把笔记正文分享给其他应用（ chooser 由系统处理）。
     * @param context 用于启动 Activity 的上下文
     * @param info    要分享的笔记文本
     */
    private void sendTo(Context context, String info) {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.putExtra(Intent.EXTRA_TEXT, info);
        intent.setType("text/plain");
        context.startActivity(intent);
    }

    /**
     * 「新建笔记」菜单动作：先保存当前笔记，再结束本页并以 ACTION_INSERT_OR_EDIT 启动一个全新的
     * NoteEditActivity（沿用当前文件夹），避免在同一个实例里叠加编辑状态。
     */
    private void createNewNote() {
        // Firstly, save current editing notes
        saveNote();

        // For safety, start a new NoteEditActivity
        finish();
        Intent intent = new Intent(this, NoteEditActivity.class);
        intent.setAction(Intent.ACTION_INSERT_OR_EDIT);
        intent.putExtra(Notes.INTENT_EXTRA_FOLDER_ID, mWorkingNote.getFolderId());
        startActivity(intent);
    }

    /**
     * 删除当前笔记：移入回收站（本地可找回，已登录同步账号时据此删除云端），
     * 最后把 WorkingNote 标记为已删除，避免 onPause 再次把它保存回来。
     */
    private void deleteCurrentNote() {
        // 先把界面上未保存的改动落库，从回收站恢复时拿到的才是删除前看到的内容
        saveNote();
        if (mWorkingNote.existInDatabase() && !TrashManager.moveToTrash(getContentResolver(),
                Collections.singleton(mWorkingNote.getNoteId()))) {
            Log.e(TAG, "Move note to trash folder error");
        }
        mWorkingNote.markDeleted(true);
    }

    /**
     * NoteSettingChangedListener 回调：设置 / 取消提醒。先保证笔记已落库拿到 id，
     * 再经 {@link AlarmScheduler} 按笔记 id 注册或取消闹钟；空笔记则提示无法设置。
     * @param date 提醒的时间戳（毫秒）；取消时无意义
     * @param set  true 表示设置闹钟，false 表示取消
     */
    public void onClockAlertChanged(long date, boolean set) {
        /**
         * User could set clock to an unsaved note, so before setting the
         * alert clock, we should save the note first
         */
        if (!mWorkingNote.existInDatabase()) {
            saveNote();
        }
        // 实体菜单键用的是系统缓存的菜单，「提醒我 / 删除提醒」要跟着重建
        invalidateOptionsMenu();
        if (mWorkingNote.getNoteId() > 0) {
            showAlertHeader();
            if(!set) {
                AlarmScheduler.cancel(this, mWorkingNote.getNoteId());
            } else {
                AlarmScheduler.schedule(this, mWorkingNote.getNoteId(), date);
            }
        } else {
            /**
             * There is the condition that user has input nothing (the note is
             * not worthy saving), we have no note id, remind the user that he
             * should input something
             */
            Log.e(TAG, "Clock alert setting error");
            showToast(R.string.error_note_empty_for_clock);
        }
    }

    /**
     * NoteSettingChangedListener 回调：笔记绑定的桌面小部件内容变化时刷新对应小部件。
     */
    public void onWidgetChanged() {
        updateWidget();
    }

    /**
     * OnTextViewChangeListener 回调：删除清单中的第 index 行，并把该行剩余文本并入相邻行，
     * 同时把后续各行下标前移一位；仅剩一行时不删除，保证清单至少有一行可输入。
     * @param index 被删除行的下标
     * @param text  被删除行剩余的文本，合并到目标行末尾
     */
    public void onEditTextDelete(int index, String text) {
        int childCount = mEditTextList.getChildCount();
        if (childCount == 1) {
            return;
        }

        for (int i = index + 1; i < childCount; i++) {
            ((NoteEditText) mEditTextList.getChildAt(i).findViewById(R.id.et_edit_text))
                    .setIndex(i - 1);
        }

        mEditTextList.removeViewAt(index);
        NoteEditText edit = null;
        if(index == 0) {
            edit = (NoteEditText) mEditTextList.getChildAt(0).findViewById(
                    R.id.et_edit_text);
        } else {
            edit = (NoteEditText) mEditTextList.getChildAt(index - 1).findViewById(
                    R.id.et_edit_text);
        }
        int length = edit.length();
        edit.append(text);
        edit.requestFocus();
        edit.setSelection(length);
        updateWordCount();
    }

    /**
     * OnTextViewChangeListener 回调：在第 index 处插入一个以 text 为内容的新清单行，聚焦并把
     * 光标置于行首，再把之后各行下标重新编号，保证回调中的下标始终与 mEditTextList 一致。
     * @param index 新行的插入位置
     * @param text  新行的初始文本
     */
    public void onEditTextEnter(int index, String text) {
        /**
         * Should not happen, check for debug
         */
        if(index > mEditTextList.getChildCount()) {
            Log.e(TAG, "Index out of mEditTextList boundrary, should not happen");
        }

        View view = getListItem(text, index);
        mEditTextList.addView(view, index);
        NoteEditText edit = (NoteEditText) view.findViewById(R.id.et_edit_text);
        edit.requestFocus();
        edit.setSelection(0);
        for (int i = index + 1; i < mEditTextList.getChildCount(); i++) {
            ((NoteEditText) mEditTextList.getChildAt(i).findViewById(R.id.et_edit_text))
                    .setIndex(i);
        }
        // 新行是在设好文字之后才加进容器的，需要在这里补算一次
        updateWordCount();
    }

    /**
     * 切换到清单模式：把当前正文按换行拆成若干行，每行生成一个清单项，末尾追加一个空行并聚焦，
     * 隐藏普通编辑器、显示清单容器。
     * @param text 用于拆分成清单项的原始正文
     */
    private void switchToListMode(String text) {
        mEditTextList.removeAllViews();
        String[] items = text.split("\n");
        int index = 0;
        for (String item : items) {
            if(!TextUtils.isEmpty(item)) {
                mEditTextList.addView(getListItem(item, index));
                index++;
            }
        }
        mEditTextList.addView(getListItem("", index));
        mEditTextList.getChildAt(index).findViewById(R.id.et_edit_text).requestFocus();

        mNoteEditor.setVisibility(View.GONE);
        mEditTextList.setVisibility(View.VISIBLE);
        updateWordCount();
    }

    /**
     * 构造带搜索高亮的 Spannable：把 userQuery 按字面文字在正文中逐次匹配，给每个命中区间加背景色
     * （SPAN_INCLUSIVE_EXCLUSIVE）。fullText 为 null 时用空串兜底。
     * @param fullText   原始正文，可能为 null
     * @param userQuery  搜索关键字；为空则不加高亮
     * @return 叠加了高亮 span 的可显示文本
     */
    private Spannable getHighlightQueryResult(String fullText, String userQuery) {
        SpannableString spannable = new SpannableString(fullText == null ? "" : fullText);
        if (!TextUtils.isEmpty(userQuery)) {
            // 搜索词是用户随手输入的文字，必须转义，否则 ( [ * 会让编译抛异常，. 会匹配全文
            mPattern = Pattern.compile(Pattern.quote(userQuery));
            Matcher m = mPattern.matcher(spannable);
            while (m.find()) {
                spannable.setSpan(
                        new BackgroundColorSpan(this.getResources().getColor(
                                R.color.user_query_highlight)), m.start(), m.end(),
                        Spannable.SPAN_INCLUSIVE_EXCLUSIVE);
            }
        }
        return spannable;
    }

    /**
     * 生成一个清单行视图：加载布局、设置字号与勾选框监听；若文本以 TAG_CHECKED / TAG_UNCHECKED
     * 开头则还原对应勾选状态与删除线并去掉前缀；最后注入监听者、下标与高亮文本。
     * @param item  该行的文本（可能带勾选标记前缀）
     * @param index 该行在清单中的下标
     * @return 组装好的清单行 View
     */
    private View getListItem(String item, int index) {
        View view = LayoutInflater.from(this).inflate(R.layout.note_edit_list_item, null);
        final NoteEditText edit = (NoteEditText) view.findViewById(R.id.et_edit_text);
        edit.setTextAppearance(this, TextAppearanceResources.getTexAppearanceResource(mFontSizeId));
        CheckBox cb = ((CheckBox) view.findViewById(R.id.cb_edit_item));
        cb.setOnCheckedChangeListener(new OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isChecked) {
                    edit.setPaintFlags(edit.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
                } else {
                    edit.setPaintFlags(Paint.ANTI_ALIAS_FLAG | Paint.DEV_KERN_TEXT_FLAG);
                }
            }
        });

        if (item.startsWith(TAG_CHECKED)) {
            cb.setChecked(true);
            edit.setPaintFlags(edit.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            item = item.substring(TAG_CHECKED.length(), item.length()).trim();
        } else if (item.startsWith(TAG_UNCHECKED)) {
            cb.setChecked(false);
            edit.setPaintFlags(Paint.ANTI_ALIAS_FLAG | Paint.DEV_KERN_TEXT_FLAG);
            item = item.substring(TAG_UNCHECKED.length(), item.length()).trim();
        }

        edit.setOnTextViewChangeListener(this);
        edit.setIndex(index);
        edit.setText(getHighlightQueryResult(item, mUserQuery));
        edit.addTextChangedListener(mWordCountWatcher);
        return view;
    }

    /**
     * OnTextViewChangeListener 回调：根据某行是否有文本，显示或隐藏该行的勾选框。
     * @param index   发生变化的清单行下标
     * @param hasText true 显示勾选框，false 隐藏
     */
    public void onTextChange(int index, boolean hasText) {
        if (index >= mEditTextList.getChildCount()) {
            Log.e(TAG, "Wrong index, should not happen");
            return;
        }
        if(hasText) {
            mEditTextList.getChildAt(index).findViewById(R.id.cb_edit_item).setVisibility(View.VISIBLE);
        } else {
            mEditTextList.getChildAt(index).findViewById(R.id.cb_edit_item).setVisibility(View.GONE);
        }
    }

    /**
     * NoteSettingChangedListener 回调：在普通 / 清单模式间切换界面。转为清单时按当前编辑器文本
     * 拆行；转回普通时把各行拼回正文，并在没有任何勾选项时去掉未勾选标记前缀，避免正文残留符号。
     * @param oldMode 切换前的模式
     * @param newMode 切换后的模式（TextNote.MODE_CHECK_LIST 或 0）
     */
    public void onCheckListModeChanged(int oldMode, int newMode) {
        // 重建缓存的菜单以切换「进入 / 退出清单模式」；重建是延后执行的，那时模式已经更新
        invalidateOptionsMenu();
        if (newMode == TextNote.MODE_CHECK_LIST) {
            switchToListMode(mNoteEditor.getText().toString());
        } else {
            if (!getWorkingText()) {
                mWorkingNote.setWorkingText(mWorkingNote.getContent().replace(TAG_UNCHECKED + " ",
                        ""));
            }
            mNoteEditor.setText(getHighlightQueryResult(mWorkingNote.getContent(), mUserQuery));
            mEditTextList.setVisibility(View.GONE);
            mNoteEditor.setVisibility(View.VISIBLE);
            updateWordCount();
        }
    }

    /**
     * 把界面上当前输入收集回 WorkingNote：清单模式下逐行按勾选状态加 TAG_CHECKED /
     * TAG_UNCHECKED 前缀拼成正文；普通模式下直接取编辑器文本。
     * @return 清单模式下是否存在至少一个已勾选项（供调用方决定是否保留勾选标记）
     */
    private boolean getWorkingText() {
        boolean hasChecked = false;
        if (mWorkingNote.getCheckListMode() == TextNote.MODE_CHECK_LIST) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < mEditTextList.getChildCount(); i++) {
                View view = mEditTextList.getChildAt(i);
                NoteEditText edit = (NoteEditText) view.findViewById(R.id.et_edit_text);
                if (!TextUtils.isEmpty(edit.getText())) {
                    if (((CheckBox) view.findViewById(R.id.cb_edit_item)).isChecked()) {
                        sb.append(TAG_CHECKED).append(" ").append(edit.getText()).append("\n");
                        hasChecked = true;
                    } else {
                        sb.append(TAG_UNCHECKED).append(" ").append(edit.getText()).append("\n");
                    }
                }
            }
            mWorkingNote.setWorkingText(sb.toString());
        } else {
            mWorkingNote.setWorkingText(mNoteEditor.getText().toString());
        }
        return hasChecked;
    }

    /**
     * 保存笔记：先把界面文本收集进 WorkingNote 再落库；保存成功置 RESULT_OK，让列表页在返回时
     * 刷新（区分「打开已有笔记」与「新建笔记」两种返回场景）。
     * @return WorkingNote.saveNote 的结果，true 表示确实写入了数据库
     */
    private boolean saveNote() {
        getWorkingText();
        boolean saved = mWorkingNote.saveNote();
        if (saved) {
            /**
             * There are two modes from List view to edit view, open one note,
             * create/edit a node. Opening node requires to the original
             * position in the list when back from edit view, while creating a
             * new node requires to the top of the list. This code
             * {@link #RESULT_OK} is used to identify the create/edit state
             */
            setResult(RESULT_OK);
        }
        return saved;
    }

    /**
     * 把当前笔记以快捷方式发送到桌面：先确保笔记已落库拿到 id，再构造 INSTALL_SHORTCUT 广播
     * （内含打开该笔记的 Intent、标题、图标）；空笔记无法生成 id，则提示用户先输入内容。
     */
    private void sendToDesktop() {
        /**
         * Before send message to home, we should make sure that current
         * editing note is exists in databases. So, for new note, firstly
         * save it
         */
        if (!mWorkingNote.existInDatabase()) {
            saveNote();
        }

        if (mWorkingNote.getNoteId() > 0) {
            Intent sender = new Intent();
            Intent shortcutIntent = new Intent(this, NoteEditActivity.class);
            shortcutIntent.setAction(Intent.ACTION_VIEW);
            shortcutIntent.putExtra(Intent.EXTRA_UID, mWorkingNote.getNoteId());
            sender.putExtra(Intent.EXTRA_SHORTCUT_INTENT, shortcutIntent);
            sender.putExtra(Intent.EXTRA_SHORTCUT_NAME,
                    makeShortcutIconTitle(mWorkingNote.getContent()));
            sender.putExtra(Intent.EXTRA_SHORTCUT_ICON_RESOURCE,
                    Intent.ShortcutIconResource.fromContext(this, R.drawable.icon_app));
            sender.putExtra("duplicate", true);
            sender.setAction("com.android.launcher.action.INSTALL_SHORTCUT");
            showToast(R.string.info_note_enter_desktop);
            sendBroadcast(sender);
        } else {
            /**
             * There is the condition that user has input nothing (the note is
             * not worthy saving), we have no note id, remind the user that he
             * should input something
             */
            Log.e(TAG, "Send to desktop error");
            showToast(R.string.error_note_empty_for_send_to_desktop);
        }
    }

    /**
     * 生成桌面快捷方式标题：去掉清单勾选标记，并截到 SHORTCUT_ICON_TITLE_MAX_LEN 个字符以内。
     * @param content 笔记正文
     * @return 适合作为快捷方式名称的短标题
     */
    private String makeShortcutIconTitle(String content) {
        content = content.replace(TAG_CHECKED, "");
        content = content.replace(TAG_UNCHECKED, "");
        return content.length() > SHORTCUT_ICON_TITLE_MAX_LEN ? content.substring(0,
                SHORTCUT_ICON_TITLE_MAX_LEN) : content;
    }

    /**
     * 显示一个短时 Toast 的便捷重载。
     * @param resId 提示文本的字符串资源 id
     */
    private void showToast(int resId) {
        showToast(resId, Toast.LENGTH_SHORT);
    }

    /**
     * 显示指定时长的 Toast。
     * @param resId    提示文本的字符串资源 id
     * @param duration 显示时长（Toast.LENGTH_SHORT / LENGTH_LONG）
     */
    private void showToast(int resId, int duration) {
        Toast.makeText(this, resId, duration).show();
    }
}
