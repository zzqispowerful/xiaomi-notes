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
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.View.OnClickListener;
import android.widget.Button;
import android.widget.PopupMenu;
import android.widget.PopupMenu.OnMenuItemClickListener;

import net.micode.notes.R;

/**
 * 下拉菜单辅助类。
 * <p>
 * 把一个 {@link Button} 包装成「按钮 + 弹出菜单」的组合：点击按钮即在按钮
 * 位置弹出 {@link PopupMenu}，菜单项由外部传入的资源 ID 填充；按钮文字可
 * 通过 {@link #setTitle(CharSequence)} 动态显示当前选项。
 * <p>
 * 主要协作类：
 * <ul>
 *   <li>{@link PopupMenu}：真正的弹出菜单；</li>
 *   <li>{@link Menu}/{@link MenuItem}：菜单与菜单项，供外部查找并更新勾选状态；</li>
 *   <li>使用方 {@code NotesListActivity.ModeCallback}：列表多选模式下用它提供「全选/取消全选」。</li>
 * </ul>
 * 在整个应用中的位置：属于 UI 层的小型组合控件，不含业务逻辑。
 */
public class DropdownMenu {

    /** 触发菜单弹出的按钮，同时作为 PopupMenu 的锚点 */
    private Button mButton;

    /** 弹出的菜单对象 */
    private PopupMenu mPopupMenu;

    /** 菜单根对象，用于按 ID 查找菜单项 */
    private Menu mMenu;

    /**
     * 构造下拉菜单并完成初始化。
     * <p>
     * 会给按钮换上下拉箭头背景，加载菜单资源，并设置点击即弹出菜单的监听。
     *
     * @param context 上下文
     * @param button  触发按钮
     * @param menuId  菜单资源 ID（menu 目录下的 XML）
     */
    public DropdownMenu(Context context, Button button, int menuId) {
        mButton = button;
        // 统一换成下拉箭头背景，向用户暗示该按钮会弹出菜单
        mButton.setBackgroundResource(R.drawable.dropdown_icon);
        mPopupMenu = new PopupMenu(context, mButton);
        mMenu = mPopupMenu.getMenu();
        mPopupMenu.getMenuInflater().inflate(menuId, mMenu);
        mButton.setOnClickListener(new OnClickListener() {
            public void onClick(View v) {
                mPopupMenu.show();
            }
        });
    }

    /**
     * 设置菜单项的点击监听。
     *
     * @param listener 菜单项点击回调；为 null 时不做设置
     */
    public void setOnDropdownMenuItemClickListener(OnMenuItemClickListener listener) {
        if (mPopupMenu != null) {
            mPopupMenu.setOnMenuItemClickListener(listener);
        }
    }

    /**
     * 按资源 ID 查找菜单项，便于外部更新其勾选状态。
     *
     * @param id 菜单项 ID
     * @return 对应的菜单项；找不到时为 null
     */
    public MenuItem findItem(int id) {
        return mMenu.findItem(id);
    }

    /**
     * 设置按钮显示的标题（通常用于回显当前选中的选项名）。
     *
     * @param title 按钮文字
     */
    public void setTitle(CharSequence title) {
        mButton.setText(title);
    }
}
