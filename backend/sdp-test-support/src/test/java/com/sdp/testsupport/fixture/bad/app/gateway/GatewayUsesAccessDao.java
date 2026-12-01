package com.sdp.testsupport.fixture.bad.app.gateway;

/** 网关绕过只读入口，直接用 access 的数据访问类。 */
public class GatewayUsesAccessDao {
    com.sdp.testsupport.fixture.bad.access.persistence.biz.AccessDao dao;
}
