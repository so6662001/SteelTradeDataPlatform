package com.sdp.common.params.event;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 参数与规则变更要发的一条通知。和 {@link ParamChangeEvent} 的区别：领域事件是事务提交以后顺手发的，进程在那一刻停了就没有了；
 * 这里的通知记在变更单上，和状态在同一条语句里一起改，没发出去的下一轮接着发，所以不会丢。
 *
 * <p>不带变更的内容和原因：通知里不出现参数的取值。
 *
 * @param kind        哪一种通知
 * @param changeId    变更标识，拼通知的幂等键用
 * @param changeNo    申请编号
 * @param paramType   变更类型编码
 * @param objectKey   变更的对象
 * @param objectName  对象的名称
 * @param effectiveAt 生效时间；待复核并且“复核通过后即生效”的还没有，为 null
 * @param raisedOn    这件事发生的日期（提交的日期、进入待生效的日期）。重发时不变，通知按它去重
 */
public record ParamNotice(Kind kind, long changeId, String changeNo, String paramType, String objectKey,
        String objectName, LocalDateTime effectiveAt, LocalDate raisedOn) {

    /** 通知的种类。名字写进业务库（param_change.notice_pending），定了以后不要改名。 */
    public enum Kind {

        /** 提交了一条须复核的变更。PRD 08 第 8.3 节“参数变更待复核”。 */
        REVIEW_PENDING("待复核"),

        /** 一条要公告的变更进入了待生效。PRD 08 第 8.2 节“披露参数将调整”。 */
        ANNOUNCEMENT("生效前公告");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }
}
