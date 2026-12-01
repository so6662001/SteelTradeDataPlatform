package com.sdp.testsupport.fixture.bad.access.gateway;

/** 给网关的只读入口用了上传设置里会改东西的类：这样网关就能经它改设置。 */
public class GatewayEntryUsesSettingAdmin {
    com.sdp.testsupport.fixture.bad.access.setting.SettingAdmin admin;
}
