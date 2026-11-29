/**
 * 审计留痕的实现（T-M0-10）：把操作审计和查询审计写进审计库，只追加。
 *
 * <p>只有能用审计库的五个应用（sdp-processor、sdp-aggregator、sdp-upstream-api、sdp-downstream-api、sdp-biz-api）
 * 引用这个模块；开放接入网关的类路径上不能有它（架构测试会检查）。业务代码用的接口和注解在
 * sdp-common 的 {@code com.sdp.common.audit} 里，这个模块里的类业务代码不直接用。
 *
 * <p>访问审计库的代码只在 {@code com.sdp.audit.persistence.audit} 里，而且只有 INSERT。
 * 以后审计日志页的检索（T-M7-02）也放在这个模块里。
 */
package com.sdp.audit;
