/**
 * 事实库（分析库 StarRocks）的访问组件。全工程只有这个包能访问事实库，架构测试会检查。
 *
 * <ul>
 * <li>查询走 MySQL 协议：{@link com.sdp.engine.persistence.fact.FactDatabase}。</li>
 * <li>导入走 Stream Load：{@link com.sdp.engine.persistence.fact.StreamLoadClient}（带标签，重试不重复导入），
 * 攒批用 {@link com.sdp.engine.persistence.fact.StreamLoadBatcher}（同一批里的覆盖和删除）。</li>
 * </ul>
 *
 * <p>这里不对外提供“随便查、随便导”的通用接口。聚合应用要做的事（构建事实、重建立方）
 * 通过引擎对外的、按用途定义的接口来做，那些接口在 M4 实现，内部用这个包。
 *
 * <p>依据 docs/dev/architecture.md 第 3.6 节。
 */
package com.sdp.engine.persistence.fact;
