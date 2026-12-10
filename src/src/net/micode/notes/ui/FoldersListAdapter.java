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
import android.view.View;
import android.view.ViewGroup;
import android.widget.CursorAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;

import net.micode.notes.R;
import net.micode.notes.data.Notes;
import net.micode.notes.data.Notes.NoteColumns;


/**
 * 文件夹（便签分类）列表适配器。
 * <p>
 * 以 {@link Cursor} 为数据源，把便签库中的「文件夹」记录渲染成列表项，
 * 供「移动便签」等界面选择目标文件夹。每个列表项只显示文件夹名称；
 * 根文件夹（{@link Notes#ID_ROOT_FOLDER}）在数据库中并没有直观的名字，
 * 因此统一显示为「上一级文件夹」之类的固定文案。
 * <p>
 * 主要协作类：
 * <ul>
 *   <li>{@link CursorAdapter}：负责 Cursor 与视图的绑定、复用；</li>
 *   <li>{@link Notes}/{@link NoteColumns}：数据库列常量；</li>
 *   <li>{@link FolderListItem}：内部定义的列表项视图。</li>
 * </ul>
 * 在整个应用中的位置：属于 UI 层的数据适配器，本身不发 SQL，
 * 查询由调用方传入 Cursor。
 */
public class FoldersListAdapter extends CursorAdapter {
    /** 查询所需列：文件夹 ID 与名称（名称实际存放在便签的 SNIPPET 列） */
    public static final String [] PROJECTION = {
        NoteColumns.ID,
        NoteColumns.SNIPPET
    };

    /** PROJECTION 中 ID 列的下标 */
    public static final int ID_COLUMN   = 0;

    /** PROJECTION 中名称列的下标 */
    public static final int NAME_COLUMN = 1;

    /**
     * 构造适配器。
     *
     * @param context 上下文
     * @param c       已查询好的文件夹 Cursor
     */
    public FoldersListAdapter(Context context, Cursor c) {
        super(context, c);
        // TODO Auto-generated constructor stub
    }

    /**
     * 创建列表项的视图。
     * <p>
     * 不使用 XML 复用机制，而是每次都 new 一个内部定义的 {@link FolderListItem}。
     *
     * @param context 上下文
     * @param cursor  指向该位置数据的游标（此处未使用）
     * @param parent  父容器
     * @return 新建的列表项视图
     */
    @Override
    public View newView(Context context, Cursor cursor, ViewGroup parent) {
        return new FolderListItem(context);
    }

    /**
     * 把游标当前行的数据绑定到列表项视图上。
     *
     * @param view    由 {@link #newView} 创建的视图（可能是复用的）
     * @param context 上下文
     * @param cursor  指向当前行数据的游标
     */
    @Override
    public void bindView(View view, Context context, Cursor cursor) {
        if (view instanceof FolderListItem) {
            // 根文件夹没有真实名称，改用「上一级文件夹」文案；其余显示 SNIPPET 中的文件夹名
            String folderName = (cursor.getLong(ID_COLUMN) == Notes.ID_ROOT_FOLDER) ? context
                    .getString(R.string.menu_move_parent_folder) : cursor.getString(NAME_COLUMN);
            ((FolderListItem) view).bind(folderName);
        }
    }

    /**
     * 获取指定位置对应的文件夹显示名称。
     * <p>
     * 逻辑与 {@link #bindView} 一致，供需要单取名称的调用方使用。
     *
     * @param context  上下文，用于取字符串资源
     * @param position 列表位置
     * @return 文件夹名称（根文件夹返回固定文案）
     */
    public String getFolderName(Context context, int position) {
        Cursor cursor = (Cursor) getItem(position);
        return (cursor.getLong(ID_COLUMN) == Notes.ID_ROOT_FOLDER) ? context
                .getString(R.string.menu_move_parent_folder) : cursor.getString(NAME_COLUMN);
    }

    /**
     * 文件夹列表项视图：一行文字，显示文件夹名称。
     */
    private class FolderListItem extends LinearLayout {
        /** 显示文件夹名称的文本框 */
        private TextView mName;

        /**
         * 构造列表项：加载布局并取得文本框引用。
         *
         * @param context 上下文
         */
        public FolderListItem(Context context) {
            super(context);
            inflate(context, R.layout.folder_list_item, this);
            mName = (TextView) findViewById(R.id.tv_folder_name);
        }

        /**
         * 设置列表项显示的文字。
         *
         * @param name 文件夹名称
         */
        public void bind(String name) {
            mName.setText(name);
        }
    }

}
