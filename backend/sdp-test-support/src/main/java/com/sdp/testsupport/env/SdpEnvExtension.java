package com.sdp.testsupport.env;

import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * 测试开始前确认测试环境已经起来。没起来就失败，并提示先运行 deploy/env.sh up。
 */
public class SdpEnvExtension implements BeforeAllCallback {

    @Override
    public void beforeAll(ExtensionContext context) {
        SdpTestEnv.get().requireUp();
    }
}
