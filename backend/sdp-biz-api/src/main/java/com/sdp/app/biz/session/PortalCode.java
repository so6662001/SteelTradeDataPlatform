package com.sdp.app.biz.session;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.sdp.common.context.PortalSide;

/**
 * 接口里“端”的写法（契约的 Portal）：小写的 upstream、downstream、admin。
 */
public enum PortalCode {

    @JsonProperty("upstream")
    UPSTREAM("upstream", PortalSide.UPSTREAM),
    @JsonProperty("downstream")
    DOWNSTREAM("downstream", PortalSide.DOWNSTREAM),
    @JsonProperty("admin")
    ADMIN("admin", PortalSide.PLATFORM);

    private final String code;
    private final PortalSide side;

    PortalCode(String code, PortalSide side) {
        this.code = code;
        this.side = side;
    }

    /**
     * 请求里只认这三个小写的写法。不写这个方法的话，框架默认还会把数字当成第几个枚举值（0 就成了上游），
     * 契约里没有这种写法。
     */
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    static PortalCode fromJson(String code) {
        for (PortalCode value : values()) {
            if (value.code.equals(code)) {
                return value;
            }
        }
        throw new IllegalArgumentException("不认识的端");
    }

    public PortalSide side() {
        return side;
    }

    public static PortalCode of(PortalSide side) {
        for (PortalCode code : values()) {
            if (code.side == side) {
                return code;
            }
        }
        throw new IllegalArgumentException("不认识的端：" + side);
    }
}
