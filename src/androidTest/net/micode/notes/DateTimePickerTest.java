package net.micode.notes;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.view.ContextThemeWrapper;
import android.widget.NumberPicker;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import net.micode.notes.ui.DateTimePicker;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.util.Calendar;
import java.util.GregorianCalendar;

/** {@link DateTimePicker} 拨动小时滚轮后的实际时间。 */
@RunWith(AndroidJUnit4.class)
public class DateTimePickerTest {

    /** 24 小时制、下午打开时拨到 16 点就是 16 点（原来会变成 4 点）。 */
    @Test
    public void afternoonIn24HourViewKeepsSpinnerValue() {
        onPicker(date(Calendar.DECEMBER, 10, 17), true, picker -> {
            changeHour(picker, 17, 16);
            assertEquals(16, picker.getCurrentHourOfDay());
        });
    }

    /** 24 小时制、上午打开时同样直接采用滚轮值，包括拨到下午。 */
    @Test
    public void morningIn24HourViewKeepsSpinnerValue() {
        onPicker(date(Calendar.DECEMBER, 10, 9), true, picker -> {
            changeHour(picker, 9, 10);
            assertEquals(10, picker.getCurrentHourOfDay());
            changeHour(picker, 10, 15);
            assertEquals(15, picker.getCurrentHourOfDay());
        });
    }

    /** 12 小时制保持上午/下午。 */
    @Test
    public void twelveHourViewKeepsHalfDay() {
        onPicker(date(Calendar.DECEMBER, 10, 15), false, picker -> {
            changeHour(picker, 3, 4);
            assertEquals(16, picker.getCurrentHourOfDay());
        });
        onPicker(date(Calendar.DECEMBER, 10, 9), false, picker -> {
            changeHour(picker, 9, 10);
            assertEquals(10, picker.getCurrentHourOfDay());
        });
    }

    /** 12 小时制从上午 11 点拨到 12 点是正午，日期不变。 */
    @Test
    public void elevenToTwelveBeforeNoonStaysSameDay() {
        onPicker(date(Calendar.DECEMBER, 10, 11), false, picker -> {
            changeHour(picker, 11, 12);
            assertEquals(12, picker.getCurrentHourOfDay());
            assertEquals(10, picker.getCurrentDay());
        });
    }

    /** 月末跨午夜进到下个月 1 日，拨回来回到原日期。 */
    @Test
    public void midnightAtMonthEndMovesExactlyOneDay() {
        onPicker(date(Calendar.JANUARY, 31, 23), true, picker -> {
            changeHour(picker, 23, 0);
            assertEquals(Calendar.FEBRUARY, picker.getCurrentMonth());
            assertEquals(1, picker.getCurrentDay());
            assertEquals(0, picker.getCurrentHourOfDay());

            changeHour(picker, 0, 23);
            assertEquals(Calendar.JANUARY, picker.getCurrentMonth());
            assertEquals(31, picker.getCurrentDay());
            assertEquals(23, picker.getCurrentHourOfDay());
        });
    }

    /** 对控件做断言的回调。 */
    private interface PickerCheck {
        void run(DateTimePicker picker);
    }

    /** 在主线程构造控件并执行检查。 */
    private static void onPicker(long date, boolean is24Hour, PickerCheck check) {
        Context context = new ContextThemeWrapper(
                InstrumentationRegistry.getInstrumentation().getTargetContext(),
                android.R.style.Theme_Holo_Light);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(
                () -> check.run(new DateTimePicker(context, date, is24Hour)));
    }

    /** 模拟用户拨动小时滚轮：改滚轮值，再触发控件注册的监听器。 */
    private static void changeHour(DateTimePicker picker, int oldValue, int newValue) {
        NumberPicker spinner = (NumberPicker) readField(picker, "mHourSpinner");
        assertEquals(oldValue, spinner.getValue());
        spinner.setValue(newValue);
        ((NumberPicker.OnValueChangeListener) readField(picker, "mOnHourChangedListener"))
                .onValueChange(spinner, oldValue, newValue);
    }

    /** @return 控件私有字段的值 */
    private static Object readField(DateTimePicker picker, String name) {
        try {
            Field field = DateTimePicker.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(picker);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** @return 2027 年指定月日整点的时间戳 */
    private static long date(int month, int day, int hour) {
        return new GregorianCalendar(2027, month, day, hour, 7).getTimeInMillis();
    }
}
