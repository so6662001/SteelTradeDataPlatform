package com.sdp.masterdata.region;

import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.RequestContext;

/**
 * 现在操作的人：只从登录上下文取，不从请求里取。
 *
 * @param userId 用户标识
 * @param name   显示用的姓名；登录上下文里没有姓名时用账号
 */
record Operator(long userId, String name) {

    /** 没有登录时按“未登录”报错。 */
    static Operator current() {
        CurrentUser user = RequestContext.requireUser();
        String name = user.userName() != null && !user.userName().isBlank() ? user.userName() : user.account();
        return new Operator(user.userId(), name == null || name.isBlank() ? "用户" + user.userId() : name);
    }
}
