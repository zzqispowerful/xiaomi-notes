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
import android.text.format.DateUtils;
import android.view.View;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import net.micode.notes.R;
import net.micode.notes.data.Notes;
import net.micode.notes.tool.DataUtils;
import net.micode.notes.tool.ResourceParser.NoteItemBgResources;


/**
 * 便签列表中的单个列表项视图。
 * <p>
 * 继承自 {@link LinearLayout}，布局来自 {@code R.layout.note_item}。
 * 它持有标题、时间、提醒图标、来电联系人名称和复选框等子控件，
 * 通过 {@link #bind(Context, NoteItemData, boolean, boolean)} 把
 * {@link NoteItemData} 的数据填充到界面上。由适配器 {@link NotesListAdapter} 创建与复用。
 * </p>
 */
public class NotesListItem extends LinearLayout {
    // 提醒图标（闹钟或通话记录图标）。
    private ImageView mAlert;
    // 便签标题/摘要文本。
    private TextView mTitle;
    // 最后修改时间文本。
    private TextView mTime;
    // 来电联系人名称（仅通话记录条目显示）。
    private TextView mCallName;
    // 当前绑定的数据模型。
    private NoteItemData mItemData;
    // 多选模式下的复选框。
    private CheckBox mCheckBox;

    /**
     * 构造列表项并初始化各子控件。
     *
     * @param context 上下文
     */
    public NotesListItem(Context context) {
        super(context);
        // 加载列表项布局并挂载到自身。
        inflate(context, R.layout.note_item, this);
        mAlert = (ImageView) findViewById(R.id.iv_alert_icon);
        mTitle = (TextView) findViewById(R.id.tv_title);
        mTime = (TextView) findViewById(R.id.tv_time);
        mCallName = (TextView) findViewById(R.id.tv_name);
        mCheckBox = (CheckBox) findViewById(android.R.id.checkbox);
    }

    /**
     * 将数据模型绑定到列表项界面。
     * <p>
     * 根据条目类型（通话记录文件夹、通话记录条目、普通文件夹、普通便签）
     * 分别设置标题、提醒图标、联系人名称等，最后刷新时间与背景。
     * </p>
     *
     * @param context    上下文
     * @param data       列表项数据
     * @param choiceMode 是否处于多选模式
     * @param checked    当前项是否被选中
     */
    public void bind(Context context, NoteItemData data, boolean choiceMode, boolean checked) {
        // 仅便签类型条目在多选模式下显示复选框，文件夹不参与多选。
        if (choiceMode && data.getType() == Notes.TYPE_NOTE) {
            mCheckBox.setVisibility(View.VISIBLE);
            mCheckBox.setChecked(checked);
        } else {
            mCheckBox.setVisibility(View.GONE);
        }

        mItemData = data;
        // 情况一：当前条目是"通话记录"文件夹本身。
        if (data.getId() == Notes.ID_CALL_RECORD_FOLDER) {
            mCallName.setVisibility(View.GONE);
            mAlert.setVisibility(View.VISIBLE);
            mTitle.setTextAppearance(context, R.style.TextAppearancePrimaryItem);
            mTitle.setText(context.getString(R.string.call_record_folder_name)
                    + context.getString(R.string.format_folder_files_count, data.getNotesCount()));
            mAlert.setImageResource(R.drawable.call_record);
        } else if (data.getParentId() == Notes.ID_CALL_RECORD_FOLDER) {
            // 情况二：当前条目是通话记录文件夹下的一条记录。
            mCallName.setVisibility(View.VISIBLE);
            mCallName.setText(data.getCallName());
            mTitle.setTextAppearance(context,R.style.TextAppearanceSecondaryItem);
            mTitle.setText(DataUtils.getFormattedSnippet(data.getSnippet()));
            // 有提醒则显示闹钟图标，否则隐藏。
            if (data.hasAlert()) {
                mAlert.setImageResource(R.drawable.clock);
                mAlert.setVisibility(View.VISIBLE);
            } else {
                mAlert.setVisibility(View.GONE);
            }
        } else {
            // 情况三：普通文件夹或普通便签。
            mCallName.setVisibility(View.GONE);
            mTitle.setTextAppearance(context, R.style.TextAppearancePrimaryItem);

            if (data.getType() == Notes.TYPE_FOLDER) {
                // 文件夹显示名称加子项数量。
                mTitle.setText(data.getSnippet()
                        + context.getString(R.string.format_folder_files_count,
                                data.getNotesCount()));
                mAlert.setVisibility(View.GONE);
            } else {
                // 普通便签显示单行摘要。
                mTitle.setText(DataUtils.getFormattedSnippet(data.getSnippet()));
                if (data.hasAlert()) {
                    mAlert.setImageResource(R.drawable.clock);
                    mAlert.setVisibility(View.VISIBLE);
                } else {
                    mAlert.setVisibility(View.GONE);
                }
            }
        }
        // 显示相对于当前时间的"最后修改时间"。
        mTime.setText(DateUtils.getRelativeTimeSpanString(data.getModifiedDate()));

        setBackground(data);
    }

    /**
     * 根据条目在列表中的位置和背景色设置列表项背景资源。
     * <p>
     * 便签会根据首/末/唯一/紧跟文件夹等位置选择不同圆角背景，文件夹则使用统一的文件夹背景。
     * </p>
     *
     * @param data 列表项数据
     */
    private void setBackground(NoteItemData data) {
        int id = data.getBgColorId();
        if (data.getType() == Notes.TYPE_NOTE) {
            // 唯一项或紧随文件夹的单项：上下均圆角。
            if (data.isSingle() || data.isOneFollowingFolder()) {
                setBackgroundResource(NoteItemBgResources.getNoteBgSingleRes(id));
            } else if (data.isLast()) {
                // 最后一项：仅底部圆角。
                setBackgroundResource(NoteItemBgResources.getNoteBgLastRes(id));
            } else if (data.isFirst() || data.isMultiFollowingFolder()) {
                // 第一项或紧跟文件夹后的多项之一：仅顶部圆角。
                setBackgroundResource(NoteItemBgResources.getNoteBgFirstRes(id));
            } else {
                // 中间项：无圆角。
                setBackgroundResource(NoteItemBgResources.getNoteBgNormalRes(id));
            }
        } else {
            setBackgroundResource(NoteItemBgResources.getFolderBgRes());
        }
    }

    /**
     * 获取当前绑定的数据模型。
     *
     * @return 列表项数据
     */
    public NoteItemData getItemData() {
        return mItemData;
    }
}
