package net.micode.notes.tool;

/**
 * 时间选择器小时滚轮的换算规则（纯 Java，可在 JVM 上单元测试）。
 * <p>
 * 24 小时制滚轮取值 0~23；12 小时制取值 1~12，另配上午/下午标志。
 */
public final class HourConverter {

    /** 半天的小时数 */
    private static final int HOURS_IN_HALF_DAY = 12;

    /** 24 小时制的最大小时 */
    private static final int MAX_HOUR_OF_DAY = 23;

    private HourConverter() {
    }

    /**
     * 把滚轮值换算成 24 小时制的小时。
     *
     * @param spinnerValue 滚轮当前值
     * @param is24Hour     是否 24 小时制
     * @param isAm         是否上午；24 小时制下忽略
     * @return 0~23；12 AM 为 0，12 PM 为 12
     * @throws IllegalArgumentException 滚轮值超出当前制式的取值范围
     */
    public static int toHourOfDay(int spinnerValue, boolean is24Hour, boolean isAm) {
        int min = is24Hour ? 0 : 1;
        int max = is24Hour ? MAX_HOUR_OF_DAY : HOURS_IN_HALF_DAY;
        if (spinnerValue < min || spinnerValue > max) {
            throw new IllegalArgumentException("Hour out of range: " + spinnerValue);
        }
        if (is24Hour) {
            return spinnerValue;
        }
        return spinnerValue % HOURS_IN_HALF_DAY + (isAm ? 0 : HOURS_IN_HALF_DAY);
    }

    /**
     * 判断 12 小时制下的这次拨动是否越过了正午或午夜（11 与 12 之间），越过则要翻转上午/下午。
     *
     * @param oldValue 拨动前的滚轮值
     * @param newValue 拨动后的滚轮值
     * @return 在 11 与 12 之间切换返回 true
     */
    public static boolean isHalfDayBoundary(int oldValue, int newValue) {
        return (oldValue == HOURS_IN_HALF_DAY - 1 && newValue == HOURS_IN_HALF_DAY)
                || (oldValue == HOURS_IN_HALF_DAY && newValue == HOURS_IN_HALF_DAY - 1);
    }

    /**
     * 计算拨动小时滚轮后日期应前进或后退几天。
     *
     * @param oldValue 拨动前的滚轮值
     * @param newValue 拨动后的滚轮值
     * @param is24Hour 是否 24 小时制
     * @param wasAm    拨动前是否上午；24 小时制下忽略
     * @return 跨到次日返回 1，退到前一日返回 -1，否则 0
     */
    public static int dayOffset(int oldValue, int newValue, boolean is24Hour, boolean wasAm) {
        if (is24Hour) {
            if (oldValue == MAX_HOUR_OF_DAY && newValue == 0) {
                return 1;
            }
            return (oldValue == 0 && newValue == MAX_HOUR_OF_DAY) ? -1 : 0;
        }
        if (!isHalfDayBoundary(oldValue, newValue)) {
            return 0;
        }
        // 下午 11 点拨到 12 点进入次日；上午 12 点拨回 11 点回到前一日
        if (!wasAm && newValue == HOURS_IN_HALF_DAY) {
            return 1;
        }
        return (wasAm && oldValue == HOURS_IN_HALF_DAY) ? -1 : 0;
    }
}
