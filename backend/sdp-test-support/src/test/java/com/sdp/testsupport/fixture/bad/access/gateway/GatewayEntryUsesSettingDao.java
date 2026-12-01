package com.sdp.testsupport.fixture.bad.access.gateway;

/** 给网关的只读入口绕过查询服务，直接用上传设置的数据访问类。 */
public class GatewayEntryUsesSettingDao {
    com.sdp.testsupport.fixture.bad.access.setting.persistence.biz.SettingDao dao;
}
