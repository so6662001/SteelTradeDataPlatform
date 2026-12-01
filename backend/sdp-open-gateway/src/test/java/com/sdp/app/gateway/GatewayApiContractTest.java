package com.sdp.app.gateway;

import com.sdp.testsupport.contract.AbstractContractConformanceTest;

/**
 * 网关没有页面接口（contracts/openapi/ 下没有它的契约文件），这条守着它不长出 /api/ 下的地址。
 * 开放接口的契约另有一份，见 {@link GatewayOpenContractTest}。
 */
class GatewayApiContractTest extends AbstractContractConformanceTest {

    GatewayApiContractTest() {
        super("sdp-open-gateway");
    }
}
