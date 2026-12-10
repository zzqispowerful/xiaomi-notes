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

package net.micode.notes.data;

import android.content.Context;
import android.database.Cursor;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.ContactsContract.Data;
import android.telephony.PhoneNumberUtils;
import android.util.Log;

import java.util.HashMap;

/**
 * 联系人姓名查询工具类：把来电号码翻译成系统通讯录里的显示名。
 * <p>位于数据层，主要被列表项数据 {@link net.micode.notes.ui.NoteItemData} 调用，用于给
 * 通话记录便签显示"姓名"而不是裸号码；真正的数据来自系统通讯录提供者
 * {@link android.provider.ContactsContract.Data}，本类不访问应用自身的便签数据库。
 * 查询结果用内存 HashMap 缓存，避免列表滚动时反复跨进程查询通讯录。</p>
 */
public class Contact {
    /** 号码 -> 联系人显示名 的进程内缓存；懒初始化，且只缓存命中结果（不缓存 null） */
    private static HashMap<String, String> sContactCache;
    /** 日志标签 */
    private static final String TAG = "Contact";

    /**
     * 查询联系人姓名的 SQL selection 模板。
     * <p>PHONE_NUMBERS_EQUAL 是通讯录提供者提供的号码比较函数，能识别格式不同但实为同一号码的写法；
     * 再用 {@link Data#MIMETYPE} 限定为电话号码条目；子查询 phone_lookup 借助 min_match
     * （号码末若干位的反向串）索引快速缩小候选集。</p>
     * <p>字符串里的 '+' 是占位符：运行时由
     * {@link #getContact(android.content.Context, String)} 把它替换为
     * {@link PhoneNumberUtils#toCallerIDMinMatch(String)} 的结果，才拼出
     * "min_match = '实际匹配串'"。</p>
     */
    private static final String CALLER_ID_SELECTION = "PHONE_NUMBERS_EQUAL(" + Phone.NUMBER
    + ",?) AND " + Data.MIMETYPE + "='" + Phone.CONTENT_ITEM_TYPE + "'"
    + " AND " + Data.RAW_CONTACT_ID + " IN "
            + "(SELECT raw_contact_id "
            + " FROM phone_lookup"
            + " WHERE min_match = '+')";

    /**
     * 按电话号码查询通讯录中对应的显示名，优先读缓存。
     * @param context 用于取得 ContentResolver 以访问通讯录提供者的上下文
     * @param phoneNumber 待查询的电话号码
     * @return 匹配到的联系人显示名；无匹配记录或读取游标异常时返回 null
     */
    public static String getContact(Context context, String phoneNumber) {
        // 缓存懒初始化：只有首次真正需要查联系人时才分配
        if(sContactCache == null) {
            sContactCache = new HashMap<String, String>();
        }

        // 命中缓存直接返回，避免对系统通讯录的重复跨进程查询
        if(sContactCache.containsKey(phoneNumber)) {
            return sContactCache.get(phoneNumber);
        }

        // 把模板中的占位符 '+' 换成号码的末位匹配串；selection 里 '?' 由 phoneNumber 绑定
        String selection = CALLER_ID_SELECTION.replace("+",
                PhoneNumberUtils.toCallerIDMinMatch(phoneNumber));
        // try-with-resources：包括"游标非空但没有任何行"在内的所有路径都会关闭游标
        try (Cursor cursor = context.getContentResolver().query(
                Data.CONTENT_URI,
                new String [] { Phone.DISPLAY_NAME },
                selection,
                new String[] { phoneNumber },
                null)) {
            if (cursor != null && cursor.moveToFirst()) {
                // 投影只有 DISPLAY_NAME 一列，因此直接取第 0 列
                String name = cursor.getString(0);
                sContactCache.put(phoneNumber, name);
                return name;
            }
            Log.d(TAG, "No contact matched with number:" + phoneNumber);
            return null;
        } catch (SecurityException e) {
            // 用户未授予读取联系人权限：按"查无此人"处理，列表退回显示号码；
            // 结果不写缓存，之后授权了就能立即生效
            Log.w(TAG, "No permission to read contacts", e);
            return null;
        } catch (IndexOutOfBoundsException e) {
            // 取列越界说明提供者返回的游标与投影不符，记日志并按"查无此人"处理
            Log.e(TAG, "Cursor get string error", e);
            return null;
        }
    }
}
