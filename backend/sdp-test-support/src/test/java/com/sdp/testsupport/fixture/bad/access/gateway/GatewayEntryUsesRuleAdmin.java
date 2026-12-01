package com.sdp.testsupport.fixture.bad.access.gateway;

/** 给网关的只读入口用了上传条件规则里会改东西的类：这样网关就能经它改规则。 */
public class GatewayEntryUsesRuleAdmin {
    com.sdp.testsupport.fixture.bad.access.rule.RuleAdmin admin;
}
