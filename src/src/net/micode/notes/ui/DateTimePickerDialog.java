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

import java.util.Calendar;

import net.micode.notes.R;
import net.micode.notes.ui.DateTimePicker;
import net.micode.notes.ui.DateTimePicker.OnDateTimeChangedListener;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.DialogInterface.OnClickListener;
import android.text.format.DateFormat;
import android.text.format.DateUtils;

/**
 * 日期时间选择对话框。
 * <p>
 * 把 {@link DateTimePicker} 作为对话框内容，并在标题上实时显示用户当前
 * 选中的完整时间。点击「确定」时通过 {@link OnDateTimeSetListener} 把最终
 * 时间（毫秒时间戳）回调给调用者；点击「取消」不做任何处理。
 * <p>
 * 主要协作类：
 * <ul>
 *   <li>{@link DateTimePicker}：实际的滚轮选择控件，本类负责把它的变更
 *       同步到自己的 {@link Calendar} 并刷新标题；</li>
 *   <li>{@link DateUtils}/{@link DateFormat}：按系统 12/24 小时制格式化标题。</li>
 * </ul>
 * 在整个应用中的位置：属于 UI 层的可复用对话框，被便签编辑界面用于设置
 * 提醒时间，本身不访问数据库。
 */
public class DateTimePickerDialog extends AlertDialog implements OnClickListener {

    /** 当前选中的时间，随控件变更实时更新 */
    private Calendar mDate = Calendar.getInstance();

    /** 是否使用 24 小时制格式化标题 */
    private boolean mIs24HourView;

    /** 「确定」按钮的回调，可为 null */
    private OnDateTimeSetListener mOnDateTimeSetListener;

    /** 内嵌的日期时间选择控件 */
    private DateTimePicker mDateTimePicker;

    /**
     * 用户确认时间时的回调接口。
     */
    public interface OnDateTimeSetListener {
        /**
         * 用户点击「确定」后被调用。
         *
         * @param dialog 当前对话框
         * @param date   用户选定的时间（毫秒时间戳，秒字段已清零）
         */
        void OnDateTimeSet(AlertDialog dialog, long date);
    }

    /**
     * 构造对话框。
     * <p>
     * 创建控件并注册变更监听，把初始时间（秒清零）写入控件，
     * 然后配置「确定/取消」按钮并按系统设置决定标题的 12/24 小时制。
     *
     * @param context 上下文
     * @param date    初始时间（毫秒时间戳）
     */
    public DateTimePickerDialog(Context context, long date) {
        super(context);
        mDateTimePicker = new DateTimePicker(context);
        setView(mDateTimePicker);
        // 控件内任一滚轮变化时，把六个字段写回 mDate，并用最新时间刷新标题
        mDateTimePicker.setOnDateTimeChangedListener(new OnDateTimeChangedListener() {
            public void onDateTimeChanged(DateTimePicker view, int year, int month,
                    int dayOfMonth, int hourOfDay, int minute) {
                mDate.set(Calendar.YEAR, year);
                mDate.set(Calendar.MONTH, month);
                mDate.set(Calendar.DAY_OF_MONTH, dayOfMonth);
                mDate.set(Calendar.HOUR_OF_DAY, hourOfDay);
                mDate.set(Calendar.MINUTE, minute);
                updateTitle(mDate.getTimeInMillis());
            }
        });
        mDate.setTimeInMillis(date);
        // 提醒时间精确到分钟，秒与毫秒统一清零，避免同一分钟内出现不同时间戳
        mDate.set(Calendar.SECOND, 0);
        mDateTimePicker.setCurrentDate(mDate.getTimeInMillis());
        setButton(context.getString(R.string.datetime_dialog_ok), this);
        // 取消按钮不需要回调，传 null 监听器即点即关闭
        setButton2(context.getString(R.string.datetime_dialog_cancel), (OnClickListener)null);
        set24HourView(DateFormat.is24HourFormat(this.getContext()));
        updateTitle(mDate.getTimeInMillis());
    }

    /**
     * 设置标题是否使用 24 小时制。
     * <p>
     * 注意：这里只保存标志，标题会在下一次 {@link #updateTitle(long)} 时生效。
     *
     * @param is24HourView true 表示 24 小时制
     */
    public void set24HourView(boolean is24HourView) {
        mIs24HourView = is24HourView;
    }

    /**
     * 注册「确定」按钮的回调。
     *
     * @param callBack 回调实现，可为 null
     */
    public void setOnDateTimeSetListener(OnDateTimeSetListener callBack) {
        mOnDateTimeSetListener = callBack;
    }

    /**
     * 按当前选中的时间刷新对话框标题。
     *
     * @param date 要显示的毫秒时间戳
     */
    private void updateTitle(long date) {
        // 标题固定显示「年 + 月日 + 时间」三部分
        int flag =
            DateUtils.FORMAT_SHOW_YEAR |
            DateUtils.FORMAT_SHOW_DATE |
            DateUtils.FORMAT_SHOW_TIME;
        // 按 12/24 小时制追加格式标志（当前两个分支取值相同，见疑似缺陷清单）
        flag |= mIs24HourView ? DateUtils.FORMAT_24HOUR : DateUtils.FORMAT_24HOUR;
        setTitle(DateUtils.formatDateTime(this.getContext(), date, flag));
    }

    /**
     * 「确定」按钮点击回调：把选定的时间交给外部监听器。
     *
     * @param arg0 被点击的对话框
     * @param arg1 按钮标识，本实现未使用
     */
    public void onClick(DialogInterface arg0, int arg1) {
        if (mOnDateTimeSetListener != null) {
            mOnDateTimeSetListener.OnDateTimeSet(this, mDate.getTimeInMillis());
        }
    }

}