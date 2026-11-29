package com.sdp.common.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.context.PortalSide;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class RoleTest {

    @Test
    void 一共15个角色_编码是约定的这15个() {
        assertThat(Arrays.stream(Role.values()).map(Role::code)).containsExactly(
                "UP_ADMIN", "UP_ANALYST", "UP_READONLY", "UP_FINANCE", "UP_CHANNEL",
                "DN_ADMIN", "DN_DATA", "DN_INTEGRATOR", "DN_READONLY",
                "OP_OPERATOR", "OP_MASTER", "OP_QUALITY", "OP_FINANCE", "OP_AUDITOR", "OP_SUPER");
    }

    @Test
    void 编码的前缀和所属的端对得上() {
        for (Role role : Role.values()) {
            PortalSide expected = role.code().startsWith("UP_") ? PortalSide.UPSTREAM
                    : role.code().startsWith("DN_") ? PortalSide.DOWNSTREAM : PortalSide.PLATFORM;
            assertThat(role.side()).as(role.code()).isEqualTo(expected);
        }
    }

    @Test
    void 按编码找_区分大小写_不认识的找不到() {
        assertThat(Role.fromCode("UP_ADMIN")).contains(Role.UP_ADMIN);
        assertThat(Role.fromCode("up_admin")).isEmpty();
        assertThat(Role.fromCode(" UP_ADMIN")).isEmpty();
        assertThat(Role.fromCode("ADMIN")).isEmpty();
        assertThat(Role.fromCode("")).isEmpty();
        assertThat(Role.fromCode(null)).isEmpty();
    }

    /** 前端的角色配置（只读）里的编码和名称要和后端一样，页面才能按会话里的角色编码显示。 */
    @Test
    void 和前端的角色编码_名称一致() {
        String source = RepoFiles.read("frontend/src/config/roles.ts");
        int at = source.indexOf("ROLE_NAMES");
        assertThat(at).as("frontend/src/config/roles.ts 里要有 ROLE_NAMES").isPositive();
        Matcher matcher = Pattern.compile("\\b((?:UP|DN|OP)_[A-Z]+)\\s*:\\s*'([^']+)'").matcher(source.substring(at));
        Map<String, String> frontend = new LinkedHashMap<>();
        while (matcher.find()) {
            frontend.putIfAbsent(matcher.group(1), matcher.group(2));
        }
        Map<String, String> backend = new LinkedHashMap<>();
        for (Role role : Role.values()) {
            backend.put(role.code(), role.displayName());
        }
        assertThat(frontend).isEqualTo(backend);
    }
}
