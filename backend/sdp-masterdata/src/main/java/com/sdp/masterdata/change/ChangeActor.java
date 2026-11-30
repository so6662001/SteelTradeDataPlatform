package com.sdp.masterdata.change;

/**
 * 现在操作的人。由页面接口从登录上下文取，不从请求里取。
 *
 * @param userId 用户标识
 * @param name   显示用的姓名
 */
public record ChangeActor(long userId, String name) {

    public ChangeActor {
        if (name == null || name.isBlank()) {
            name = "用户" + userId;
        }
    }
}
