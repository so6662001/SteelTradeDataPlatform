/**
 * 查询形态的各条规则，一条一个类，各有各的拒绝原因和测试。
 *
 * <p>执行哪些、按什么顺序，写死在 {@link com.sdp.engine.admission.rule.QueryRules} 里：没有配置开关，
 * 也不接受从外面增减。要改一条规则（比如业务方定了品名一级怎么补）就改那一个类，别的不受影响。
 */
package com.sdp.engine.admission.rule;
