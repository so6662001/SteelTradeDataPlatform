package com.sdp.testsupport.fixture.bad.access.gateway;

/** 给网关的只读入口绕过查询服务，直接用上传条件规则的数据访问类。 */
public class GatewayEntryUsesRuleDao {
    com.sdp.testsupport.fixture.bad.access.rule.persistence.biz.RuleDao dao;
}
