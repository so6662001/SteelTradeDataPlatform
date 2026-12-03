package com.sdp.testsupport.fixture.bad.access.gateway;

/** 给网关的只读入口用了价格上传里会改东西的类：这样网关就能经它开关价格上传、提交清除。 */
public class GatewayEntryUsesPriceAdmin {
    com.sdp.testsupport.fixture.bad.access.price.PriceAdmin admin;
}
