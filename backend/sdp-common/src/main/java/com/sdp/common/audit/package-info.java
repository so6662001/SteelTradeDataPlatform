/**
 * 审计留痕的接口（T-M0-10）：操作类型、操作主体、要记的内容、声明式的注解、记一条审计的入口。
 *
 * <p>这里只有不碰数据库的部分，所有模块都能用。写审计库的实现在 sdp-audit 模块里，只有能用审计库的五个应用
 * （数据处理、聚合、上游查询、下游、业务后台）引入；开放接入网关没有实现，也就没有 {@link com.sdp.common.audit.AuditLogger}。
 * 用法和规则见 backend/README.md 的“审计留痕”。
 */
package com.sdp.common.audit;
