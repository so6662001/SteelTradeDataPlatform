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
 * @param changeId    变更标识，拼通知的幂等键用；“一起改”的变更单是主的一条（格子阈值 k）的变更标识
 * @param changeNo    申请编号
 * @param paramType   变更类型编码
 * @param objectKey   变更的对象
 * @param objectName  对象的名称；“一起改”的变更单是主的一条的。给日志和排查用，发给下游的通知里不写它
 * @param effectiveAt 生效时间；待复核并且“复核通过后即生效”的还没有，为 null。公告作废的通知里是原定的生效时间
 * @param raisedOn    这件事发生的日期。重发时不变，通知按它去重
 * @param raisedAt    这件事发生的时刻：提交、公告的发出日、申请撤销、生效、撤销复核通过。重发时不变。
 *                    同一条变更可以先后申请几次撤销，每次申请的时刻不同，拼幂等键时用它区分
 */
public record ParamNotice(Kind kind, long changeId, String changeNo, String paramType, String objectKey,
        String objectName, LocalDateTime effectiveAt, LocalDate raisedOn, LocalDateTime raisedAt) {

    /**
     * 通知的种类。前两种和后两种的名字写进业务库（param_change.notice_pending），定了以后不要改名；
     * 撤销申请待复核不占这个标记（公告可能正排着队等发出日），另记在撤销申请自己的列上。
     */
    public enum Kind {
        /** 提交了一条须复核的变更。PRD 08 第 8.3 节“参数变更待复核”。 */
        REVIEW_PENDING("待复核"),
        /** 一条开着提前公告的变更到了公告的发出日（生效时间减提前天数）。PRD 08 第 8.2 节“披露参数将调整”。 */
        ANNOUNCEMENT("生效前公告"),
        /** 有人申请在生效前撤销一条须复核的变更，等另一人复核。沿用第 8.3 节“参数变更待复核”，内容写明是撤销申请。 */
        CANCEL_REVIEW_PENDING("撤销申请待复核"),
        /** 关闭了提前公告的变更已经生效。PRD 08 第 8.2 节“披露参数已调整（未提前公告）”。 */
        EFFECTIVE_NOTICE("生效时通知"),
        /** 已经发过公告的变更在生效前撤销了。PRD 08 第 8.2 节“披露参数调整公告作废”。 */
        ANNOUNCE_VOID("公告作废");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        /** 是不是记在 param_change.notice_pending 上的标记。 */
        public boolean marker() {
            return this != CANCEL_REVIEW_PENDING;
        }
    }
}
