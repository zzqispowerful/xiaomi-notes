package net.micode.notes.tool;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** {@link HourConverter} 的单元测试。 */
public class HourConverterTest {

    /** 24 小时制直接使用滚轮值，与上午/下午标志无关。 */
    @Test
    public void twentyFourHourKeepsSpinnerValue() {
        for (int hour = 0; hour <= 23; hour++) {
            assertEquals(hour, HourConverter.toHourOfDay(hour, true, true));
            assertEquals(hour, HourConverter.toHourOfDay(hour, true, false));
        }
    }

    /** 12 小时制穷举 1..12 与上下午。 */
    @Test
    public void twelveHourCoversWholeDay() {
        assertEquals(0, HourConverter.toHourOfDay(12, false, true));
        assertEquals(12, HourConverter.toHourOfDay(12, false, false));
        for (int hour = 1; hour <= 11; hour++) {
            assertEquals(hour, HourConverter.toHourOfDay(hour, false, true));
            assertEquals(hour + 12, HourConverter.toHourOfDay(hour, false, false));
        }
    }

    /** 超出滚轮范围的值抛异常。 */
    @Test
    public void outOfRangeThrows() {
        assertThrows(IllegalArgumentException.class,
                () -> HourConverter.toHourOfDay(24, true, true));
        assertThrows(IllegalArgumentException.class,
                () -> HourConverter.toHourOfDay(-1, true, true));
        assertThrows(IllegalArgumentException.class,
                () -> HourConverter.toHourOfDay(0, false, true));
        assertThrows(IllegalArgumentException.class,
                () -> HourConverter.toHourOfDay(13, false, true));
    }

    /** 只有 11 与 12 之间算越过半天。 */
    @Test
    public void halfDayBoundary() {
        assertTrue(HourConverter.isHalfDayBoundary(11, 12));
        assertTrue(HourConverter.isHalfDayBoundary(12, 11));
        assertFalse(HourConverter.isHalfDayBoundary(12, 1));
        assertFalse(HourConverter.isHalfDayBoundary(10, 11));
    }

    /** 24 小时制只在 23 与 0 之间跨天。 */
    @Test
    public void dayOffsetIn24Hour() {
        assertEquals(1, HourConverter.dayOffset(23, 0, true, false));
        assertEquals(-1, HourConverter.dayOffset(0, 23, true, true));
        assertEquals(0, HourConverter.dayOffset(11, 12, true, false));
        assertEquals(0, HourConverter.dayOffset(15, 16, true, true));
    }

    /** 12 小时制只在午夜跨天，正午不跨天。 */
    @Test
    public void dayOffsetIn12Hour() {
        // 晚上 11 点 -> 次日 0 点
        assertEquals(1, HourConverter.dayOffset(11, 12, false, false));
        // 0 点 -> 前一日晚上 11 点
        assertEquals(-1, HourConverter.dayOffset(12, 11, false, true));
        // 上午 11 点 <-> 正午
        assertEquals(0, HourConverter.dayOffset(11, 12, false, true));
        assertEquals(0, HourConverter.dayOffset(12, 11, false, false));
        assertEquals(0, HourConverter.dayOffset(12, 1, false, false));
    }
}
