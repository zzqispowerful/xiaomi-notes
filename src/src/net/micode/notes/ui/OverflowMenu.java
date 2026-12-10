package net.micode.notes.ui;

import android.app.Activity;
import android.view.View;
import android.widget.PopupMenu;

/**
 * 屏幕上看得见的「⋮」溢出菜单按钮。
 * <p>
 * 本应用把 ActionBar 隐藏了，没有实体菜单键的手机原本打不开任何菜单。这里用
 * {@link PopupMenu} 弹出菜单，内容和点击处理直接复用 Activity 的
 * {@link Activity#onPrepareOptionsMenu} 与 {@link Activity#onOptionsItemSelected}，
 * 实体菜单键和按钮因此始终一致。
 */
final class OverflowMenu {

    private OverflowMenu() {
    }

    /**
     * 让指定按钮在点击时弹出 Activity 的选项菜单。
     *
     * @param activity 提供菜单内容和处理点击的界面
     * @param button   「⋮」按钮，同时作为弹出菜单的锚点
     */
    static void attach(final Activity activity, View button) {
        button.setOnClickListener(anchor -> show(activity, anchor));
    }

    /**
     * 每次点击都重新构建菜单，使内容跟随界面当前状态。
     *
     * @param activity 提供菜单内容的界面
     * @param anchor   锚点控件
     */
    private static void show(Activity activity, View anchor) {
        PopupMenu popup = new PopupMenu(activity, anchor);
        activity.onPrepareOptionsMenu(popup.getMenu());
        popup.setOnMenuItemClickListener(activity::onOptionsItemSelected);
        popup.show();
    }
}
