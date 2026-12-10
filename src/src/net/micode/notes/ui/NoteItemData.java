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
import android.text.TextUtils;

import net.micode.notes.data.Contact;
import net.micode.notes.data.Notes;
import net.micode.notes.data.Notes.NoteColumns;
import net.micode.notes.tool.DataUtils;


/**
 * 便签列表项的数据模型。
 * <p>
 * 该类把底层数据库查询返回的一行 {@link Cursor} 数据封装成便于使用的 Java 对象，
 * 供列表适配器 {@link NotesListAdapter} 与列表项视图 {@link NotesListItem} 使用。
 * 它同时记录当前项在列表中的位置信息（首项/末项/唯一项等），以便列表项据此选择
 * 圆角、分割线等背景资源。
 * </p>
 */
public class NoteItemData {
    /**
     * 从便签表（notes 表）中需要查询的列集合。
     * 列顺序与下方各 *_COLUMN 下标常量一一对应，构造时按固定下标取值。
     */
    static final String [] PROJECTION = new String [] {
        NoteColumns.ID,
        NoteColumns.ALERTED_DATE,
        NoteColumns.BG_COLOR_ID,
        NoteColumns.CREATED_DATE,
        NoteColumns.HAS_ATTACHMENT,
        NoteColumns.MODIFIED_DATE,
        NoteColumns.NOTES_COUNT,
        NoteColumns.PARENT_ID,
        NoteColumns.SNIPPET,
        NoteColumns.TYPE,
        NoteColumns.WIDGET_ID,
        NoteColumns.WIDGET_TYPE,
    };

    // 以下常量表示 PROJECTION 中各列在 Cursor 中的下标位置，供构造方法按位取值。
    private static final int ID_COLUMN                    = 0;
    private static final int ALERTED_DATE_COLUMN          = 1;
    private static final int BG_COLOR_ID_COLUMN           = 2;
    private static final int CREATED_DATE_COLUMN          = 3;
    private static final int HAS_ATTACHMENT_COLUMN        = 4;
    private static final int MODIFIED_DATE_COLUMN         = 5;
    private static final int NOTES_COUNT_COLUMN           = 6;
    private static final int PARENT_ID_COLUMN             = 7;
    private static final int SNIPPET_COLUMN               = 8;
    private static final int TYPE_COLUMN                  = 9;
    private static final int WIDGET_ID_COLUMN             = 10;
    private static final int WIDGET_TYPE_COLUMN           = 11;

    // 便签本身的属性字段，均直接对应数据库查询结果中的一列。
    private long mId;
    private long mAlertDate;
    private int mBgColorId;
    private long mCreatedDate;
    private boolean mHasAttachment;
    private long mModifiedDate;
    private int mNotesCount;
    private long mParentId;
    private String mSnippet;
    private int mType;
    private int mWidgetId;
    private int mWidgetType;
    // 仅当该便签属于通话记录文件夹时才有效：来电号码与联系人显示名。
    private String mName;
    private String mPhoneNumber;

    // 该条目在列表中的位置标记，用于决定列表项背景样式（首/末/唯一/紧跟文件夹等）。
    private boolean mIsLastItem;
    private boolean mIsFirstItem;
    private boolean mIsOnlyOneItem;
    private boolean mIsOneNoteFollowingFolder;
    private boolean mIsMultiNotesFollowingFolder;

    /**
     * 根据 Cursor 当前行构造一条列表项数据。
     * <p>
     * 读取 {@link #PROJECTION} 中各列的值；若该便签属于通话记录文件夹，
     * 还会额外查询来电号码并解析联系人名称。最后调用 {@link #checkPostion(Cursor)}
     * 计算列表位置标记。
     * </p>
     *
     * @param context 上下文，用于访问 ContentResolver 查询通话信息
     * @param cursor  指向便签表某一行的游标，需已定位到有效行
     */
    public NoteItemData(Context context, Cursor cursor) {
        mId = cursor.getLong(ID_COLUMN);
        mAlertDate = cursor.getLong(ALERTED_DATE_COLUMN);
        mBgColorId = cursor.getInt(BG_COLOR_ID_COLUMN);
        mCreatedDate = cursor.getLong(CREATED_DATE_COLUMN);
        mHasAttachment = (cursor.getInt(HAS_ATTACHMENT_COLUMN) > 0) ? true : false;
        mModifiedDate = cursor.getLong(MODIFIED_DATE_COLUMN);
        mNotesCount = cursor.getInt(NOTES_COUNT_COLUMN);
        mParentId = cursor.getLong(PARENT_ID_COLUMN);
        mSnippet = cursor.getString(SNIPPET_COLUMN);
        // 摘要文本中可能残留待办勾选标记（已勾/未勾），展示前先去掉。
        mSnippet = mSnippet.replace(NoteEditActivity.TAG_CHECKED, "").replace(
                NoteEditActivity.TAG_UNCHECKED, "");
        mType = cursor.getInt(TYPE_COLUMN);
        mWidgetId = cursor.getInt(WIDGET_ID_COLUMN);
        mWidgetType = cursor.getInt(WIDGET_TYPE_COLUMN);

        mPhoneNumber = "";
        // 通话记录文件夹下的条目需要展示来电号码及联系人名称。
        if (mParentId == Notes.ID_CALL_RECORD_FOLDER) {
            mPhoneNumber = DataUtils.getCallNumberByNoteId(context.getContentResolver(), mId);
            if (!TextUtils.isEmpty(mPhoneNumber)) {
                mName = Contact.getContact(context, mPhoneNumber);
                // 查不到联系人时退回显示号码本身。
                if (mName == null) {
                    mName = mPhoneNumber;
                }
            }
        }

        // 非通话记录条目统一将名称置为空串，避免后续判空。
        if (mName == null) {
            mName = "";
        }
        checkPostion(cursor);
    }

    /**
     * 计算当前条目在列表中的位置标记。
     * <p>
     * 除了记录首项、末项、唯一项外，还会临时把游标上移一行判断前一项是否为文件夹，
     * 从而区分"紧随文件夹之后的单个便签"与"紧随文件夹之后的多个便签"，
     * 用于列表项背景的圆角拼接。方法结束后游标会恢复原位置。
     * </p>
     *
     * @param cursor 当前行所在的游标
     * @throws IllegalStateException 当游标上移后无法再移回原位置时抛出
     */
    private void checkPostion(Cursor cursor) {
        mIsLastItem = cursor.isLast() ? true : false;
        mIsFirstItem = cursor.isFirst() ? true : false;
        mIsOnlyOneItem = (cursor.getCount() == 1);
        mIsMultiNotesFollowingFolder = false;
        mIsOneNoteFollowingFolder = false;

        if (mType == Notes.TYPE_NOTE && !mIsFirstItem) {
            int position = cursor.getPosition();
            // 临时把游标移到上一行，查看紧邻的前一项是否为文件夹。
            if (cursor.moveToPrevious()) {
                if (cursor.getInt(TYPE_COLUMN) == Notes.TYPE_FOLDER
                        || cursor.getInt(TYPE_COLUMN) == Notes.TYPE_SYSTEM) {
                    // 若当前项之后还有其它项则为"多个便签跟随文件夹"，否则为"单个便签跟随文件夹"。
                    if (cursor.getCount() > (position + 1)) {
                        mIsMultiNotesFollowingFolder = true;
                    } else {
                        mIsOneNoteFollowingFolder = true;
                    }
                }
                // 恢复游标到原来的行；理论上必然成功，否则说明游标状态异常。
                if (!cursor.moveToNext()) {
                    throw new IllegalStateException("cursor move to previous but can't move back");
                }
            }
        }
    }

    /** 是否为本文件夹后紧随的唯一个便签（用于选择圆角背景）。 */
    public boolean isOneFollowingFolder() {
        return mIsOneNoteFollowingFolder;
    }

    /** 是否为本文件夹后紧随的多个便签之一。 */
    public boolean isMultiFollowingFolder() {
        return mIsMultiNotesFollowingFolder;
    }

    /** 是否为列表中的最后一项。 */
    public boolean isLast() {
        return mIsLastItem;
    }

    /** 获取来电联系人显示名（非通话记录条目返回空串）。 */
    public String getCallName() {
        return mName;
    }

    /** 是否为列表中的第一项。 */
    public boolean isFirst() {
        return mIsFirstItem;
    }

    /** 是否为列表中的唯一一项。 */
    public boolean isSingle() {
        return mIsOnlyOneItem;
    }

    /** 获取便签 ID。 */
    public long getId() {
        return mId;
    }

    /** 获取提醒时间戳（毫秒），无提醒时为 0。 */
    public long getAlertDate() {
        return mAlertDate;
    }

    /** 获取创建时间戳（毫秒）。 */
    public long getCreatedDate() {
        return mCreatedDate;
    }

    /** 是否包含附件。 */
    public boolean hasAttachment() {
        return mHasAttachment;
    }

    /** 获取最后修改时间戳（毫秒）。 */
    public long getModifiedDate() {
        return mModifiedDate;
    }

    /** 获取背景颜色 ID（对应 {@link net.micode.notes.tool.ResourceParser} 中的颜色常量）。 */
    public int getBgColorId() {
        return mBgColorId;
    }

    /** 获取父文件夹 ID。 */
    public long getParentId() {
        return mParentId;
    }

    /** 获取文件夹内的便签数量。 */
    public int getNotesCount() {
        return mNotesCount;
    }

    /** 获取所属文件夹 ID（与 {@link #getParentId()} 返回值相同）。 */
    public long getFolderId () {
        return mParentId;
    }

    /** 获取便签类型（{@link Notes#TYPE_NOTE}、{@link Notes#TYPE_FOLDER} 等）。 */
    public int getType() {
        return mType;
    }

    /** 获取桌面小部件类型。 */
    public int getWidgetType() {
        return mWidgetType;
    }

    /** 获取桌面小部件 ID。 */
    public int getWidgetId() {
        return mWidgetId;
    }

    /** 获取便签摘要文本。 */
    public String getSnippet() {
        return mSnippet;
    }

    /** 是否设置了提醒（提醒时间大于 0）。 */
    public boolean hasAlert() {
        return (mAlertDate > 0);
    }

    /** 是否为一条有效的通话记录（属于通话记录文件夹且号码非空）。 */
    public boolean isCallRecord() {
        return (mParentId == Notes.ID_CALL_RECORD_FOLDER && !TextUtils.isEmpty(mPhoneNumber));
    }

    /**
     * 从游标当前行读取便签类型。
     *
     * @param cursor 指向便签表某行的游标
     * @return 便签类型常量
     */
    public static int getNoteType(Cursor cursor) {
        return cursor.getInt(TYPE_COLUMN);
    }
}
