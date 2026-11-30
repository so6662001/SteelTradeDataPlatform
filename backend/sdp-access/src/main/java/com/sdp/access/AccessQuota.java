package com.sdp.access;

/**
 * 一家企业的限流配额。应用自己没有配额：配额是按企业定的（PRD 08 第 7.5 节“限流：可按企业调整”，
 * 运营在企业管理页调整，表是 T-M1-12 建的 enterprise_ingest_quota），这里只是拿来给页面显示。
 *
 * @param ratePerMinute 每分钟调用上限
 * @param batchMaxRows  单批最大行数
 */
public record AccessQuota(int ratePerMinute, int batchMaxRows) {
}
