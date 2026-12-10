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
import android.database.Cursor;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CursorAdapter;

import net.micode.notes.data.Notes;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;


/**
 * 便签列表的游标适配器。
 * <p>
 * 继承自 {@link CursorAdapter}，负责把便签查询结果的每一行绑定到
 * {@link NotesListItem} 视图上，并维护列表的多选状态（选中项集合、是否处于
 * 多选模式、便签总数等）。它被便签列表界面 {@link NotesListActivity} 使用。
 * </p>
 */
public class NotesListAdapter extends CursorAdapter {
    // 日志标签。
    private static final String TAG = "NotesListAdapter";
    // 上下文，用于构造 NoteItemData 时查询通话信息。
    private Context mContext;
    // 记录每个被选中列表项的位置及其选中状态。
    private HashMap<Integer, Boolean> mSelectedIndex;
    // 列表中便签类型（非文件夹）条目的总数，用于判断是否全选。
    private int mNotesCount;
    // 当前是否处于多选模式。
    private boolean mChoiceMode;

    /**
     * 桌面小部件的属性快照，用于从选中的便签中提取小部件 ID 与类型。
     */
    public static class AppWidgetAttribute {
        // 小部件 ID。
        public int widgetId;
        // 小部件类型。
        public int widgetType;
    };

    /**
     * 构造适配器。
     *
     * @param context 上下文
     */
    public NotesListAdapter(Context context) {
        super(context, null);
        mSelectedIndex = new HashMap<Integer, Boolean>();
        mContext = context;
        mNotesCount = 0;
    }

    /**
     * 创建新的列表项视图。
     *
     * @param context 上下文
     * @param cursor  数据游标（此处未使用）
     * @param parent  父视图容器
     * @return 新建的 {@link NotesListItem}
     */
    @Override
    public View newView(Context context, Cursor cursor, ViewGroup parent) {
        return new NotesListItem(context);
    }

    /**
     * 把游标当前行的数据绑定到列表项视图上。
     *
     * @param view    待绑定的视图，必须是 {@link NotesListItem}
     * @param context 上下文
     * @param cursor  数据游标
     */
    @Override
    public void bindView(View view, Context context, Cursor cursor) {
        if (view instanceof NotesListItem) {
            // 将当前行封装为数据模型，并连同多选状态一起交给列表项刷新界面。
            NoteItemData itemData = new NoteItemData(context, cursor);
            ((NotesListItem) view).bind(context, itemData, mChoiceMode,
                    isSelectedItem(cursor.getPosition()));
        }
    }

    /**
     * 设置指定位置的选中状态并刷新列表。
     *
     * @param position 列表项位置
     * @param checked  是否选中
     */
    public void setCheckedItem(final int position, final boolean checked) {
        mSelectedIndex.put(position, checked);
        notifyDataSetChanged();
    }

    /** 是否处于多选模式。 */
    public boolean isInChoiceMode() {
        return mChoiceMode;
    }

    /**
     * 切换多选模式，切换时清空已选记录。
     *
     * @param mode true 进入多选模式，false 退出
     */
    public void setChoiceMode(boolean mode) {
        mSelectedIndex.clear();
        mChoiceMode = mode;
        // 立即重绘：批量删除后的列表刷新可能早于退出多选，否则勾选框会残留在别的条目上
        notifyDataSetChanged();
    }

    /**
     * 全选或全不选列表中的所有便签（文件夹不计入）。
     *
     * @param checked true 表示全选，false 表示全不选
     */
    public void selectAll(boolean checked) {
        Cursor cursor = getCursor();
        for (int i = 0; i < getCount(); i++) {
            if (cursor.moveToPosition(i)) {
                // 仅对便签类型条目设置选中，文件夹不参与全选。
                if (NoteItemData.getNoteType(cursor) == Notes.TYPE_NOTE) {
                    setCheckedItem(i, checked);
                }
            }
        }
    }

    /**
     * 获取所有被选中条目的便签 ID 集合。
     *
     * @return 选中条目的 ID 集合
     */
    public HashSet<Long> getSelectedItemIds() {
        HashSet<Long> itemSet = new HashSet<Long>();
        for (Integer position : mSelectedIndex.keySet()) {
            if (mSelectedIndex.get(position) == true) {
                Long id = getItemId(position);
                // 根文件夹不应被选中，若出现说明数据异常，记录日志后忽略。
                if (id == Notes.ID_ROOT_FOLDER) {
                    Log.d(TAG, "Wrong item id, should not happen");
                } else {
                    itemSet.add(id);
                }
            }
        }

        return itemSet;
    }

    /**
     * 获取所有被选中条目对应的小部件属性集合。
     *
     * @return 小部件属性集合；若遇到无效游标则返回 null
     */
    public HashSet<AppWidgetAttribute> getSelectedWidget() {
        HashSet<AppWidgetAttribute> itemSet = new HashSet<AppWidgetAttribute>();
        for (Integer position : mSelectedIndex.keySet()) {
            if (mSelectedIndex.get(position) == true) {
                Cursor c = (Cursor) getItem(position);
                if (c != null) {
                    AppWidgetAttribute widget = new AppWidgetAttribute();
                    NoteItemData item = new NoteItemData(mContext, c);
                    widget.widgetId = item.getWidgetId();
                    widget.widgetType = item.getWidgetType();
                    itemSet.add(widget);
                    /**
                     * Don't close cursor here, only the adapter could close it
                     */
                } else {
                    Log.e(TAG, "Invalid cursor");
                    return null;
                }
            }
        }
        return itemSet;
    }

    /**
     * 统计当前选中条目的数量。
     *
     * @return 选中数量
     */
    public int getSelectedCount() {
        Collection<Boolean> values = mSelectedIndex.values();
        if (null == values) {
            return 0;
        }
        Iterator<Boolean> iter = values.iterator();
        int count = 0;
        while (iter.hasNext()) {
            if (true == iter.next()) {
                count++;
            }
        }
        return count;
    }

    /**
     * 是否所有便签都已被选中。
     *
     * @return 当选中数不为 0 且等于便签总数时返回 true
     */
    public boolean isAllSelected() {
        int checkedCount = getSelectedCount();
        return (checkedCount != 0 && checkedCount == mNotesCount);
    }

    /**
     * 判断指定位置的列表项是否被选中。
     *
     * @param position 列表项位置
     * @return 是否选中
     */
    public boolean isSelectedItem(final int position) {
        if (null == mSelectedIndex.get(position)) {
            return false;
        }
        return mSelectedIndex.get(position);
    }

    /**
     * 内容变化回调，重新统计便签总数。
     */
    @Override
    protected void onContentChanged() {
        super.onContentChanged();
        calcNotesCount();
    }

    /**
     * 更换游标回调，更换后重新统计便签总数。
     *
     * @param cursor 新的游标
     */
    @Override
    public void changeCursor(Cursor cursor) {
        super.changeCursor(cursor);
        calcNotesCount();
    }

    /**
     * 遍历当前游标统计便签类型条目的数量，结果存入 {@link #mNotesCount}。
     */
    private void calcNotesCount() {
        mNotesCount = 0;
        for (int i = 0; i < getCount(); i++) {
            Cursor c = (Cursor) getItem(i);
            if (c != null) {
                if (NoteItemData.getNoteType(c) == Notes.TYPE_NOTE) {
                    mNotesCount++;
                }
            } else {
                Log.e(TAG, "Invalid cursor");
                return;
            }
        }
    }
}
