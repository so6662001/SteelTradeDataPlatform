package com.sdp.enterprise.status;

import java.time.LocalDateTime;

/**
 * 板块状态变化要发的通知（领域事件）。通知组件接进来以前只写日志；接进来以后由它订阅
 * {@link SectorNoticeListener}，按通知类型找接收人、选渠道。
 *
 * <p>这里只说“发生了什么”，不带接收人：池内企业状态异常的接收人是订阅了这家企业的厂家的企业管理员，
 * 要查数据池成员才知道，那是交易部分的数据。
 *
 * @param type         通知类型
 * @param enterpriseId 状态变了的那家下游企业
 * @param status       变化后的板块状态
 * @param eventId      引起这次通知的状态变更事件，通知去重用
 * @param occurredAt   状态变化的时间
 */
public record SectorNotice(Type type, long enterpriseId, SectorStatus status, long eventId,
        LocalDateTime occurredAt) {

    /** 通知类型，对应 PRD 08 第 8 节的通知事件。 */
    public enum Type {

        /** 8.1“池内企业状态异常”里的暂停、退出：接收人是订阅厂家的企业管理员（UP-14）。断传不是板块状态，不从这里发。 */
        POOL_ENTERPRISE_STATUS_ABNORMAL("池内企业状态异常");

        private final String label;

        Type(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }
}
