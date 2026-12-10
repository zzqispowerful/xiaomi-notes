package net.micode.notes.ui;

import android.app.ActionBar;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.AsyncQueryHandler;
import android.content.ContentResolver;
import android.content.DialogInterface;
import android.database.Cursor;
import android.os.AsyncTask;
import android.os.Bundle;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.ListView;
import android.widget.SimpleCursorAdapter;
import android.widget.TextView;
import android.widget.Toast;

import net.micode.notes.R;
import net.micode.notes.data.Notes;
import net.micode.notes.data.Notes.NoteColumns;
import net.micode.notes.tool.DataUtils;
import net.micode.notes.tool.TrashManager;

import java.lang.ref.WeakReference;
import java.util.Collections;

/**
 * 回收站界面：按修改时间倒序列出已删除的便签，支持恢复、彻底删除和清空。
 * <p>
 * 入口在主列表的选项菜单。查询用 {@link AsyncQueryHandler}、修改用 {@link AsyncTask}，
 * 都不阻塞主线程；数据操作全部委托给 {@link TrashManager}。
 * </p>
 */
public class TrashActivity extends Activity {
    /** 异步查询标识 */
    private static final int TRASH_QUERY_TOKEN = 0;

    /** 查询列；SimpleCursorAdapter 要求包含 _id */
    private static final String[] PROJECTION = {
            NoteColumns.ID,
            NoteColumns.SNIPPET,
            NoteColumns.MODIFIED_DATE
    };

    /** PROJECTION 中摘要的下标 */
    private static final int COLUMN_SNIPPET = 1;

    /** PROJECTION 中修改时间的下标 */
    private static final int COLUMN_MODIFIED_DATE = 2;

    /** 单条操作对话框中「恢复」的位置，另一项是「彻底删除」 */
    private static final int ITEM_RESTORE = 0;

    /** 修改时间的显示格式：年月日加时分 */
    private static final int DATE_FLAGS = DateUtils.FORMAT_SHOW_DATE
            | DateUtils.FORMAT_SHOW_YEAR | DateUtils.FORMAT_SHOW_TIME;

    /** 在后台线程查询、主线程回调的处理器 */
    private AsyncQueryHandler mQueryHandler;

    /** 回收站列表适配器 */
    private SimpleCursorAdapter mAdapter;

    /** 回收站列表控件 */
    private ListView mListView;

    /** 「清空回收站」按钮 */
    private Button mEmptyButton;

    /** 一项在后台执行的回收站修改操作。 */
    private interface TrashOperation {
        /**
         * @param resolver 内容解析器
         * @return 成功返回 true
         */
        boolean execute(ContentResolver resolver);
    }

    /**
     * 加载布局并装配列表与按钮；数据在 {@link #onStart()} 中查询。
     *
     * @param savedInstanceState 系统保存的状态；本界面不使用
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.trash_list);
        ActionBar actionBar = getActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
        }
        mQueryHandler = new TrashQueryHandler(this);
        mAdapter = createAdapter();
        mListView = (ListView) findViewById(R.id.lv_trash);
        mListView.setAdapter(mAdapter);
        mListView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                showNoteDialog(id, ((Cursor) mAdapter.getItem(position)).getString(COLUMN_SNIPPET));
            }
        });
        mEmptyButton = (Button) findViewById(R.id.btn_empty_trash);
        mEmptyButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmEmptyTrash();
            }
        });
    }

    /** 每次可见时重新查询，反映离开期间的变化。 */
    @Override
    protected void onStart() {
        super.onStart();
        startQuery();
    }

    /** 取消未完成的查询并关闭游标。 */
    @Override
    protected void onDestroy() {
        mQueryHandler.cancelOperation(TRASH_QUERY_TOKEN);
        mAdapter.changeCursor(null);
        super.onDestroy();
    }

    /**
     * 左上角返回键结束本页。
     *
     * @param item 被点击的菜单项
     * @return 是否已处理
     */
    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    /**
     * 把查询结果交给列表。
     *
     * @param cursor 回收站查询结果
     */
    private void showNotes(Cursor cursor) {
        mAdapter.changeCursor(cursor);
        // 查询返回后才挂空视图，避免加载中先闪一下「回收站是空的」
        mListView.setEmptyView(findViewById(R.id.tv_trash_empty));
        mEmptyButton.setEnabled(mAdapter.getCount() > 0);
    }

    /**
     * @return 两行样式的适配器：首行摘要，次行修改时间
     */
    private SimpleCursorAdapter createAdapter() {
        SimpleCursorAdapter adapter = new SimpleCursorAdapter(this,
                android.R.layout.simple_list_item_2, null,
                new String[] { NoteColumns.SNIPPET, NoteColumns.MODIFIED_DATE },
                new int[] { android.R.id.text1, android.R.id.text2 }, 0);
        adapter.setViewBinder(new SimpleCursorAdapter.ViewBinder() {
            @Override
            public boolean setViewValue(View view, Cursor cursor, int columnIndex) {
                String text = columnIndex == COLUMN_MODIFIED_DATE
                        ? DateUtils.formatDateTime(TrashActivity.this,
                                cursor.getLong(columnIndex), DATE_FLAGS)
                        : getSummary(cursor.getString(columnIndex));
                ((TextView) view).setText(text);
                return true;
            }
        });
        return adapter;
    }

    /**
     * @param snippet 便签摘要
     * @return 摘要首行；没有文字时返回占位说明
     */
    private String getSummary(String snippet) {
        String summary = DataUtils.getFormattedSnippet(snippet);
        return TextUtils.isEmpty(summary) ? getString(R.string.trash_no_text) : summary;
    }

    /** 异步查询回收站里的便签（文件夹记录不列出）。 */
    private void startQuery() {
        mQueryHandler.startQuery(TRASH_QUERY_TOKEN, null, Notes.CONTENT_NOTE_URI, PROJECTION,
                NoteColumns.PARENT_ID + "=? AND " + NoteColumns.TYPE + "=?",
                new String[] {
                    String.valueOf(Notes.ID_TRASH_FOLER), String.valueOf(Notes.TYPE_NOTE)
                },
                NoteColumns.MODIFIED_DATE + " DESC");
    }

    /**
     * 点击一条便签后选择「恢复」或「彻底删除」。
     *
     * @param noteId  便签 ID
     * @param snippet 便签摘要，作为对话框标题
     */
    private void showNoteDialog(final long noteId, String snippet) {
        CharSequence[] items = {
            getString(R.string.trash_restore), getString(R.string.trash_delete_forever)
        };
        new AlertDialog.Builder(this)
                .setTitle(getSummary(snippet))
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == ITEM_RESTORE) {
                            restoreNote(noteId);
                        } else {
                            confirmDeleteForever(noteId);
                        }
                    }
                })
                .show();
    }

    /**
     * 恢复一条便签。
     *
     * @param noteId 便签 ID
     */
    private void restoreNote(final long noteId) {
        runOperation(restoreOperation(noteId));
    }

    /**
     * 二次确认后彻底删除一条便签。
     *
     * @param noteId 便签 ID
     */
    private void confirmDeleteForever(final long noteId) {
        confirm(R.string.trash_delete_forever, R.string.trash_confirm_delete,
                deleteOperation(noteId));
    }

    /** 二次确认后清空回收站。 */
    private void confirmEmptyTrash() {
        confirm(R.string.trash_empty_button, R.string.trash_confirm_empty, emptyOperation());
    }

    // 下面三个工厂方法特意声明为 static：匿名类因此不会隐式引用 Activity

    private static TrashOperation restoreOperation(final long noteId) {
        return new TrashOperation() {
            @Override
            public boolean execute(ContentResolver resolver) {
                return TrashManager.restore(resolver, Collections.singleton(noteId));
            }
        };
    }

    private static TrashOperation deleteOperation(final long noteId) {
        return new TrashOperation() {
            @Override
            public boolean execute(ContentResolver resolver) {
                return TrashManager.deleteForever(resolver, Collections.singleton(noteId));
            }
        };
    }

    private static TrashOperation emptyOperation() {
        return new TrashOperation() {
            @Override
            public boolean execute(ContentResolver resolver) {
                TrashManager.emptyTrash(resolver);
                return true;
            }
        };
    }

    /**
     * 弹出不可撤销操作的确认框，点「确定」才执行。
     *
     * @param titleId   标题资源
     * @param messageId 说明资源
     * @param operation 确认后执行的操作
     */
    private void confirm(int titleId, int messageId, final TrashOperation operation) {
        new AlertDialog.Builder(this)
                .setTitle(titleId)
                .setIcon(android.R.drawable.ic_dialog_alert)
                .setMessage(messageId)
                .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        runOperation(operation);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /**
     * 在后台执行修改操作，完成后刷新列表。
     *
     * @param operation 要执行的操作
     */
    private void runOperation(TrashOperation operation) {
        new OperationTask(this, operation).execute();
    }

    /**
     * 后台操作结束后在主线程收尾。
     *
     * @param success 操作是否成功
     */
    private void onOperationFinished(boolean success) {
        if (!success) {
            Toast.makeText(this, R.string.trash_operation_failed, Toast.LENGTH_SHORT).show();
        }
        startQuery();
    }

    /** 静态类加弱引用：查询还没返回时，不会拖住已经关闭的页面。 */
    private static final class TrashQueryHandler extends AsyncQueryHandler {
        private final WeakReference<TrashActivity> mActivity;

        TrashQueryHandler(TrashActivity activity) {
            super(activity.getContentResolver());
            mActivity = new WeakReference<TrashActivity>(activity);
        }

        @Override
        protected void onQueryComplete(int token, Object cookie, Cursor cursor) {
            TrashActivity activity = mActivity.get();
            if (activity != null && !activity.isDestroyed()) {
                activity.showNotes(cursor);
            } else if (cursor != null) {
                // 页面已销毁时没人再接管游标，必须就地关闭
                cursor.close();
            }
        }
    }

    /** 在后台线程执行一项回收站操作，同样只弱引用页面。 */
    private static final class OperationTask extends AsyncTask<Void, Void, Boolean> {
        private final WeakReference<TrashActivity> mActivity;
        private final ContentResolver mResolver;
        private final TrashOperation mOperation;

        OperationTask(TrashActivity activity, TrashOperation operation) {
            mActivity = new WeakReference<TrashActivity>(activity);
            mResolver = activity.getContentResolver();
            mOperation = operation;
        }

        @Override
        protected Boolean doInBackground(Void... unused) {
            return mOperation.execute(mResolver);
        }

        @Override
        protected void onPostExecute(Boolean success) {
            TrashActivity activity = mActivity.get();
            if (activity != null && !activity.isDestroyed()) {
                activity.onOperationFinished(success);
            }
        }
    }
}
