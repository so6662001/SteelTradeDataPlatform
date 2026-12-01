package com.sdp.testsupport.fixture.bad.app.gateway;

/** 网关用了 masterdata 里字典包以外的类（这里的 Plain 代表维护主数据、走变更单的类）。 */
public class GatewayUsesMasterdataAdmin {
    com.sdp.testsupport.fixture.bad.masterdata.Plain admin;
}
