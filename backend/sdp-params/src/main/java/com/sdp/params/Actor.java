package com.sdp.params;

import com.sdp.common.context.CurrentUser;

/**
 * 变更单上记的一个人：提交人、复核人、撤回的人。
 *
 * @param id      用户标识。“是不是同一个人”只比它，不比角色、不比账号名
 * @param account 账号
 * @param name    姓名
 */
public record Actor(long id, String account, String name) {

    private static final int MAX = 64;

    public static Actor of(CurrentUser user) {
        String account = user.account() == null ? "" : user.account();
        String name = user.userName() == null || user.userName().isBlank() ? account : user.userName();
        return new Actor(user.userId(), limit(account), limit(name));
    }

    private static String limit(String text) {
        return text.length() <= MAX ? text : text.substring(0, MAX);
    }
}
