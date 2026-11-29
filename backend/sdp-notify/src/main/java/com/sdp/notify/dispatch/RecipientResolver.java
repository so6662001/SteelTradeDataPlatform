package com.sdp.notify.dispatch;

import com.sdp.common.auth.LoginAccount;
import com.sdp.common.auth.Role;
import com.sdp.common.context.PortalSide;
import com.sdp.common.error.BizException;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.common.notify.NotifyRecipientKind;
import com.sdp.notify.NotifyPayloads;
import com.sdp.ports.identity.IdentityDirectoryPort;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * 找一个通知事件的接收人。账号和角色在货袋子那边，通过账号目录端口问。
 *
 * <ul>
 *   <li>按角色找：给企业的事件，找这家企业里在事件那一端有任一接收角色的账号；给平台人员的事件，找有任一接收角色的平台账号。</li>
 *   <li>发布方指定用户：只留下确实属于这家企业、并且在事件那一端有身份的；别的丢掉，不发给不相干的人。</li>
 *   <li>联系人：给了手机号的就是那个号码；指定了已注册用户的，同上核对。</li>
 * </ul>
 *
 * <p>“哪些角色生效”和登录时是同一套规则（{@code com.sdp.common.auth.LoginSessions}）：角色编码不认识的、
 * 不属于那一端的不算；运营和安全审计员同时带着的两个都不算。这样“收得到这类通知的人”和“登录以后有这个角色的人”是同一批。
 * 那边的规则变了，这里要跟着变。
 */
public final class RecipientResolver {

    private final Supplier<Optional<IdentityDirectoryPort>> directory;

    public RecipientResolver(Supplier<Optional<IdentityDirectoryPort>> directory) {
        this.directory = directory;
    }

    /**
     * @param enterpriseKey 接收企业；给平台人员的、平台发起的为 0
     * @return 接收人，不重复，按用户标识从小到大
     * @throws RecipientDirectoryUnavailableException 现在查不了账号目录
     */
    public List<Recipient> resolve(NotifyEvent event, long enterpriseKey, NotifyPayloads.Outbox payload) {
        if (event.recipientKind() == NotifyRecipientKind.CONTACT && payload.mobile() != null) {
            return List.of(Recipient.externalMobile(payload.mobile()));
        }
        PortalSide side = event.side();
        List<LoginAccount> accounts = accountsOf(side, enterpriseKey);
        Set<Long> wanted = new HashSet<>(payload.userIds());
        Set<Long> userIds = new LinkedHashSet<>();
        for (LoginAccount account : accounts) {
            if (!account.hasSide(side) || !belongs(account, side, enterpriseKey)) {
                continue;
            }
            Set<Role> roles = effectiveRoles(account, side);
            boolean hit;
            if (event.recipientKind() == NotifyRecipientKind.ROLES) {
                hit = roles.stream().anyMatch(event.roles()::contains);
            } else {
                // 指定的人至少要有一个在这一端生效的角色，不然他登录以后也看不了这一端
                hit = wanted.contains(account.userId()) && !roles.isEmpty();
            }
            if (hit) {
                userIds.add(account.userId());
            }
        }
        List<Recipient> recipients = new ArrayList<>();
        userIds.stream().sorted().forEach(userId -> recipients.add(Recipient.user(userId)));
        return recipients;
    }

    private List<LoginAccount> accountsOf(PortalSide side, long enterpriseKey) {
        IdentityDirectoryPort port = directory.get().orElseThrow(() -> new RecipientDirectoryUnavailableException(
                "这个应用没有配置账号目录端口（sdp.ports.identity），找不了通知的接收人", null));
        try {
            if (side == PortalSide.PLATFORM) {
                return port.listPlatformAccounts();
            }
            if (enterpriseKey <= 0) {
                return List.of();
            }
            return port.listEnterpriseAccounts(enterpriseKey);
        } catch (BizException e) {
            throw new RecipientDirectoryUnavailableException("账号目录现在查不了：" + e.errorCode().code(), e);
        }
    }

    /** 目录返回的账号再核对一遍归属，不全信外面给的结果。 */
    private static boolean belongs(LoginAccount account, PortalSide side, long enterpriseKey) {
        if (side == PortalSide.PLATFORM) {
            return account.enterpriseId() == null;
        }
        return account.enterpriseId() != null && account.enterpriseId() == enterpriseKey;
    }

    static Set<Role> effectiveRoles(LoginAccount account, PortalSide side) {
        Set<Role> effective = EnumSet.noneOf(Role.class);
        Set<String> codes = account.rolesBySide().get(side);
        if (codes == null) {
            return effective;
        }
        for (String code : codes) {
            Role.fromCode(code).filter(role -> role.side() == side).ifPresent(effective::add);
        }
        if (effective.contains(Role.OP_OPERATOR) && effective.contains(Role.OP_AUDITOR)) {
            effective.remove(Role.OP_OPERATOR);
            effective.remove(Role.OP_AUDITOR);
        }
        return effective;
    }
}
