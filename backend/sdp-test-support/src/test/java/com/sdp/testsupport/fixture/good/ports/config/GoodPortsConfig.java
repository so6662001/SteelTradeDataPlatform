package com.sdp.testsupport.fixture.good.ports.config;

import com.sdp.testsupport.fixture.good.ports.payment.stub.GoodStubCashier;

/** 端口模块自己按配置登记替身，这是允许的。 */
public class GoodPortsConfig {
    GoodStubCashier cashier;
}
