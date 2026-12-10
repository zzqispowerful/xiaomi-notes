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

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.appwidget.AppWidgetManager;
import android.content.AsyncQueryHandler;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.os.AsyncTask;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Log;
import android.view.ActionMode;
import android.view.ContextMenu;
import android.view.ContextMenu.ContextMenuInfo;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MenuItem.OnMenuItemClickListener;
import android.view.MotionEvent;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.View.OnCreateContextMenuListener;
import android.view.View.OnTouchListener;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.AdapterView.OnItemClickListener;
import android.widget.AdapterView.OnItemLongClickListener;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import net.micode.notes.R;
import net.micode.notes.data.Notes;
import net.micode.notes.data.Notes.NoteColumns;
import net.micode.notes.gtask.remote.GTaskSyncService;
import net.micode.notes.model.WorkingNote;
import net.micode.notes.tool.BackupUtils;
import net.micode.notes.tool.DataUtils;
import net.micode.notes.tool.NoteSortOrder;
import net.micode.notes.tool.ResourceParser;
import net.micode.notes.tool.TrashManager;
import net.micode.notes.ui.NotesListAdapter.AppWidgetAttribute;
import net.micode.notes.widget.NoteWidgetProvider_2x;
import net.micode.notes.widget.NoteWidgetProvider_4x;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.Collections;
import java.util.HashSet;

/**
 * 便签应用的主界面：便签与文件夹列表页，也是桌面图标启动的入口 Activity。
 * <p>
 * 职责：
 * <ul>
 *   <li>展示根目录、某个子文件夹或通话记录文件夹下的条目，并在三者之间切换；</li>
 *   <li>新建便签、打开便签进入编辑界面；</li>
 *   <li>长按便签进入多选模式，批量删除（移入回收站）或移动；</li>
 *   <li>新建、重命名、删除文件夹；</li>
 *   <li>从选项菜单（右上角「⋮」或实体菜单键）切换排序方式、发起 Google Task 同步、导出文本、
 *       搜索、打开回收站和设置。</li>
 * </ul>
 * 主要协作类：
 * <ul>
 *   <li>{@link NotesListAdapter} / {@link NotesListItem} / {@link NoteItemData}：列表的数据绑定、
 *       条目视图和数据模型；</li>
 *   <li>{@link NoteEditActivity}：便签编辑界面；{@link NotesPreferenceActivity}：设置界面；</li>
 *   <li>{@link DataUtils}：批量移动等数据库操作；{@link BackupUtils}：导出文本；</li>
 *   <li>{@link TrashManager}：删除时移入回收站；{@link TrashActivity}：回收站界面；</li>
 *   <li>{@link GTaskSyncService}：后台同步服务；</li>
 *   <li>{@link OverflowMenu}：「⋮」按钮；{@link NoteSortOrder}：列表排序方式；</li>
 *   <li>{@link NoteWidgetProvider_2x} / {@link NoteWidgetProvider_4x}：便签被删除后需要刷新的
 *       桌面小部件。</li>
 * </ul>
 * 在整个应用中位于 UI 层，数据经 ContentResolver 访问便签的 ContentProvider。
 */
public class NotesListActivity extends Activity implements OnClickListener, OnItemLongClickListener {
    /** 异步查询标识：查询当前文件夹下要显示的条目 */
    private static final int FOLDER_NOTE_LIST_QUERY_TOKEN = 0;

    /** 异步查询标识：查询「移动到文件夹」对话框中的候选目标文件夹 */
    private static final int FOLDER_LIST_QUERY_TOKEN      = 1;

    /** 文件夹长按上下文菜单项 ID：删除 */
    private static final int MENU_FOLDER_DELETE = 0;

    /** 文件夹长按上下文菜单项 ID：查看（进入文件夹） */
    private static final int MENU_FOLDER_VIEW = 1;

    /** 文件夹长按上下文菜单项 ID：重命名 */
    private static final int MENU_FOLDER_CHANGE_NAME = 2;

    /** SharedPreferences 键：是否已经写入过首次使用的介绍便签 */
    private static final String PREFERENCE_ADD_INTRODUCTION = "net.micode.notes.introduction";

    /** SharedPreferences 键：用户选择的便签排序方式 */
    private static final String PREFERENCE_SORT_ORDER = "pref_note_sort_order";

    /**
     * 列表当前所处的浏览位置，决定返回键行为、选项菜单内容和条目点击处理。
     * <ul>
     *   <li>NOTE_LIST：根目录；</li>
     *   <li>SUB_FOLDER：某个用户文件夹内部；</li>
     *   <li>CALL_RECORD_FOLDER：系统的通话记录文件夹内部（不提供「新建便签」按钮）。</li>
     * </ul>
     */
    private enum ListEditState {
        NOTE_LIST, SUB_FOLDER, CALL_RECORD_FOLDER
    };

    /** 当前浏览位置 */
    private ListEditState mState;

    /** 在后台线程执行 ContentProvider 查询、在主线程回调结果的处理器 */
    private BackgroundQueryHandler mBackgroundQueryHandler;

    /** 便签列表适配器，同时保存多选状态 */
    private NotesListAdapter mNotesListAdapter;

    /** 便签列表控件 */
    private ListView mNotesListView;

    /** 列表上方悬浮的「新建便签」按钮 */
    private Button mAddNewNote;

    /** 当前这一组触摸事件是否正从「新建便签」按钮转发给列表 */
    private boolean mDispatch;

    /** 开始转发时手指按下点的 Y 坐标（相对按钮），用于计算滑动偏移 */
    private int mOriginY;

    /** 转发给列表的事件所使用的 Y 坐标，随手指移动累加 */
    private int mDispatchY;

    /** 顶部的「⋮」菜单按钮 */
    private View mOverflowButton;

    /** 进入文件夹后显示文件夹名称的标题栏 */
    private TextView mTitleBar;

    /** 当前显示内容所属的文件夹 ID */
    private long mCurrentFolderId;

    /** 访问便签数据的内容解析器 */
    private ContentResolver mContentResolver;

    /** 多选模式（ActionMode）的回调对象 */
    private ModeCallback mModeCallBack;

    /** 日志标签 */
    private static final String TAG = "NotesListActivity";

    /** 列表滚动速率常量；本类中没有使用 */
    public static final int NOTES_LISTVIEW_SCROLL_RATE = 30;

    /** 最近一次长按的列表项数据，供多选模式和文件夹上下文菜单使用 */
    private NoteItemData mFocusNoteDataItem;

    /** 子文件夹的查询条件：父文件夹 ID 等于指定值 */
    private static final String NORMAL_SELECTION = NoteColumns.PARENT_ID + "=?";

    /**
     * 根目录的查询条件，是两部分的并集：
     * 根目录下所有非系统类型的条目（便签和用户文件夹）；
     * 以及通话记录文件夹本身，但仅当它里面至少有一条记录时才显示。
     */
    private static final String ROOT_FOLDER_SELECTION = "(" + NoteColumns.TYPE + "<>"
            + Notes.TYPE_SYSTEM + " AND " + NoteColumns.PARENT_ID + "=?)" + " OR ("
            + NoteColumns.ID + "=" + Notes.ID_CALL_RECORD_FOLDER + " AND "
            + NoteColumns.NOTES_COUNT + ">0)";

    /** startActivityForResult 请求码：打开已有便签 */
    private final static int REQUEST_CODE_OPEN_NODE = 102;
    /** startActivityForResult 请求码：新建便签 */
    private final static int REQUEST_CODE_NEW_NODE  = 103;

    /**
     * 创建界面：加载布局、初始化控件，并在首次使用时写入介绍便签。
     * 列表数据不在这里查询，而是放在 {@link #onStart()} 中。
     *
     * @param savedInstanceState 系统保存的状态；本类没有从中恢复任何内容
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.note_list);
        initResources();
        // 启动时就建好提醒通知渠道，Android 13+ 会借此在前台向用户请求通知权限
        AlarmNotification.createChannel(this);

        /**
         * Insert an introduction when user firstly use this application
         */
        setAppInfoFromRawRes();
    }

    /**
     * 处理从便签编辑界面返回的结果。
     *
     * @param requestCode 发起时使用的请求码
     * @param resultCode  被启动界面返回的结果码
     * @param data        返回的数据（本方法未使用）
     */
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        // 打开或新建便签成功返回时先清空旧游标，新数据由 onStart 发起的异步查询重新填入
        if (resultCode == RESULT_OK
                && (requestCode == REQUEST_CODE_OPEN_NODE || requestCode == REQUEST_CODE_NEW_NODE)) {
            mNotesListAdapter.changeCursor(null);
        } else {
            super.onActivityResult(requestCode, resultCode, data);
        }
    }

    /**
     * 首次使用应用时，把 res/raw/introduction 中的说明文字保存成一条便签放到根目录。
     * <p>
     * 用 SharedPreferences 中的标志位保证只写一次；读取或保存失败时不置标志，下次启动会重试。
     */
    private void setAppInfoFromRawRes() {
        SharedPreferences sp = PreferenceManager.getDefaultSharedPreferences(this);
        // 标志不存在说明还没写过介绍便签
        if (!sp.getBoolean(PREFERENCE_ADD_INTRODUCTION, false)) {
            StringBuilder sb = new StringBuilder();
            InputStream in = null;
            try {
                 in = getResources().openRawResource(R.raw.introduction);
                if (in != null) {
                    InputStreamReader isr = new InputStreamReader(in);
                    BufferedReader br = new BufferedReader(isr);
                    char [] buf = new char[1024];
                    int len = 0;
                    // 按 1024 个字符一块读完整个文件
                    while ((len = br.read(buf)) > 0) {
                        sb.append(buf, 0, len);
                    }
                } else {
                    Log.e(TAG, "Read introduction file error");
                    return;
                }
            } catch (IOException e) {
                e.printStackTrace();
                return;
            } finally {
                if(in != null) {
                    try {
                        in.close();
                    } catch (IOException e) {
                        // TODO Auto-generated catch block
                        e.printStackTrace();
                    }
                }
            }

            // 在根目录建一条红色背景、不绑定任何桌面小部件的便签
            WorkingNote note = WorkingNote.createEmptyNote(this, Notes.ID_ROOT_FOLDER,
                    AppWidgetManager.INVALID_APPWIDGET_ID, Notes.TYPE_WIDGET_INVALIDE,
                    ResourceParser.RED);
            note.setWorkingText(sb.toString());
            if (note.saveNote()) {
                sp.edit().putBoolean(PREFERENCE_ADD_INTRODUCTION, true).commit();
            } else {
                Log.e(TAG, "Save introduction note error");
                return;
            }
        }
    }

    /**
     * 界面每次变为可见时重新查询当前文件夹，使列表反映编辑界面等处所做的修改。
     */
    @Override
    protected void onStart() {
        super.onStart();
        startAsyncNotesListQuery();
    }

    /**
     * 查找控件、创建适配器与各类监听器，并把界面状态置为根目录。
     */
    private void initResources() {
        mContentResolver = this.getContentResolver();
        mBackgroundQueryHandler = new BackgroundQueryHandler(this.getContentResolver());
        mCurrentFolderId = Notes.ID_ROOT_FOLDER;
        mNotesListView = (ListView) findViewById(R.id.notes_list);
        // 列表尾部加一个不可点击、不可选中的占位视图；addFooterView 必须在 setAdapter 之前调用
        mNotesListView.addFooterView(LayoutInflater.from(this).inflate(R.layout.note_list_footer, null),
                null, false);
        mNotesListView.setOnItemClickListener(new OnListItemClickListener());
        mNotesListView.setOnItemLongClickListener(this);
        mNotesListAdapter = new NotesListAdapter(this);
        mNotesListView.setAdapter(mNotesListAdapter);
        mAddNewNote = (Button) findViewById(R.id.btn_new_note);
        mAddNewNote.setOnClickListener(this);
        mAddNewNote.setOnTouchListener(new NewNoteOnTouchListener());
        mDispatch = false;
        mDispatchY = 0;
        mOriginY = 0;
        mTitleBar = (TextView) findViewById(R.id.tv_title_bar);
        mOverflowButton = findViewById(R.id.btn_overflow);
        OverflowMenu.attach(this, mOverflowButton);
        mState = ListEditState.NOTE_LIST;
        mModeCallBack = new ModeCallback();
    }

    /**
     * 多选模式的回调：长按便签后启动 ActionMode，提供删除、移动和全选操作。
     * <p>
     * 虽然实现了 {@link ListView.MultiChoiceModeListener}，但本类是通过
     * {@code startActionMode} 手动启动的，条目勾选变化也由点击和长按处理代码主动调用
     * {@link #onItemCheckedStateChanged}。选中状态保存在 {@link NotesListAdapter} 中。
     */
    private class ModeCallback implements ListView.MultiChoiceModeListener, OnMenuItemClickListener {
        /** 顶部显示「已选 N 项」并包含全选项的下拉菜单 */
        private DropdownMenu mDropDownMenu;
        /** 当前的 ActionMode，保存下来以便操作完成后主动结束 */
        private ActionMode mActionMode;
        /** 「移动」菜单项 */
        private MenuItem mMoveMenu;
        /** 多选期间插到列表顶部一行里的「已选 N 项」栏 */
        private View mSelectionBar;

        /**
         * 进入多选模式时构建菜单和自定义顶栏，并切换列表到可勾选状态。
         *
         * @param mode 新建的 ActionMode
         * @param menu 待填充的菜单
         * @return 恒为 true，表示允许进入该模式
         */
        public boolean onCreateActionMode(ActionMode mode, Menu menu) {
            getMenuInflater().inflate(R.menu.note_list_options, menu);
            menu.findItem(R.id.delete).setOnMenuItemClickListener(this);
            mMoveMenu = menu.findItem(R.id.move);
            // 通话记录不允许移动；没有任何用户文件夹时也无处可移，两种情况都隐藏「移动」
            if (mFocusNoteDataItem.getParentId() == Notes.ID_CALL_RECORD_FOLDER
                    || DataUtils.getUserFolderCount(mContentResolver) == 0) {
                mMoveMenu.setVisible(false);
            } else {
                mMoveMenu.setVisible(true);
                mMoveMenu.setOnMenuItemClickListener(this);
            }
            mActionMode = mode;
            // 多选期间：列表项显示勾选框、禁用再次长按、隐藏「新建便签」按钮
            mNotesListAdapter.setChoiceMode(true);
            mNotesListView.setLongClickable(false);
            mAddNewNote.setVisibility(View.GONE);
            showSelectionBar();
            setSplitBarVisibility(View.VISIBLE);
            return true;
        }

        /**
         * 在列表顶部一行里用「已选 N 项」下拉按钮替换「⋮」。
         * <p>
         * 主题把 ActionBar 整个设为不可见，ActionMode 自带的顶栏随之不显示，
         * 放在顶栏里的「全选」会点不到，所以改放到页面自己的布局里。
         */
        private void showSelectionBar() {
            mOverflowButton.setVisibility(View.GONE);
            ViewGroup header = (ViewGroup) findViewById(R.id.list_header);
            mSelectionBar = getLayoutInflater().inflate(R.layout.note_list_dropdown_menu,
                    header, false);
            // 高度与「⋮」一致，避免列表在长按瞬间上下跳动
            header.addView(mSelectionBar, ViewGroup.LayoutParams.WRAP_CONTENT,
                    getResources().getDimensionPixelSize(R.dimen.overflow_button_size));
            mDropDownMenu = new DropdownMenu(NotesListActivity.this,
                    (Button) mSelectionBar.findViewById(R.id.selection_menu),
                    R.menu.note_list_dropdown);
            mDropDownMenu.setOnDropdownMenuItemClickListener(new PopupMenu.OnMenuItemClickListener(){
                /**
                 * 下拉菜单只有「全选」一项：未全选时全选，已全选时全部取消。
                 *
                 * @param item 被点击的菜单项
                 * @return 恒为 true，表示事件已处理
                 */
                public boolean onMenuItemClick(MenuItem item) {
                    mNotesListAdapter.selectAll(!mNotesListAdapter.isAllSelected());
                    updateMenu();
                    return true;
                }

            });
        }

        /**
         * 按当前选中情况刷新顶栏：更新「已选 N 项」标题，以及全选项的文字和勾选状态。
         */
        private void updateMenu() {
            int selectedCount = mNotesListAdapter.getSelectedCount();
            // Update dropdown menu
            String format = getResources().getString(R.string.menu_select_title, selectedCount);
            mDropDownMenu.setTitle(format);
            MenuItem item = mDropDownMenu.findItem(R.id.action_select_all);
            if (item != null) {
                if (mNotesListAdapter.isAllSelected()) {
                    item.setChecked(true);
                    item.setTitle(R.string.menu_deselect_all);
                } else {
                    item.setChecked(false);
                    item.setTitle(R.string.menu_select_all);
                }
            }
        }

        /**
         * 菜单无需在显示前做调整。
         *
         * @param mode 当前 ActionMode
         * @param menu 当前菜单
         * @return 恒为 false，表示菜单没有变化
         */
        public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
            // TODO Auto-generated method stub
            return false;
        }

        /**
         * 不在这里处理菜单点击；各菜单项已单独设置监听器 {@link #onMenuItemClick}。
         *
         * @param mode 当前 ActionMode
         * @param item 被点击的菜单项
         * @return 恒为 false
         */
        public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
            // TODO Auto-generated method stub
            return false;
        }

        /**
         * 退出多选模式时清空选中记录，恢复长按、「新建便签」和「⋮」按钮。
         *
         * @param mode 即将销毁的 ActionMode
         */
        public void onDestroyActionMode(ActionMode mode) {
            mNotesListAdapter.setChoiceMode(false);
            mNotesListView.setLongClickable(true);
            mAddNewNote.setVisibility(View.VISIBLE);
            ((ViewGroup) findViewById(R.id.list_header)).removeView(mSelectionBar);
            mOverflowButton.setVisibility(View.VISIBLE);
            setSplitBarVisibility(View.GONE);
        }

        /**
         * 显示或收起「移动」「删除」所在的底部操作栏。
         * <p>
         * 主题把 ActionBar 设为不可见，退出多选后系统不会自己收起这条栏。
         *
         * @param visibility {@link View#VISIBLE} 或 {@link View#GONE}
         */
        @SuppressLint("DiscouragedApi") // 系统没有公开该视图的 ID 常量，只能按资源名查找
        private void setSplitBarVisibility(int visibility) {
            int id = getResources().getIdentifier("split_action_bar", "id", "android");
            View bar = getWindow().getDecorView().findViewById(id);
            if (bar != null) {
                bar.setVisibility(visibility);
            }
        }

        /**
         * 供批量删除、移动完成后主动结束多选模式。
         */
        public void finishActionMode() {
            mActionMode.finish();
        }

        /**
         * 记录某一项的勾选变化并刷新顶栏。
         *
         * @param mode     当前 ActionMode；手动调用时传 null
         * @param position 条目在适配器中的位置
         * @param id       条目 ID（未使用）
         * @param checked  是否选中
         */
        public void onItemCheckedStateChanged(ActionMode mode, int position, long id,
                boolean checked) {
            mNotesListAdapter.setCheckedItem(position, checked);
            updateMenu();
        }

        /**
         * 处理多选模式下「删除」和「移动」菜单项的点击。
         *
         * @param item 被点击的菜单项
         * @return 事件已处理返回 true；未知菜单项返回 false
         */
        public boolean onMenuItemClick(MenuItem item) {
            // 一项都没选时只给出提示
            if (mNotesListAdapter.getSelectedCount() == 0) {
                Toast.makeText(NotesListActivity.this, getString(R.string.menu_select_none),
                        Toast.LENGTH_SHORT).show();
                return true;
            }

            switch (item.getItemId()) {
                case R.id.delete:
                    // 删除前弹确认框，点「确定」才真正执行批量删除
                    AlertDialog.Builder builder = new AlertDialog.Builder(NotesListActivity.this);
                    builder.setTitle(getString(R.string.alert_title_delete));
                    builder.setIcon(android.R.drawable.ic_dialog_alert);
                    int selected = mNotesListAdapter.getSelectedCount();
                    builder.setMessage(getResources().getQuantityString(
                            R.plurals.alert_message_delete_notes, selected, selected));
                    builder.setPositiveButton(android.R.string.ok,
                                             new DialogInterface.OnClickListener() {
                                                 /**
                                                  * 用户确认删除。
                                                  *
                                                  * @param dialog 确认对话框
                                                  * @param which  被点击的按钮
                                                  */
                                                 public void onClick(DialogInterface dialog,
                                                         int which) {
                                                     batchDelete();
                                                 }
                                             });
                    builder.setNegativeButton(android.R.string.cancel, null);
                    builder.show();
                    break;
                case R.id.move:
                    // 先异步查出可选的目标文件夹，查询完成后再弹出选择框
                    startQueryDestinationFolders();
                    break;
                default:
                    return false;
            }
            return true;
        }
    }

    /**
     * 「新建便签」按钮的触摸监听器。
     * <p>
     * 按钮背景图上部有一块斜向的透明区域，盖住了后面的列表。用户在透明处按下时，
     * 这组触摸事件应当交给 {@link ListView}，而不是触发新建便签。
     */
    private class NewNoteOnTouchListener implements OnTouchListener {

        /**
         * 判断触摸点是否落在按钮的透明区域，是则把整组事件换算坐标后转发给列表。
         *
         * @param v     被触摸的按钮
         * @param event 触摸事件，坐标相对按钮左上角
         * @return 事件已转发时返回列表的处理结果；否则返回 false，由按钮按正常点击处理
         */
        public boolean onTouch(View v, MotionEvent event) {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN: {
                    // 换算到列表坐标系：start 是按钮顶边的纵坐标，eventY 是触摸点的纵坐标。
                    // 列表上方有一行标题栏，所以要减去列表自身的顶边位置
                    int start = mAddNewNote.getTop() - mNotesListView.getTop();
                    int eventY = start + (int) event.getY();
                    /**
                     * HACKME:When click the transparent part of "New Note" button, dispatch
                     * the event to the list view behind this button. The transparent part of
                     * "New Note" button could be expressed by formula y=-0.12x+94（Unit:pixel）
                     * and the line top of the button. The coordinate based on left of the "New
                     * Note" button. The 94 represents maximum height of the transparent part.
                     * Notice that, if the background of the button changes, the formula should
                     * also change. This is very bad, just for the UI designer's strong requirement.
                     */
                    // 上面英文说明的要点：直线 y = -0.12x + 94（单位为像素，原点在按钮左上角）
                    // 以上是透明区域。屏幕坐标系 y 轴向下，所以「y 小于直线值」表示点在斜线上方
                    if (event.getY() < (event.getX() * (-0.12) + 94)) {
                        // 取当前屏幕上最后一个条目（跳过尾部占位视图）
                        View view = mNotesListView.getChildAt(mNotesListView.getChildCount() - 1
                                - mNotesListView.getFooterViewsCount());
                        // 只有该条目确实伸到了透明区域下面，才有必要转发
                        if (view != null && view.getBottom() > start
                                && (view.getTop() < (start + 94))) {
                            mOriginY = (int) event.getY();
                            mDispatchY = eventY;
                            event.setLocation(event.getX(), mDispatchY);
                            mDispatch = true;
                            return mNotesListView.dispatchTouchEvent(event);
                        }
                    }
                    break;
                }
                case MotionEvent.ACTION_MOVE: {
                    // 转发中：把手指的纵向位移累加到转发坐标上，让列表可以跟手滚动
                    if (mDispatch) {
                        mDispatchY += (int) event.getY() - mOriginY;
                        event.setLocation(event.getX(), mDispatchY);
                        return mNotesListView.dispatchTouchEvent(event);
                    }
                    break;
                }
                default: {
                    // 抬起、取消等事件：补发给列表，使其完成点击或结束滚动，并结束转发状态
                    if (mDispatch) {
                        event.setLocation(event.getX(), mDispatchY);
                        mDispatch = false;
                        return mNotesListView.dispatchTouchEvent(event);
                    }
                    break;
                }
            }
            return false;
        }

    };

    /**
     * 异步查询当前文件夹下的条目，结果在 {@link BackgroundQueryHandler#onQueryComplete} 中交给适配器。
     */
    private void startAsyncNotesListQuery() {
        // 根目录需要额外带上通话记录文件夹，所以查询条件与普通文件夹不同
        String selection = (mCurrentFolderId == Notes.ID_ROOT_FOLDER) ? ROOT_FOLDER_SELECTION
                : NORMAL_SELECTION;
        // 按类型降序（系统文件夹、用户文件夹、便签依次排列），同类型内按用户选择的方式排序
        mBackgroundQueryHandler.startQuery(FOLDER_NOTE_LIST_QUERY_TOKEN, null,
                Notes.CONTENT_NOTE_URI, NoteItemData.PROJECTION, selection, new String[] {
                    String.valueOf(mCurrentFolderId)
                }, getSortOrder().getOrderBy());
    }

    /**
     * 读取用户选择的排序方式。
     *
     * @return 偏好设置中的排序方式，没有设置过时为按修改时间
     */
    private NoteSortOrder getSortOrder() {
        return NoteSortOrder.fromStoredValue(PreferenceManager.getDefaultSharedPreferences(this)
                .getString(PREFERENCE_SORT_ORDER, null));
    }

    /**
     * 弹出排序方式单选框，选中后保存并立即刷新列表。
     */
    private void showSortOrderDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.menu_sort)
                .setSingleChoiceItems(R.array.note_sort_order_entries, getSortOrder().ordinal(),
                        (dialog, which) -> {
                            PreferenceManager.getDefaultSharedPreferences(this).edit()
                                    .putString(PREFERENCE_SORT_ORDER,
                                            NoteSortOrder.values()[which].getStoredValue())
                                    .apply();
                            startAsyncNotesListQuery();
                            dialog.dismiss();
                        })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /**
     * 异步查询处理器：避免在主线程查询数据库，查询完成后按标识分发结果。
     */
    private final class BackgroundQueryHandler extends AsyncQueryHandler {
        /**
         * @param contentResolver 执行查询用的内容解析器
         */
        public BackgroundQueryHandler(ContentResolver contentResolver) {
            super(contentResolver);
        }

        /**
         * 查询完成回调（运行在主线程）。
         *
         * @param token  发起查询时传入的标识
         * @param cookie 附带对象（本类未使用）
         * @param cursor 查询结果，可能为 null
         */
        @Override
        protected void onQueryComplete(int token, Object cookie, Cursor cursor) {
            switch (token) {
                case FOLDER_NOTE_LIST_QUERY_TOKEN:
                    mNotesListAdapter.changeCursor(cursor);
                    break;
                case FOLDER_LIST_QUERY_TOKEN:
                    if (cursor != null && cursor.getCount() > 0) {
                        showFolderListMenu(cursor);
                    } else {
                        Log.e(TAG, "Query folder failed");
                    }
                    break;
                default:
                    return;
            }
        }
    }

    /**
     * 弹出目标文件夹选择框，用户选中后把当前选中的便签移过去并结束多选模式。
     *
     * @param cursor 候选文件夹的查询结果，列顺序见 {@link FoldersListAdapter#PROJECTION}
     */
    private void showFolderListMenu(Cursor cursor) {
        AlertDialog.Builder builder = new AlertDialog.Builder(NotesListActivity.this);
        builder.setTitle(R.string.menu_title_select_folder);
        final FoldersListAdapter adapter = new FoldersListAdapter(this, cursor);
        builder.setAdapter(adapter, new DialogInterface.OnClickListener() {

            /**
             * 选中某个目标文件夹。
             *
             * @param dialog 选择框
             * @param which  所选文件夹在列表中的位置
             */
            public void onClick(DialogInterface dialog, int which) {
                DataUtils.batchMoveToFolder(mContentResolver,
                        mNotesListAdapter.getSelectedItemIds(), adapter.getItemId(which));
                Toast.makeText(
                        NotesListActivity.this,
                        getString(R.string.format_move_notes_to_folder,
                                mNotesListAdapter.getSelectedCount(),
                                adapter.getFolderName(NotesListActivity.this, which)),
                        Toast.LENGTH_SHORT).show();
                mModeCallBack.finishActionMode();
            }
        });
        builder.show();
    }

    /**
     * 打开编辑界面，在当前文件夹中新建便签。
     */
    private void createNewNote() {
        Intent intent = new Intent(this, NoteEditActivity.class);
        intent.setAction(Intent.ACTION_INSERT_OR_EDIT);
        intent.putExtra(Notes.INTENT_EXTRA_FOLDER_ID, mCurrentFolderId);
        this.startActivityForResult(intent, REQUEST_CODE_NEW_NODE);
    }

    /**
     * 在后台把选中的便签移入回收站，完成后刷新相关桌面小部件并退出多选模式。
     */
    private void batchDelete() {
        new AsyncTask<Void, Void, HashSet<AppWidgetAttribute>>() {
            /**
             * 后台线程：记录受影响的小部件，然后把便签移入回收站。
             *
             * @param unused 无参数
             * @return 选中便签绑定的小部件属性集合，可能为 null
             */
            protected HashSet<AppWidgetAttribute> doInBackground(Void... unused) {
                // 必须在删除之前取小部件信息，删除后就查不到了
                HashSet<AppWidgetAttribute> widgets = mNotesListAdapter.getSelectedWidget();
                // 本地和同步两种模式都进回收站：本地可找回，同步时据此删除云端
                if (!TrashManager.moveToTrash(mContentResolver,
                        mNotesListAdapter.getSelectedItemIds())) {
                    Log.e(TAG, "Move notes to trash folder error, should not happens");
                }
                return widgets;
            }

            /**
             * 主线程：通知绑定过这些便签的小部件刷新，然后结束多选模式。
             *
             * @param widgets 后台任务返回的小部件属性集合
             */
            @Override
            protected void onPostExecute(HashSet<AppWidgetAttribute> widgets) {
                if (widgets != null) {
                    for (AppWidgetAttribute widget : widgets) {
                        if (widget.widgetId != AppWidgetManager.INVALID_APPWIDGET_ID
                                && widget.widgetType != Notes.TYPE_WIDGET_INVALIDE) {
                            updateWidget(widget.widgetId, widget.widgetType);
                        }
                    }
                }
                mModeCallBack.finishActionMode();
            }
        }.execute();
    }

    /**
     * 删除一个文件夹及其中的便签。
     * <p>
     * 未开启同步时，其中的便签移入回收站、空文件夹直接删除；开启同步时整个文件夹移入回收站，
     * 其中的便签由数据库触发器一并移入。
     *
     * @param folderId 要删除的文件夹 ID，不能是根文件夹
     */
    private void deleteFolder(long folderId) {
        if (folderId == Notes.ID_ROOT_FOLDER) {
            Log.e(TAG, "Wrong folder id, should not happen " + folderId);
            return;
        }

        // 删除前先记下文件夹内便签绑定的小部件
        HashSet<AppWidgetAttribute> widgets = DataUtils.getFolderNoteWidget(mContentResolver,
                folderId);
        // in sync mode, we'll move the deleted folder into the trash folder
        // 同步模式要保留文件夹记录，同步逻辑靠它删除云端列表
        boolean deleted = isSyncMode()
                ? TrashManager.moveToTrash(mContentResolver, Collections.singleton(folderId))
                : TrashManager.trashFolder(mContentResolver, folderId);
        if (!deleted) {
            Log.e(TAG, "Delete folder error " + folderId);
        }
        if (widgets != null) {
            for (AppWidgetAttribute widget : widgets) {
                if (widget.widgetId != AppWidgetManager.INVALID_APPWIDGET_ID
                        && widget.widgetType != Notes.TYPE_WIDGET_INVALIDE) {
                    updateWidget(widget.widgetId, widget.widgetType);
                }
            }
        }
    }

    /**
     * 打开编辑界面查看、编辑一条已有便签。
     *
     * @param data 被点击的便签
     */
    private void openNode(NoteItemData data) {
        Intent intent = new Intent(this, NoteEditActivity.class);
        intent.setAction(Intent.ACTION_VIEW);
        intent.putExtra(Intent.EXTRA_UID, data.getId());
        this.startActivityForResult(intent, REQUEST_CODE_OPEN_NODE);
    }

    /**
     * 在本界面内进入一个文件夹：切换查询范围、界面状态和标题栏。
     *
     * @param data 要进入的文件夹
     */
    private void openFolder(NoteItemData data) {
        mCurrentFolderId = data.getId();
        startAsyncNotesListQuery();
        // 通话记录由系统生成，进入该文件夹时不允许手动新建便签
        if (data.getId() == Notes.ID_CALL_RECORD_FOLDER) {
            mState = ListEditState.CALL_RECORD_FOLDER;
            mAddNewNote.setVisibility(View.GONE);
        } else {
            mState = ListEditState.SUB_FOLDER;
        }
        // 通话记录文件夹的名称来自字符串资源；用户文件夹的名称保存在摘要字段中
        if (data.getId() == Notes.ID_CALL_RECORD_FOLDER) {
            mTitleBar.setText(R.string.call_record_folder_name);
        } else {
            mTitleBar.setText(data.getSnippet());
        }
        mTitleBar.setVisibility(View.VISIBLE);
        // 实体菜单键用的是系统缓存的菜单，浏览位置变了要让它重建
        invalidateOptionsMenu();
    }

    /**
     * 界面控件点击回调，目前只处理「新建便签」按钮。
     *
     * @param v 被点击的控件
     */
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.btn_new_note:
                createNewNote();
                break;
            default:
                break;
        }
    }

    /**
     * 强制切换软键盘的显示状态（原本收起时即为弹出），用于文件夹名称对话框。
     */
    private void showSoftInput() {
        InputMethodManager inputMethodManager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (inputMethodManager != null) {
            inputMethodManager.toggleSoftInput(InputMethodManager.SHOW_FORCED, 0);
        }
    }

    /**
     * 收起软键盘。
     *
     * @param view 当前接收输入的控件，用它取得窗口标识
     */
    private void hideSoftInput(View view) {
        InputMethodManager inputMethodManager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        inputMethodManager.hideSoftInputFromWindow(view.getWindowToken(), 0);
    }

    /**
     * 弹出输入文件夹名称的对话框，用于新建或重命名文件夹。
     * <p>
     * 名称先去掉首尾空白。为空时「确定」按钮不可用；与其他文件夹重名时给出提示且对话框保持打开；
     * 重命名但名称没变时直接关闭。
     *
     * @param create true 表示新建；false 表示重命名最近长按的文件夹 {@link #mFocusNoteDataItem}
     */
    private void showCreateOrModifyFolderDialog(final boolean create) {
        final AlertDialog.Builder builder = new AlertDialog.Builder(this);
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_edit_text, null);
        final EditText etName = (EditText) view.findViewById(R.id.et_foler_name);
        showSoftInput();
        // 重命名时预填原名称，新建时输入框留空
        if (!create) {
            if (mFocusNoteDataItem != null) {
                etName.setText(mFocusNoteDataItem.getSnippet());
                builder.setTitle(getString(R.string.menu_folder_change_name));
            } else {
                Log.e(TAG, "The long click data item is null");
                return;
            }
        } else {
            etName.setText("");
            builder.setTitle(this.getString(R.string.menu_create_folder));
        }

        // 「确定」先不挂监听器：AlertDialog 自带的按钮回调执行完会自动关闭对话框
        builder.setPositiveButton(android.R.string.ok, null);
        builder.setNegativeButton(android.R.string.cancel, new DialogInterface.OnClickListener() {
            /**
             * 取消时收起软键盘。
             *
             * @param dialog 当前对话框
             * @param which  被点击的按钮
             */
            public void onClick(DialogInterface dialog, int which) {
                hideSoftInput(etName);
            }
        });

        final Dialog dialog = builder.setView(view).show();
        // 对话框显示后取出「确定」按钮（button1）另设监听，从而能在重名时阻止对话框关闭
        final Button positive = (Button)dialog.findViewById(android.R.id.button1);
        positive.setOnClickListener(new OnClickListener() {
            /**
             * 校验名称后写入数据库。
             *
             * @param v 「确定」按钮
             */
            public void onClick(View v) {
                hideSoftInput(etName);
                String name = etName.getText().toString().trim();
                // 重命名时名称没变：不能拿去查重，否则会和自己撞名
                if (!create && name.equals(mFocusNoteDataItem.getSnippet())) {
                    dialog.dismiss();
                    return;
                }
                if (DataUtils.checkVisibleFolderName(mContentResolver, name)) {
                    Toast.makeText(NotesListActivity.this, getString(R.string.folder_exist, name),
                            Toast.LENGTH_LONG).show();
                    etName.setSelection(0, etName.length());
                    return;
                }
                saveFolderName(create, name);
                dialog.dismiss();
            }
        });

        positive.setEnabled(!isBlank(etName.getText()));
        /**
         * When the name edit text is null, disable the positive button
         */
        etName.addTextChangedListener(new TextWatcher() {
            /**
             * 文本变化前回调，无需处理。
             *
             * @param s     变化前的文本
             * @param start 变化起始位置
             * @param count 将被替换的字符数
             * @param after 新文本长度
             */
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                // TODO Auto-generated method stub

            }

            /**
             * 随输入内容启用或禁用「确定」按钮。
             *
             * @param s      变化后的文本
             * @param start  变化起始位置
             * @param before 被替换掉的字符数
             * @param count  新增的字符数
             */
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                positive.setEnabled(!isBlank(etName.getText()));
            }

            /**
             * 文本变化后回调，无需处理。
             *
             * @param s 变化后的文本
             */
            public void afterTextChanged(Editable s) {
                // TODO Auto-generated method stub

            }
        });
    }

    /**
     * @param text 输入框内容
     * @return 去掉首尾空白后什么都不剩返回 true
     */
    private static boolean isBlank(CharSequence text) {
        return text.toString().trim().isEmpty();
    }

    /**
     * 把通过校验的文件夹名称写入数据库。
     *
     * @param create true 新建文件夹；false 重命名最近长按的文件夹
     * @param name   已去掉首尾空白的非空名称
     */
    private void saveFolderName(boolean create, String name) {
        if (TextUtils.isEmpty(name)) {
            return;
        }
        ContentValues values = new ContentValues();
        values.put(NoteColumns.SNIPPET, name);
        values.put(NoteColumns.TYPE, Notes.TYPE_FOLDER);
        // 重命名走 update 并标记本地已修改（供同步识别）；新建走 insert
        if (create) {
            mContentResolver.insert(Notes.CONTENT_NOTE_URI, values);
        } else {
            values.put(NoteColumns.LOCAL_MODIFIED, 1);
            mContentResolver.update(Notes.CONTENT_NOTE_URI, values, NoteColumns.ID + "=?",
                    new String[] { String.valueOf(mFocusNoteDataItem.getId()) });
        }
    }

    /**
     * 返回键处理：在文件夹内部时返回根目录，已在根目录时执行系统默认行为。
     */
    @Override
    public void onBackPressed() {
        switch (mState) {
            case SUB_FOLDER:
                mCurrentFolderId = Notes.ID_ROOT_FOLDER;
                mState = ListEditState.NOTE_LIST;
                startAsyncNotesListQuery();
                mTitleBar.setVisibility(View.GONE);
                invalidateOptionsMenu();
                break;
            case CALL_RECORD_FOLDER:
                mCurrentFolderId = Notes.ID_ROOT_FOLDER;
                mState = ListEditState.NOTE_LIST;
                // 进入通话记录时隐藏过「新建便签」按钮，这里恢复
                mAddNewNote.setVisibility(View.VISIBLE);
                mTitleBar.setVisibility(View.GONE);
                startAsyncNotesListQuery();
                invalidateOptionsMenu();
                break;
            case NOTE_LIST:
                super.onBackPressed();
                break;
            default:
                break;
        }
    }

    /**
     * 发广播让指定的桌面便签小部件重新读取数据。
     *
     * @param appWidgetId   小部件 ID
     * @param appWidgetType 小部件尺寸类型（2x 或 4x），决定广播发给哪个 Provider
     */
    private void updateWidget(int appWidgetId, int appWidgetType) {
        Intent intent = new Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE);
        if (appWidgetType == Notes.TYPE_WIDGET_2X) {
            intent.setClass(this, NoteWidgetProvider_2x.class);
        } else if (appWidgetType == Notes.TYPE_WIDGET_4X) {
            intent.setClass(this, NoteWidgetProvider_4x.class);
        } else {
            Log.e(TAG, "Unspported widget type");
            return;
        }

        intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, new int[] {
            appWidgetId
        });

        sendBroadcast(intent);
        setResult(RESULT_OK, intent);
    }

    /** 长按文件夹时使用的上下文菜单构造器：查看、删除、重命名 */
    private final OnCreateContextMenuListener mFolderOnCreateContextMenuListener = new OnCreateContextMenuListener() {
        /**
         * 以长按的文件夹名为标题填充菜单。
         *
         * @param menu     待填充的上下文菜单
         * @param v        触发菜单的控件
         * @param menuInfo 附加信息（未使用）
         */
        public void onCreateContextMenu(ContextMenu menu, View v, ContextMenuInfo menuInfo) {
            if (mFocusNoteDataItem != null) {
                menu.setHeaderTitle(mFocusNoteDataItem.getSnippet());
                menu.add(0, MENU_FOLDER_VIEW, 0, R.string.menu_folder_view);
                menu.add(0, MENU_FOLDER_DELETE, 0, R.string.menu_folder_delete);
                menu.add(0, MENU_FOLDER_CHANGE_NAME, 0, R.string.menu_folder_change_name);
            }
        }
    };

    /**
     * 上下文菜单关闭后移除监听器，避免之后长按其他条目时仍弹出文件夹菜单。
     *
     * @param menu 刚关闭的菜单
     */
    @Override
    public void onContextMenuClosed(Menu menu) {
        if (mNotesListView != null) {
            mNotesListView.setOnCreateContextMenuListener(null);
        }
        super.onContextMenuClosed(menu);
    }

    /**
     * 处理文件夹上下文菜单的选择。
     *
     * @param item 被选中的菜单项
     * @return 没有可操作的文件夹时返回 false，否则返回 true
     */
    @Override
    public boolean onContextItemSelected(MenuItem item) {
        if (mFocusNoteDataItem == null) {
            Log.e(TAG, "The long click data item is null");
            return false;
        }
        switch (item.getItemId()) {
            case MENU_FOLDER_VIEW:
                openFolder(mFocusNoteDataItem);
                break;
            case MENU_FOLDER_DELETE:
                // 删除文件夹会连带其中的便签，先让用户确认
                AlertDialog.Builder builder = new AlertDialog.Builder(this);
                builder.setTitle(getString(R.string.alert_title_delete));
                builder.setIcon(android.R.drawable.ic_dialog_alert);
                builder.setMessage(getString(R.string.alert_message_delete_folder));
                builder.setPositiveButton(android.R.string.ok,
                        new DialogInterface.OnClickListener() {
                            /**
                             * 用户确认删除文件夹。
                             *
                             * @param dialog 确认对话框
                             * @param which  被点击的按钮
                             */
                            public void onClick(DialogInterface dialog, int which) {
                                deleteFolder(mFocusNoteDataItem.getId());
                            }
                        });
                builder.setNegativeButton(android.R.string.cancel, null);
                builder.show();
                break;
            case MENU_FOLDER_CHANGE_NAME:
                showCreateOrModifyFolderDialog(false);
                break;
            default:
                break;
        }

        return true;
    }

    /**
     * 按当前浏览位置重新构建选项菜单。实体菜单键和「⋮」按钮（{@link OverflowMenu}）都用它。
     *
     * @param menu 选项菜单
     * @return 恒为 true，表示显示菜单
     */
    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        // 三种状态使用三套不同的菜单资源，所以先清空再加载
        menu.clear();
        if (mState == ListEditState.NOTE_LIST) {
            getMenuInflater().inflate(R.menu.note_list, menu);
            // set sync or sync_cancel
            menu.findItem(R.id.menu_sync).setTitle(
                    GTaskSyncService.isSyncing() ? R.string.menu_sync_cancel : R.string.menu_sync);
        } else if (mState == ListEditState.SUB_FOLDER) {
            getMenuInflater().inflate(R.menu.sub_folder, menu);
        } else if (mState == ListEditState.CALL_RECORD_FOLDER) {
            getMenuInflater().inflate(R.menu.call_record_folder, menu);
        } else {
            Log.e(TAG, "Wrong state:" + mState);
        }
        return true;
    }

    /**
     * 处理选项菜单的点击。
     *
     * @param item 被点击的菜单项
     * @return 恒为 true
     */
    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        // 新增的菜单项用 if 判断：新版构建工具里资源 ID 不再是编译期常量，不宜写进 case
        if (item.getItemId() == R.id.menu_sort) {
            showSortOrderDialog();
            return true;
        }
        if (item.getItemId() == R.id.menu_trash) {
            startActivity(new Intent(this, TrashActivity.class));
            return true;
        }
        switch (item.getItemId()) {
            case R.id.menu_new_folder: {
                showCreateOrModifyFolderDialog(true);
                break;
            }
            case R.id.menu_export_text: {
                exportNoteToText();
                break;
            }
            case R.id.menu_sync: {
                // 已设置同步账号：按菜单当前标题区分「开始同步」和「取消同步」；
                // 尚未设置账号：跳到设置界面让用户先选账号
                if (isSyncMode()) {
                    if (TextUtils.equals(item.getTitle(), getString(R.string.menu_sync))) {
                        GTaskSyncService.startSync(this);
                    } else {
                        GTaskSyncService.cancelSync(this);
                    }
                } else {
                    startPreferenceActivity();
                }
                break;
            }
            case R.id.menu_setting: {
                startPreferenceActivity();
                break;
            }
            case R.id.menu_new_note: {
                createNewNote();
                break;
            }
            case R.id.menu_search:
                onSearchRequested();
                break;
            default:
                break;
        }
        return true;
    }

    /**
     * 打开系统搜索框（不预填关键字、不带附加数据、只在本应用内搜索）。
     *
     * @return 恒为 true
     */
    @Override
    public boolean onSearchRequested() {
        startSearch(null, false, null /* appData */, false);
        return true;
    }

    /**
     * 在后台把便签导出为应用专属外部目录中的文本文件，完成后用对话框告知结果。
     */
    private void exportNoteToText() {
        final BackupUtils backup = BackupUtils.getInstance(NotesListActivity.this);
        new AsyncTask<Void, Void, Integer>() {

            /**
             * 后台线程执行导出。
             *
             * @param unused 无参数
             * @return BackupUtils 定义的状态码
             */
            @Override
            protected Integer doInBackground(Void... unused) {
                return backup.exportToText();
            }

            /**
             * 主线程按状态码弹出相应提示。
             *
             * @param result 导出状态码
             */
            @Override
            protected void onPostExecute(Integer result) {
                // 三种情况：SD 卡未挂载、导出成功（显示完整路径）、系统错误
                if (result == BackupUtils.STATE_SD_CARD_UNMOUONTED) {
                    AlertDialog.Builder builder = new AlertDialog.Builder(NotesListActivity.this);
                    builder.setTitle(NotesListActivity.this
                            .getString(R.string.failed_sdcard_export));
                    builder.setMessage(NotesListActivity.this
                            .getString(R.string.error_sdcard_unmounted));
                    builder.setPositiveButton(android.R.string.ok, null);
                    builder.show();
                } else if (result == BackupUtils.STATE_SUCCESS) {
                    AlertDialog.Builder builder = new AlertDialog.Builder(NotesListActivity.this);
                    builder.setTitle(NotesListActivity.this
                            .getString(R.string.success_sdcard_export));
                    builder.setMessage(NotesListActivity.this.getString(
                            R.string.format_exported_file_location, backup
                                    .getExportedTextFileName(), backup.getExportedTextFileDir()));
                    builder.setPositiveButton(android.R.string.ok, null);
                    builder.show();
                } else if (result == BackupUtils.STATE_SYSTEM_ERROR) {
                    AlertDialog.Builder builder = new AlertDialog.Builder(NotesListActivity.this);
                    builder.setTitle(NotesListActivity.this
                            .getString(R.string.failed_sdcard_export));
                    builder.setMessage(NotesListActivity.this
                            .getString(R.string.error_sdcard_export));
                    builder.setPositiveButton(android.R.string.ok, null);
                    builder.show();
                }
            }

        }.execute();
    }

    /**
     * 判断是否处于同步模式，即设置中是否已经选了同步账号。
     * 同步模式下删除文件夹要把整个文件夹移入回收站，以便把删除同步到服务端。
     *
     * @return 账号名非空返回 true
     */
    private boolean isSyncMode() {
        return NotesPreferenceActivity.getSyncAccountName(this).trim().length() > 0;
    }

    /**
     * 打开设置界面。
     */
    private void startPreferenceActivity() {
        // 若本 Activity 嵌在父 Activity 中，则由父 Activity 发起跳转
        Activity from = getParent() != null ? getParent() : this;
        Intent intent = new Intent(from, NotesPreferenceActivity.class);
        // 请求码 -1 表示不需要返回结果
        from.startActivityIfNeeded(intent, -1);
    }

    /**
     * 列表项单击监听器：多选模式下切换勾选，否则打开便签或进入文件夹。
     */
    private class OnListItemClickListener implements OnItemClickListener {

        /**
         * 处理列表项单击。
         *
         * @param parent   列表控件
         * @param view     被点击的条目视图
         * @param position 在列表中的位置（含头部视图）
         * @param id       条目 ID
         */
        public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
            // 尾部占位视图不是 NotesListItem，直接忽略
            if (view instanceof NotesListItem) {
                NoteItemData item = ((NotesListItem) view).getItemData();
                // 多选模式下只有便签可以勾选，点文件夹不做任何事
                if (mNotesListAdapter.isInChoiceMode()) {
                    if (item.getType() == Notes.TYPE_NOTE) {
                        // 列表位置包含头部视图，减去后才是适配器中的位置
                        position = position - mNotesListView.getHeaderViewsCount();
                        mModeCallBack.onItemCheckedStateChanged(null, position, id,
                                !mNotesListAdapter.isSelectedItem(position));
                    }
                    return;
                }

                // 根目录里既有文件夹也有便签；文件夹内部只应出现便签
                switch (mState) {
                    case NOTE_LIST:
                        if (item.getType() == Notes.TYPE_FOLDER
                                || item.getType() == Notes.TYPE_SYSTEM) {
                            openFolder(item);
                        } else if (item.getType() == Notes.TYPE_NOTE) {
                            openNode(item);
                        } else {
                            Log.e(TAG, "Wrong note type in NOTE_LIST");
                        }
                        break;
                    case SUB_FOLDER:
                    case CALL_RECORD_FOLDER:
                        if (item.getType() == Notes.TYPE_NOTE) {
                            openNode(item);
                        } else {
                            Log.e(TAG, "Wrong note type in SUB_FOLDER");
                        }
                        break;
                    default:
                        break;
                }
            }
        }

    }

    /**
     * 异步查询可作为移动目标的文件夹，结果由 {@link #showFolderListMenu(Cursor)} 展示。
     */
    private void startQueryDestinationFolders() {
        // 三个占位符依次为：类型是文件夹、不在回收站中、不是当前所在的文件夹
        String selection = NoteColumns.TYPE + "=? AND " + NoteColumns.PARENT_ID + "<>? AND " + NoteColumns.ID + "<>?";
        // 当前在子文件夹中时，额外把根文件夹加入候选，使便签可以移回根目录
        selection = (mState == ListEditState.NOTE_LIST) ? selection:
            "(" + selection + ") OR (" + NoteColumns.ID + "=" + Notes.ID_ROOT_FOLDER + ")";

        mBackgroundQueryHandler.startQuery(FOLDER_LIST_QUERY_TOKEN,
                null,
                Notes.CONTENT_NOTE_URI,
                FoldersListAdapter.PROJECTION,
                selection,
                new String[] {
                        String.valueOf(Notes.TYPE_FOLDER),
                        String.valueOf(Notes.ID_TRASH_FOLER),
                        String.valueOf(mCurrentFolderId)
                },
                NoteColumns.MODIFIED_DATE + " DESC");
    }

    /**
     * 列表项长按：长按便签进入多选模式，长按用户文件夹弹出上下文菜单。
     *
     * @param parent   列表控件
     * @param view     被长按的条目视图
     * @param position 在列表中的位置
     * @param id       条目 ID
     * @return 长按的是便签或文件夹时返回 true（已处理，不再派发点击）；其他情况返回 false
     */
    public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
        if (view instanceof NotesListItem) {
            mFocusNoteDataItem = ((NotesListItem) view).getItemData();
            if (mFocusNoteDataItem.getType() == Notes.TYPE_NOTE && !mNotesListAdapter.isInChoiceMode()) {
                // 启动多选模式成功后，默认勾选被长按的这一条并给出振动反馈
                if (mNotesListView.startActionMode(mModeCallBack) != null) {
                    mModeCallBack.onItemCheckedStateChanged(null, position, id, true);
                    mNotesListView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                } else {
                    Log.e(TAG, "startActionMode fails");
                }
                // 必须消费长按事件，否则松手时还会派发一次点击，把刚勾上的条目又取消掉
                return true;
            } else if (mFocusNoteDataItem.getType() == Notes.TYPE_FOLDER) {
                mNotesListView.setOnCreateContextMenuListener(mFolderOnCreateContextMenuListener);
                mNotesListView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                // 系统默认的长按菜单是贴着手指的小浮窗，靠近顶端的文件夹会被挤得看不到菜单项；
                // 不带坐标调用则显示居中的对话框式菜单
                mNotesListView.showContextMenu();
                return true;
            }
        }
        return false;
    }
}
