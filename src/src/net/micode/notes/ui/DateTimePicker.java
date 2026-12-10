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

import java.text.DateFormatSymbols;
import java.util.Calendar;

import net.micode.notes.R;


import android.content.Context;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.NumberPicker;

/**
 * 日期时间选择控件（自定义组合控件）。
 * <p>
 * 内部由四个 {@link NumberPicker} 组成：日期（显示「月.日 星期几」共 7 天）、
 * 小时、分钟、上午/下午。控件持有一个 {@link Calendar} 作为唯一的真实时间状态，
 * 所有滚轮的显示值都从该 Calendar 派生；用户拨动滚轮时反过来修改 Calendar，
 * 再通过 {@link OnDateTimeChangedListener} 通知外部（{@link DateTimePickerDialog}）。
 * <p>
 * 关键设计：
 * <ul>
 *   <li>日期滚轮只展示以当前选中日为中心的 7 天窗口，滚动到边界时通过
 *       {@code mDate.add(DAY_OF_YEAR, delta)} 平移整个窗口，实现「无限」日期滚动；</li>
 *   <li>12 小时制下小时/AM-PM 与日期存在跨天联动（11 点 → 12 点会切换上下午并跨天）；</li>
 *   <li>{@code mInitialising} 用于抑制初始化阶段的回调，避免构造过程中触发外部监听。</li>
 * </ul>
 * 在整个应用中的位置：属于 UI 层的通用控件，被 {@link DateTimePickerDialog}
 * 包裹成对话框，用于便签提醒时间的设置，不直接操作数据库。
 */
public class DateTimePicker extends FrameLayout {

    /** 控件默认是否可用 */
    private static final boolean DEFAULT_ENABLE_STATE = true;

    /** 半天的小时数，用于 12 小时制与 24 小时制之间的换算 */
    private static final int HOURS_IN_HALF_DAY = 12;

    /** 一天的小时数，用于 24 小时制下 23 → 0 的跨天判断 */
    private static final int HOURS_IN_ALL_DAY = 24;

    /** 日期滚轮展示的天数（一周） */
    private static final int DAYS_IN_ALL_WEEK = 7;

    /** 日期滚轮的最小下标 */
    private static final int DATE_SPINNER_MIN_VAL = 0;

    /** 日期滚轮的最大下标 */
    private static final int DATE_SPINNER_MAX_VAL = DAYS_IN_ALL_WEEK - 1;

    /** 24 小时制下小时滚轮的最小值（0 点） */
    private static final int HOUR_SPINNER_MIN_VAL_24_HOUR_VIEW = 0;

    /** 24 小时制下小时滚轮的最大值（23 点） */
    private static final int HOUR_SPINNER_MAX_VAL_24_HOUR_VIEW = 23;

    /** 12 小时制下小时滚轮的最小值（1 点） */
    private static final int HOUR_SPINNER_MIN_VAL_12_HOUR_VIEW = 1;

    /** 12 小时制下小时滚轮的最大值（12 点） */
    private static final int HOUR_SPINNER_MAX_VAL_12_HOUR_VIEW = 12;

    /** 分钟滚轮的最小值 */
    private static final int MINUT_SPINNER_MIN_VAL = 0;

    /** 分钟滚轮的最大值 */
    private static final int MINUT_SPINNER_MAX_VAL = 59;

    /** 上午/下午滚轮的最小值（对应 Calendar.AM） */
    private static final int AMPM_SPINNER_MIN_VAL = 0;

    /** 上午/下午滚轮的最大值（对应 Calendar.PM） */
    private static final int AMPM_SPINNER_MAX_VAL = 1;

    /** 日期滚轮：显示当前选中日前后共 7 天的日期文本 */
    private final NumberPicker mDateSpinner;

    /** 小时滚轮：12 小时制显示 1~12，24 小时制显示 0~23 */
    private final NumberPicker mHourSpinner;

    /** 分钟滚轮：显示 0~59 */
    private final NumberPicker mMinuteSpinner;

    /** 上午/下午滚轮：仅 12 小时制下可见 */
    private final NumberPicker mAmPmSpinner;

    /** 控件唯一的时间状态，所有滚轮的显示值都由它派生 */
    private Calendar mDate;

    /** 日期滚轮当前展示的 7 个日期字符串 */
    private String[] mDateDisplayValues = new String[DAYS_IN_ALL_WEEK];

    /** 当前是否处于上午；仅 12 小时制下有意义 */
    private boolean mIsAm;

    /** 是否使用 24 小时制显示 */
    private boolean mIs24HourView;

    /** 控件当前是否可用（与 View 的 enabled 状态同步） */
    private boolean mIsEnabled = DEFAULT_ENABLE_STATE;

    /** 是否正在初始化：为 true 时不对外发出时间变更回调，避免构造过程中误触发 */
    private boolean mInitialising;

    /** 外部注册的时间变更监听器，可为 null */
    private OnDateTimeChangedListener mOnDateTimeChangedListener;

    /**
     * 日期滚轮的值变化监听：滚动一天就平移 Calendar 的 DAY_OF_YEAR，
     * 随后刷新 7 天显示内容并通知外部。
     */
    private NumberPicker.OnValueChangeListener mOnDateChangedListener = new NumberPicker.OnValueChangeListener() {
        @Override
        public void onValueChange(NumberPicker picker, int oldVal, int newVal) {
            mDate.add(Calendar.DAY_OF_YEAR, newVal - oldVal);
            updateDateControl();
            onDateTimeChanged();
        }
    };

    /**
     * 小时滚轮的值变化监听。
     * <p>
     * 处理两类边界：
     * <ul>
     *   <li>12 小时制：11↔12 点跨越上下午边界时，需要翻转 AM/PM，
     *       并在方向上相应地把日期加一天或减一天；</li>
     *   <li>24 小时制：23→0 或 0→23 跨越午夜时，日期相应加减一天。</li>
     * </ul>
     */
    private NumberPicker.OnValueChangeListener mOnHourChangedListener = new NumberPicker.OnValueChangeListener() {
        @Override
        public void onValueChange(NumberPicker picker, int oldVal, int newVal) {
            boolean isDateChanged = false;
            Calendar cal = Calendar.getInstance();
            if (!mIs24HourView) {
                // PM 下从 11 点拨到 12 点：实际进入次日 0 点，日期 +1
                if (!mIsAm && oldVal == HOURS_IN_HALF_DAY - 1 && newVal == HOURS_IN_HALF_DAY) {
                    cal.setTimeInMillis(mDate.getTimeInMillis());
                    cal.add(Calendar.DAY_OF_YEAR, 1);
                    isDateChanged = true;
                // AM 下从 12 点拨到 11 点：实际回到前一日 23 点，日期 -1
                } else if (mIsAm && oldVal == HOURS_IN_HALF_DAY && newVal == HOURS_IN_HALF_DAY - 1) {
                    cal.setTimeInMillis(mDate.getTimeInMillis());
                    cal.add(Calendar.DAY_OF_YEAR, -1);
                    isDateChanged = true;
                }
                // 11↔12 之间切换时同时翻转上午/下午标志并刷新滚轮显示
                if (oldVal == HOURS_IN_HALF_DAY - 1 && newVal == HOURS_IN_HALF_DAY ||
                        oldVal == HOURS_IN_HALF_DAY && newVal == HOURS_IN_HALF_DAY - 1) {
                    mIsAm = !mIsAm;
                    updateAmPmControl();
                }
            } else {
                // 24 小时制：23 → 0 表示跨到次日
                if (oldVal == HOURS_IN_ALL_DAY - 1 && newVal == 0) {
                    cal.setTimeInMillis(mDate.getTimeInMillis());
                    cal.add(Calendar.DAY_OF_YEAR, 1);
                    isDateChanged = true;
                // 0 → 23 表示退到前一日
                } else if (oldVal == 0 && newVal == HOURS_IN_ALL_DAY - 1) {
                    cal.setTimeInMillis(mDate.getTimeInMillis());
                    cal.add(Calendar.DAY_OF_YEAR, -1);
                    isDateChanged = true;
                }
            }
            // 滚轮显示值取模 12 得到 12 小时制的小时，再加 12（若为下午）还原成 24 小时制
            int newHour = mHourSpinner.getValue() % HOURS_IN_HALF_DAY + (mIsAm ? 0 : HOURS_IN_HALF_DAY);
            mDate.set(Calendar.HOUR_OF_DAY, newHour);
            onDateTimeChanged();
            if (isDateChanged) {
                // 跨天后同步 Calendar 的日期字段（同时会触发日期滚轮刷新）
                setCurrentYear(cal.get(Calendar.YEAR));
                setCurrentMonth(cal.get(Calendar.MONTH));
                setCurrentDay(cal.get(Calendar.DAY_OF_MONTH));
            }
        }
    };

    /**
     * 分钟滚轮的值变化监听。
     * <p>
     * 除正常写入分钟外，还处理 59↔0 的回绕：越过 59 分视为进入下一小时
     * （offset 为 +1），越过 0 分视为退到上一小时（offset 为 -1），
     * 并相应地调整小时与 AM/PM 显示。
     */
    private NumberPicker.OnValueChangeListener mOnMinuteChangedListener = new NumberPicker.OnValueChangeListener() {
        @Override
        public void onValueChange(NumberPicker picker, int oldVal, int newVal) {
            int minValue = mMinuteSpinner.getMinValue();
            int maxValue = mMinuteSpinner.getMaxValue();
            int offset = 0;
            // 59 → 0：分钟向前回绕，小时 +1
            if (oldVal == maxValue && newVal == minValue) {
                offset += 1;
            // 0 → 59：分钟向后回绕，小时 -1
            } else if (oldVal == minValue && newVal == maxValue) {
                offset -= 1;
            }
            if (offset != 0) {
                mDate.add(Calendar.HOUR_OF_DAY, offset);
                mHourSpinner.setValue(getCurrentHour());
                updateDateControl();
                // 小时变化可能跨过中午，需要同步上午/下午滚轮
                int newHour = getCurrentHourOfDay();
                if (newHour >= HOURS_IN_HALF_DAY) {
                    mIsAm = false;
                    updateAmPmControl();
                } else {
                    mIsAm = true;
                    updateAmPmControl();
                }
            }
            mDate.set(Calendar.MINUTE, newVal);
            onDateTimeChanged();
        }
    };

    /**
     * 上午/下午滚轮的值变化监听：翻转 AM/PM 标志，并把 Calendar 的小时数
     * 加减 12，使真实时间跟随用户选择。
     */
    private NumberPicker.OnValueChangeListener mOnAmPmChangedListener = new NumberPicker.OnValueChangeListener() {
        @Override
        public void onValueChange(NumberPicker picker, int oldVal, int newVal) {
            mIsAm = !mIsAm;
            if (mIsAm) {
                mDate.add(Calendar.HOUR_OF_DAY, -HOURS_IN_HALF_DAY);
            } else {
                mDate.add(Calendar.HOUR_OF_DAY, HOURS_IN_HALF_DAY);
            }
            updateAmPmControl();
            onDateTimeChanged();
        }
    };

    /**
     * 时间变更回调接口，由外部实现以获取控件当前选中的完整时间。
     */
    public interface OnDateTimeChangedListener {
        /**
         * 控件内的日期或时间发生变化时被调用。
         *
         * @param view       发生变化的控件
         * @param year       年
         * @param month      月（遵循 Calendar 约定，0 表示一月）
         * @param dayOfMonth 日
         * @param hourOfDay  24 小时制的小时
         * @param minute     分钟
         */
        void onDateTimeChanged(DateTimePicker view, int year, int month,
                int dayOfMonth, int hourOfDay, int minute);
    }

    /**
     * 以「当前时刻」和系统默认的 12/24 小时制创建控件。
     *
     * @param context 上下文
     */
    public DateTimePicker(Context context) {
        this(context, System.currentTimeMillis());
    }

    /**
     * 以指定时刻和系统默认的 12/24 小时制创建控件。
     *
     * @param context 上下文
     * @param date    初始时间（毫秒时间戳）
     */
    public DateTimePicker(Context context, long date) {
        this(context, date, DateFormat.is24HourFormat(context));
    }

    /**
     * 完整构造方法：加载布局、初始化各滚轮并设为指定时间。
     *
     * @param context     上下文
     * @param date        初始时间（毫秒时间戳）
     * @param is24HourView 是否使用 24 小时制
     */
    public DateTimePicker(Context context, long date, boolean is24HourView) {
        super(context);
        mDate = Calendar.getInstance();
        // 初始化期间置位，抑制 setCurrentXxx 系列在构造过程中对外发回调
        mInitialising = true;
        // 先按当前时刻推断上午/下午，作为后续 12 小时制换算的基准
        mIsAm = getCurrentHourOfDay() >= HOURS_IN_HALF_DAY;
        inflate(context, R.layout.datetime_picker, this);

        mDateSpinner = (NumberPicker) findViewById(R.id.date);
        mDateSpinner.setMinValue(DATE_SPINNER_MIN_VAL);
        mDateSpinner.setMaxValue(DATE_SPINNER_MAX_VAL);
        mDateSpinner.setOnValueChangedListener(mOnDateChangedListener);

        mHourSpinner = (NumberPicker) findViewById(R.id.hour);
        mHourSpinner.setOnValueChangedListener(mOnHourChangedListener);
        mMinuteSpinner =  (NumberPicker) findViewById(R.id.minute);
        mMinuteSpinner.setMinValue(MINUT_SPINNER_MIN_VAL);
        mMinuteSpinner.setMaxValue(MINUT_SPINNER_MAX_VAL);
        // 长按分钟滚轮时的连续回调间隔（毫秒），避免滚动过快导致时间跳跃
        mMinuteSpinner.setOnLongPressUpdateInterval(100);
        mMinuteSpinner.setOnValueChangedListener(mOnMinuteChangedListener);

        // 上午/下午的显示文字取自本地化符号表（如「上午/下午」或「AM/PM」）
        String[] stringsForAmPm = new DateFormatSymbols().getAmPmStrings();
        mAmPmSpinner = (NumberPicker) findViewById(R.id.amPm);
        mAmPmSpinner.setMinValue(AMPM_SPINNER_MIN_VAL);
        mAmPmSpinner.setMaxValue(AMPM_SPINNER_MAX_VAL);
        mAmPmSpinner.setDisplayedValues(stringsForAmPm);
        mAmPmSpinner.setOnValueChangedListener(mOnAmPmChangedListener);

        // update controls to initial state
        updateDateControl();
        updateHourControl();
        updateAmPmControl();

        set24HourView(is24HourView);

        // set to current time
        setCurrentDate(date);

        setEnabled(isEnabled());

        // set the content descriptions
        // 初始化结束，此后用户操作才会触发外部回调
        mInitialising = false;
    }

    /**
     * 设置控件是否可用，同时同步内部各滚轮的可用状态。
     *
     * @param enabled true 表示可用
     */
    @Override
    public void setEnabled(boolean enabled) {
        if (mIsEnabled == enabled) {
            return;
        }
        super.setEnabled(enabled);
        mDateSpinner.setEnabled(enabled);
        mMinuteSpinner.setEnabled(enabled);
        mHourSpinner.setEnabled(enabled);
        mAmPmSpinner.setEnabled(enabled);
        mIsEnabled = enabled;
    }

    /**
     * 返回控件当前的可用状态。
     *
     * @return true 表示可用
     */
    @Override
    public boolean isEnabled() {
        return mIsEnabled;
    }

    /**
     * Get the current date in millis
     * <p>
     * 返回控件内部 {@link Calendar} 表示的时间（毫秒）。
     *
     * @return the current date in millis
     */
    public long getCurrentDateInTimeMillis() {
        return mDate.getTimeInMillis();
    }

    /**
     * Set the current date
     * <p>
     * 把毫秒时间戳拆成年/月/日/时/分，逐个写入对应字段。
     *
     * @param date The current date in millis
     */
    public void setCurrentDate(long date) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(date);
        setCurrentDate(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH),
                cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE));
    }

    /**
     * Set the current date
     * <p>
     * 注意 {@code month} 遵循 Calendar 的约定：0 表示一月。
     *
     * @param year The current year
     * @param month The current month
     * @param dayOfMonth The current dayOfMonth
     * @param hourOfDay The current hourOfDay
     * @param minute The current minute
     */
    public void setCurrentDate(int year, int month,
            int dayOfMonth, int hourOfDay, int minute) {
        // 依次设置各字段；每个 setter 内部都会刷新滚轮并发出一次变更回调
        setCurrentYear(year);
        setCurrentMonth(month);
        setCurrentDay(dayOfMonth);
        setCurrentHour(hourOfDay);
        setCurrentMinute(minute);
    }

    /**
     * Get current year
     * <p>
     * 返回当前选中的年份。
     *
     * @return The current year
     */
    public int getCurrentYear() {
        return mDate.get(Calendar.YEAR);
    }

    /**
     * Set current year
     * <p>
     * 若值未变化则直接返回，避免无意义地刷新控件与触发回调。
     *
     * @param year The current year
     */
    public void setCurrentYear(int year) {
        if (!mInitialising && year == getCurrentYear()) {
            return;
        }
        mDate.set(Calendar.YEAR, year);
        updateDateControl();
        onDateTimeChanged();
    }

    /**
     * Get current month in the year
     * <p>
     * 返回月份，取值 0~11（0 表示一月）。
     *
     * @return The current month in the year
     */
    public int getCurrentMonth() {
        return mDate.get(Calendar.MONTH);
    }

    /**
     * Set current month in the year
     *
     * @param month The month in the year
     *        取值 0~11，0 表示一月
     */
    public void setCurrentMonth(int month) {
        if (!mInitialising && month == getCurrentMonth()) {
            return;
        }
        mDate.set(Calendar.MONTH, month);
        updateDateControl();
        onDateTimeChanged();
    }

    /**
     * Get current day of the month
     *
     * @return The day of the month
     */
    public int getCurrentDay() {
        return mDate.get(Calendar.DAY_OF_MONTH);
    }

    /**
     * Set current day of the month
     *
     * @param dayOfMonth The day of the month
     */
    public void setCurrentDay(int dayOfMonth) {
        if (!mInitialising && dayOfMonth == getCurrentDay()) {
            return;
        }
        mDate.set(Calendar.DAY_OF_MONTH, dayOfMonth);
        updateDateControl();
        onDateTimeChanged();
    }

    /**
     * Get current hour in 24 hour mode, in the range (0~23)
     * <p>
     * 无论界面显示 12 小时制还是 24 小时制，返回值始终是 24 小时制。
     *
     * @return The current hour in 24 hour mode
     */
    public int getCurrentHourOfDay() {
        return mDate.get(Calendar.HOUR_OF_DAY);
    }

    /**
     * 把 24 小时制的小时换算成小时滚轮当前应显示的值。
     * <p>
     * 24 小时制下直接返回；12 小时制下：下午减 12，0 点显示为 12 点。
     *
     * @return 小时滚轮的显示值（12 小时制为 1~12，24 小时制为 0~23）
     */
    private int getCurrentHour() {
        if (mIs24HourView){
            return getCurrentHourOfDay();
        } else {
            int hour = getCurrentHourOfDay();
            if (hour > HOURS_IN_HALF_DAY) {
                return hour - HOURS_IN_HALF_DAY;
            } else {
                // 0 点与 12 点都显示为 12，需单独区分
                return hour == 0 ? HOURS_IN_HALF_DAY : hour;
            }
        }
    }

    /**
     * Set current hour in 24 hour mode, in the range (0~23)
     * <p>
     * 传入 24 小时制的小时；12 小时制显示模式下会据此同步 AM/PM 标志
     * 与小时滚轮的显示值。
     *
     * @param hourOfDay
     *        24 小时制的小时（0~23）
     */
    public void setCurrentHour(int hourOfDay) {
        if (!mInitialising && hourOfDay == getCurrentHourOfDay()) {
            return;
        }
        mDate.set(Calendar.HOUR_OF_DAY, hourOfDay);
        if (!mIs24HourView) {
            // 12 小时制：先根据 24 小时值判断上午/下午，再换算成滚轮显示值
            if (hourOfDay >= HOURS_IN_HALF_DAY) {
                mIsAm = false;
                if (hourOfDay > HOURS_IN_HALF_DAY) {
                    hourOfDay -= HOURS_IN_HALF_DAY;
                }
            } else {
                mIsAm = true;
                if (hourOfDay == 0) {
                    hourOfDay = HOURS_IN_HALF_DAY;
                }
            }
            updateAmPmControl();
        }
        mHourSpinner.setValue(hourOfDay);
        onDateTimeChanged();
    }

    /**
     * Get currentMinute
     *
     * @return The Current Minute
     */
    public int getCurrentMinute() {
        return mDate.get(Calendar.MINUTE);
    }

    /**
     * Set current minute
     * <p>
     * 只修改分钟字段；若分钟滚轮的值未变化则跳过后面的回调。
     *
     * @param minute 分钟（0~59）
     */
    public void setCurrentMinute(int minute) {
        if (!mInitialising && minute == getCurrentMinute()) {
            return;
        }
        // 先设置滚轮值（可能触发分钟滚轮的回绕逻辑），再写入 Calendar
        mMinuteSpinner.setValue(minute);
        mDate.set(Calendar.MINUTE, minute);
        onDateTimeChanged();
    }

    /**
     * @return true if this is in 24 hour view else false.
     */
    public boolean is24HourView () {
        return mIs24HourView;
    }

    /**
     * Set whether in 24 hour or AM/PM mode.
     * <p>
     * 切换模式时隐藏/显示上午下午滚轮，并按新范围重置小时滚轮，
     * 最后保持 Calendar 中记录的真实小时不变。
     *
     * @param is24HourView True for 24 hour mode. False for AM/PM mode.
     */
    public void set24HourView(boolean is24HourView) {
        if (mIs24HourView == is24HourView) {
            return;
        }
        mIs24HourView = is24HourView;
        // 24 小时制下「上午/下午」滚轮无意义，直接隐藏
        mAmPmSpinner.setVisibility(is24HourView ? View.GONE : View.VISIBLE);
        int hour = getCurrentHourOfDay();
        updateHourControl();
        // 用 24 小时值重新写入，触发按新模式换算显示值
        setCurrentHour(hour);
        updateAmPmControl();
    }

    /**
     * 刷新日期滚轮的显示内容。
     * <p>
     * 以当前选中日为基准，向前回退 4 天（{@code DAYS_IN_ALL_WEEK / 2 + 1}），
     * 再逐日前进生成 7 条「月.日 星期几」文本，最后把选中项定位在中间
     * （下标 3），从而让用户看到「前 3 天 / 今天 / 后 3 天」。
     */
    private void updateDateControl() {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(mDate.getTimeInMillis());
        // 7/2+1 = 4：循环内先加 1 天，故第一条对应「选中日前 3 天」
        cal.add(Calendar.DAY_OF_YEAR, -DAYS_IN_ALL_WEEK / 2 - 1);
        // 先清空显示值，避免新旧数组长度/内容不一致引发的下标越界
        mDateSpinner.setDisplayedValues(null);
        for (int i = 0; i < DAYS_IN_ALL_WEEK; ++i) {
            cal.add(Calendar.DAY_OF_YEAR, 1);
            mDateDisplayValues[i] = (String) DateFormat.format("MM.dd EEEE", cal);
        }
        mDateSpinner.setDisplayedValues(mDateDisplayValues);
        // 中间项恒为当前选中日
        mDateSpinner.setValue(DAYS_IN_ALL_WEEK / 2);
        mDateSpinner.invalidate();
    }

    /**
     * 刷新上午/下午滚轮：24 小时制下隐藏，12 小时制下按 {@code mIsAm} 选中 AM 或 PM。
     */
    private void updateAmPmControl() {
        if (mIs24HourView) {
            mAmPmSpinner.setVisibility(View.GONE);
        } else {
            // Calendar.AM 为 0，Calendar.PM 为 1，恰好与滚轮的 0/1 取值对应
            int index = mIsAm ? Calendar.AM : Calendar.PM;
            mAmPmSpinner.setValue(index);
            mAmPmSpinner.setVisibility(View.VISIBLE);
        }
    }

    /**
     * 按当前显示模式调整小时滚轮的取值范围（12 小时制 1~12，24 小时制 0~23）。
     */
    private void updateHourControl() {
        if (mIs24HourView) {
            mHourSpinner.setMinValue(HOUR_SPINNER_MIN_VAL_24_HOUR_VIEW);
            mHourSpinner.setMaxValue(HOUR_SPINNER_MAX_VAL_24_HOUR_VIEW);
        } else {
            mHourSpinner.setMinValue(HOUR_SPINNER_MIN_VAL_12_HOUR_VIEW);
            mHourSpinner.setMaxValue(HOUR_SPINNER_MAX_VAL_12_HOUR_VIEW);
        }
    }

    /**
     * Set the callback that indicates the 'Set' button has been pressed.
     * <p>
     * 注册时间变更监听器；传入 null 表示取消监听。
     *
     * @param callback the callback, if null will do nothing
     */
    public void setOnDateTimeChangedListener(OnDateTimeChangedListener callback) {
        mOnDateTimeChangedListener = callback;
    }

    /**
     * 若外部注册了监听器，则把当前完整时间回调出去。
     */
    private void onDateTimeChanged() {
        if (mOnDateTimeChangedListener != null) {
            mOnDateTimeChangedListener.onDateTimeChanged(this, getCurrentYear(),
                    getCurrentMonth(), getCurrentDay(), getCurrentHourOfDay(), getCurrentMinute());
        }
    }
}
