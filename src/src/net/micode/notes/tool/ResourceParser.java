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

package net.micode.notes.tool;

import android.content.Context;
import android.preference.PreferenceManager;

import net.micode.notes.R;
import net.micode.notes.ui.NotesPreferenceActivity;

/**
 * 资源映射工具类。
 * <p>
 * 集中维护便签用到的颜色、字号等逻辑 ID 与具体 drawable / style 资源之间的映射，
 * 并提供若干内部类（{@link NoteBgResources}、{@link NoteItemBgResources}、
 * {@link WidgetBgResources}、{@link TextAppearanceResources}）分别处理编辑界面背景、
 * 列表项背景、桌面小部件背景与文本样式。通过集中管理避免各界面散落大量资源下标判断。
 * </p>
 */
public class ResourceParser {

    // 背景颜色逻辑 ID：黄、蓝、白、绿、红，其数值同时用作各资源数组的下标。
    public static final int YELLOW           = 0;
    public static final int BLUE             = 1;
    public static final int WHITE            = 2;
    public static final int GREEN            = 3;
    public static final int RED              = 4;

    // 默认背景颜色为黄色。
    public static final int BG_DEFAULT_COLOR = YELLOW;

    // 字号逻辑 ID：小、中、大、超大，其数值同时用作样式数组下标。
    public static final int TEXT_SMALL       = 0;
    public static final int TEXT_MEDIUM      = 1;
    public static final int TEXT_LARGE       = 2;
    public static final int TEXT_SUPER       = 3;

    // 默认字号为"中"。
    public static final int BG_DEFAULT_FONT_SIZE = TEXT_MEDIUM;

    /**
     * 便签编辑界面背景资源映射。
     */
    public static class NoteBgResources {
        // 编辑区背景：按颜色 ID 排列。
        private final static int [] BG_EDIT_RESOURCES = new int [] {
            R.drawable.edit_yellow,
            R.drawable.edit_blue,
            R.drawable.edit_white,
            R.drawable.edit_green,
            R.drawable.edit_red
        };

        // 编辑区标题栏背景：按颜色 ID 排列。
        private final static int [] BG_EDIT_TITLE_RESOURCES = new int [] {
            R.drawable.edit_title_yellow,
            R.drawable.edit_title_blue,
            R.drawable.edit_title_white,
            R.drawable.edit_title_green,
            R.drawable.edit_title_red
        };

        /**
         * 获取编辑区背景资源。
         *
         * @param id 颜色 ID
         * @return drawable 资源 ID
         */
        public static int getNoteBgResource(int id) {
            return BG_EDIT_RESOURCES[id];
        }

        /**
         * 获取编辑区标题栏背景资源。
         *
         * @param id 颜色 ID
         * @return drawable 资源 ID
         */
        public static int getNoteTitleBgResource(int id) {
            return BG_EDIT_TITLE_RESOURCES[id];
        }
    }

    /**
     * 获取新建便签的默认背景颜色 ID。
     * <p>
     * 若用户在设置中开启了"随机背景色"，则从五种颜色中随机选择；否则使用默认颜色。
     * </p>
     *
     * @param context 上下文
     * @return 颜色 ID
     */
    public static int getDefaultBgId(Context context) {
        if (PreferenceManager.getDefaultSharedPreferences(context).getBoolean(
                NotesPreferenceActivity.PREFERENCE_SET_BG_COLOR_KEY, false)) {
            // Math.random() 返回 [0,1)，乘以颜色数量后取整得到合法下标。
            return (int) (Math.random() * NoteBgResources.BG_EDIT_RESOURCES.length);
        } else {
            return BG_DEFAULT_COLOR;
        }
    }

    /**
     * 便签列表项背景资源映射。
     * <p>
     * 为拼接圆角效果，列表项按其在分组中的位置分为首项、中间项、末项、唯一项四类背景。
     * </p>
     */
    public static class NoteItemBgResources {
        // 分组首项背景：仅顶部圆角。
        private final static int [] BG_FIRST_RESOURCES = new int [] {
            R.drawable.list_yellow_up,
            R.drawable.list_blue_up,
            R.drawable.list_white_up,
            R.drawable.list_green_up,
            R.drawable.list_red_up
        };

        // 分组中间项背景：无圆角。
        private final static int [] BG_NORMAL_RESOURCES = new int [] {
            R.drawable.list_yellow_middle,
            R.drawable.list_blue_middle,
            R.drawable.list_white_middle,
            R.drawable.list_green_middle,
            R.drawable.list_red_middle
        };

        // 分组末项背景：仅底部圆角。
        private final static int [] BG_LAST_RESOURCES = new int [] {
            R.drawable.list_yellow_down,
            R.drawable.list_blue_down,
            R.drawable.list_white_down,
            R.drawable.list_green_down,
            R.drawable.list_red_down,
        };

        // 分组唯一项背景：上下均圆角。
        private final static int [] BG_SINGLE_RESOURCES = new int [] {
            R.drawable.list_yellow_single,
            R.drawable.list_blue_single,
            R.drawable.list_white_single,
            R.drawable.list_green_single,
            R.drawable.list_red_single
        };

        /**
         * 获取分组首项背景。
         *
         * @param id 颜色 ID
         * @return drawable 资源 ID
         */
        public static int getNoteBgFirstRes(int id) {
            return BG_FIRST_RESOURCES[id];
        }

        /**
         * 获取分组末项背景。
         *
         * @param id 颜色 ID
         * @return drawable 资源 ID
         */
        public static int getNoteBgLastRes(int id) {
            return BG_LAST_RESOURCES[id];
        }

        /**
         * 获取分组唯一项背景。
         *
         * @param id 颜色 ID
         * @return drawable 资源 ID
         */
        public static int getNoteBgSingleRes(int id) {
            return BG_SINGLE_RESOURCES[id];
        }

        /**
         * 获取分组中间项背景。
         *
         * @param id 颜色 ID
         * @return drawable 资源 ID
         */
        public static int getNoteBgNormalRes(int id) {
            return BG_NORMAL_RESOURCES[id];
        }

        /**
         * 获取文件夹列表项背景。
         *
         * @return drawable 资源 ID
         */
        public static int getFolderBgRes() {
            return R.drawable.list_folder;
        }
    }

    /**
     * 桌面小部件背景资源映射。
     */
    public static class WidgetBgResources {
        // 2x 尺寸小部件背景：按颜色 ID 排列。
        private final static int [] BG_2X_RESOURCES = new int [] {
            R.drawable.widget_2x_yellow,
            R.drawable.widget_2x_blue,
            R.drawable.widget_2x_white,
            R.drawable.widget_2x_green,
            R.drawable.widget_2x_red,
        };

        /**
         * 获取 2x 小部件背景。
         *
         * @param id 颜色 ID
         * @return drawable 资源 ID
         */
        public static int getWidget2xBgResource(int id) {
            return BG_2X_RESOURCES[id];
        }

        // 4x 尺寸小部件背景：按颜色 ID 排列。
        private final static int [] BG_4X_RESOURCES = new int [] {
            R.drawable.widget_4x_yellow,
            R.drawable.widget_4x_blue,
            R.drawable.widget_4x_white,
            R.drawable.widget_4x_green,
            R.drawable.widget_4x_red
        };

        /**
         * 获取 4x 小部件背景。
         *
         * @param id 颜色 ID
         * @return drawable 资源 ID
         */
        public static int getWidget4xBgResource(int id) {
            return BG_4X_RESOURCES[id];
        }
    }

    /**
     * 文本外观（字号）样式映射。
     */
    public static class TextAppearanceResources {
        // 文本样式：按字号逻辑 ID 排列。
        private final static int [] TEXTAPPEARANCE_RESOURCES = new int [] {
            R.style.TextAppearanceNormal,
            R.style.TextAppearanceMedium,
            R.style.TextAppearanceLarge,
            R.style.TextAppearanceSuper
        };

        /**
         * 根据字号 ID 获取文本样式资源。
         * <p>
         * 字号 ID 可能来自 SharedPreferences 中保存的旧值而超出数组长度，
         * 此时回退到默认字号，避免数组越界。
         * </p>
         *
         * @param id 字号 ID
         * @return style 资源 ID
         */
        public static int getTexAppearanceResource(int id) {
            /**
             * HACKME: Fix bug of store the resource id in shared preference.
             * The id may larger than the length of resources, in this case,
             * return the {@link ResourceParser#BG_DEFAULT_FONT_SIZE}
             */
            // 越界保护：超出范围时返回默认字号。
            if (id >= TEXTAPPEARANCE_RESOURCES.length) {
                return BG_DEFAULT_FONT_SIZE;
            }
            return TEXTAPPEARANCE_RESOURCES[id];
        }

        /**
         * 获取可用字号样式的数量。
         *
         * @return 样式数组长度
         */
        public static int getResourcesSize() {
            return TEXTAPPEARANCE_RESOURCES.length;
        }
    }
}
