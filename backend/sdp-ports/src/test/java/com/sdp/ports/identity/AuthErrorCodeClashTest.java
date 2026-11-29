package com.sdp.ports.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.auth.AuthErrorCode;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.ports.PortErrorCode;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 三处错误码（公共的 x1xx、适配端口的 x2xx、身份与权限的 x3xx）放在一起不撞号。
 * 放在这个模块，是因为这里同时看得到三处。
 */
class AuthErrorCodeClashTest {

    @Test
    void 公共_端口_身份三处的错误码编号互不相同() {
        Map<Integer, String> owners = new HashMap<>();
        Arrays.stream(CommonErrorCode.values()).forEach(code -> register(owners, code.code(), "公共 " + code.name()));
        Arrays.stream(PortErrorCode.values()).forEach(code -> register(owners, code.code(), "端口 " + code.name()));
        Arrays.stream(AuthErrorCode.values()).forEach(code -> register(owners, code.code(), "身份 " + code.name()));
        assertThat(owners).hasSize(CommonErrorCode.values().length + PortErrorCode.values().length
                + AuthErrorCode.values().length);
    }

    private static void register(Map<Integer, String> owners, int code, String owner) {
        String previous = owners.put(code, owner);
        assertThat(previous).as("编号 %s 被 %s 和 %s 同时使用", code, previous, owner).isNull();
    }
}
