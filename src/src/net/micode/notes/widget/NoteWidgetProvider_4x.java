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

package net.micode.notes.widget;

import android.appwidget.AppWidgetManager;
import android.content.Context;

import net.micode.notes.R;
import net.micode.notes.data.Notes;
import net.micode.notes.tool.ResourceParser;


/**
 * 4x 尺寸便签桌面部件，是 {@link NoteWidgetProvider} 的具体实现之一。
 * <p>在 AndroidManifest.xml 中注册为接收 ACTION_APPWIDGET_UPDATE 的 receiver，
 * 并把 widget_4x 布局、4x 专用背景资源和 TYPE_WIDGET_4X 提供给基类；
 * 界面层（NoteEditActivity、NotesListActivity）也按这个类型发刷新广播。</p>
 */
public class NoteWidgetProvider_4x extends NoteWidgetProvider {
    /**
     * 生命周期回调：系统或应用请求刷新部件时，交给基类执行实际的界面更新。
     * @param context 上下文
     * @param appWidgetManager 部件管理器
     * @param appWidgetIds 需要刷新的部件 ID 数组
     */
    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        super.update(context, appWidgetManager, appWidgetIds);
    }

    /**
     * 提供 4x 部件的布局（源码中此处未加 @Override，但确为覆盖基类方法）。
     * @return R.layout.widget_4x
     */
    protected int getLayoutId() {
        return R.layout.widget_4x;
    }

    /**
     * 把背景色编号映射为 4x 尺寸对应的背景图资源。
     * @param bgId 背景色编号
     * @return 4x 背景 drawable 资源 ID
     */
    @Override
    protected int getBgResourceId(int bgId) {
        return ResourceParser.WidgetBgResources.getWidget4xBgResource(bgId);
    }

    /**
     * 声明本部件类型，供基类写入点击意图的 INTENT_EXTRA_WIDGET_TYPE。
     * @return Notes.TYPE_WIDGET_4X
     */
    @Override
    protected int getWidgetType() {
        return Notes.TYPE_WIDGET_4X;
    }
}
