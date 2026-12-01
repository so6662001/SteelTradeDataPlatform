package com.sdp.testsupport.fixture.bad.app.gateway;

/** 网关用了 access 根包里没有点名允许的类（这里的 Plain 代表管理应用、保管密钥的类）。 */
public class GatewayUsesAccessAdmin {
    com.sdp.testsupport.fixture.bad.access.Plain admin;
}
