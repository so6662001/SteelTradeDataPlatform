/**
 * 大表 SQL 的守卫测试工具（T-M0-04，docs/dev/architecture.md 第 3.3、3.4 节）。
 *
 * <ul>
 *   <li>{@link com.sdp.testsupport.guard.MigrationLint}：检查交易库的迁移脚本（建表、索引、分区的写法）。</li>
 *   <li>{@link com.sdp.testsupport.guard.SqlGuard}：检查一条 SQL 的文本（企业标识、业务日期范围、不该用的写法）。</li>
 *   <li>{@link com.sdp.testsupport.guard.SqlSourceScanner}：从 Mapper XML 和 Java 源码里把 SQL 找出来交给 SqlGuard。</li>
 *   <li>{@link com.sdp.testsupport.guard.ExplainGuard}：连真的 TiDB 看执行计划（全表扫描、分区裁剪、扫描行数预算）。</li>
 * </ul>
 *
 * 这个包里不直接用 JDBC（架构规则：访问数据库的代码只能放在 persistence 包），
 * ExplainGuard 需要执行 SQL 时由调用它的测试把“怎么执行”传进来。
 */
package com.sdp.testsupport.guard;
