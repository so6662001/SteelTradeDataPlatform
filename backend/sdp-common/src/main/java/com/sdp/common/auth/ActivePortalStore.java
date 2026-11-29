package com.sdp.common.auth;

import com.sdp.common.context.PortalSide;
import java.util.Optional;

/**
 * 同时有上游和下游身份的账号“现在在哪一端”，记在服务端。
 *
 * <p>为什么要记在服务端：切换以后，旧的那一端必须马上不能再用（AUTH-02）。如果把“在哪一端”放在浏览器带来的
 * 凭据里，旧凭据重放一次就又回到了旧的一端；三个有页面接口的应用又是各自独立的进程，只有共用的存储才能让它们看到同一个结果。
 *
 * <p>只有一种身份的账号不用这里：它只能在那一端。
 */
public interface ActivePortalStore {

    /** 这个账号上一次显式切换到的端；从来没有切换过时为空。 */
    Optional<PortalSide> find(long enterpriseId, long userId);

    /** 记下这个账号切换到了哪一端。 */
    void save(long enterpriseId, long userId, PortalSide side);
}
