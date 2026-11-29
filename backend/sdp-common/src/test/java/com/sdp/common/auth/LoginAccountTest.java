package com.sdp.common.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.context.PortalSide;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class LoginAccountTest {

    @Test
    void 平台运营身份不能和企业身份出现在同一个账号上() {
        Map<PortalSide, Set<String>> sides = Map.of(PortalSide.PLATFORM, Set.of("OP_SUPER"),
                PortalSide.UPSTREAM, Set.of("UP_ADMIN"));
        assertThatThrownBy(() -> new LoginAccount(1L, "a", "甲", 2L, "企业", null, sides))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LoginAccount(1L, "a", "甲", null, "企业", null, sides))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 平台运营人员不属于企业_企业端的账号必须有企业() {
        assertThatThrownBy(() -> new LoginAccount(1L, "a", "甲", 2L, "运营部", null,
                Map.of(PortalSide.PLATFORM, Set.of("OP_SUPER")))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LoginAccount(1L, "a", "甲", null, "企业", null,
                Map.of(PortalSide.DOWNSTREAM, Set.of("DN_ADMIN")))).isInstanceOf(IllegalArgumentException.class);
        assertThat(AuthTestSupport.platform(1L, "OP_SUPER").enterpriseId()).isNull();
    }

    @Test
    void 必填的内容不能缺_标识必须是正数() {
        Map<PortalSide, Set<String>> sides = Map.of(PortalSide.DOWNSTREAM, Set.of());
        assertThatThrownBy(() -> new LoginAccount(0L, "a", "甲", 2L, "企业", null, sides))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LoginAccount(1L, " ", "甲", 2L, "企业", null, sides))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LoginAccount(1L, "a", null, 2L, "企业", null, sides))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LoginAccount(1L, "a", "甲", 2L, "", null, sides))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LoginAccount(1L, "a", "甲", -2L, "企业", null, sides))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 有身份没有角色是允许的_没有任何身份也是允许的() {
        LoginAccount noRoles = new LoginAccount(1L, "a", "甲", 2L, "企业", null,
                Map.of(PortalSide.DOWNSTREAM, Set.of()));
        assertThat(noRoles.hasSide(PortalSide.DOWNSTREAM)).isTrue();
        LoginAccount noSides = new LoginAccount(1L, "a", "甲", 2L, "企业", null, Map.of());
        assertThat(noSides.sides()).isEmpty();
        assertThat(new LoginAccount(1L, "a", "甲", 2L, "企业", null, null).sides()).isEmpty();
    }

    @Test
    void 构造以后外面改不了里面的内容() {
        Set<String> roles = new HashSet<>(Set.of("DN_READONLY"));
        Map<PortalSide, Set<String>> sides = new HashMap<>();
        sides.put(PortalSide.DOWNSTREAM, roles);
        LoginAccount account = new LoginAccount(1L, "a", "甲", 2L, "企业", null, sides);

        roles.add("DN_ADMIN");
        sides.put(PortalSide.UPSTREAM, Set.of("UP_ADMIN"));

        assertThat(account.rolesBySide().get(PortalSide.DOWNSTREAM)).containsExactly("DN_READONLY");
        assertThat(account.hasSide(PortalSide.UPSTREAM)).isFalse();
        assertThatThrownBy(() -> account.rolesBySide().put(PortalSide.UPSTREAM, Set.of()))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> account.rolesBySide().get(PortalSide.DOWNSTREAM).add("DN_ADMIN"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void 身份按上游下游平台的顺序() {
        LoginAccount account = AuthTestSupport.dual(1L, 2L, Set.of("UP_ADMIN"), Set.of("DN_ADMIN"));
        assertThat(account.sides()).containsExactly(PortalSide.UPSTREAM, PortalSide.DOWNSTREAM);
    }

    @Test
    void 写进日志的内容不带姓名和企业名称() {
        LoginAccount account = new LoginAccount(1L, "acc", "某某人", 2L, "某某企业", "某企", Map.of());
        assertThat(account.toString()).contains("userId=1").contains("acc")
                .doesNotContain("某某人").doesNotContain("某某企业").doesNotContain("某企");
    }
}
