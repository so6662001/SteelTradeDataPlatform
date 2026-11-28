/**
 * 明细库的公共访问代码。只有能用明细库的应用（sdp-processor、sdp-aggregator、sdp-downstream-api）引用这个模块；
 * 上游查询、业务服务、网关的类路径上不能有它（架构测试会检查）。
 *
 * <p>现在只有企业数据密钥的保存（价格与金额列加密用，docs/dev/architecture.md 第 3.5 节）。
 */
package com.sdp.detail;
