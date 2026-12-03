package com.sdp.params;

import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.params.ReviewableChangeType;

/**
 * 变更留痕的写法：提交、复核、驳回、撤回、申请撤销、复核撤销、驳回撤销、生效各记一条，动作取变更类型自己的审计动作
 * （平台参数是“后台参数变更”），对象是“变更类型 + 对象键”，关联单号是申请编号。
 * 内容是平台自己定的参数和规则，照原样记（太长的由审计组件截断）；类型声明了内容里有企业经营数据的不记内容。
 */
final class ParamAudit {

    /** “一起改”的变更单编号（就是那一个申请编号）在前后值里的名字。 */
    static final String PAIR_NO = "pairChangeNo";
    /** 提前公告的天数；开着公告的才记。 */
    static final String ANNOUNCE_DAYS = "announceDays";
    /** 关闭了提前公告的记 true；关闭的原因跟在后面一项。 */
    static final String ANNOUNCE_OFF = "announceOff";
    static final String ANNOUNCE_OFF_REASON = "announceOffReason";
    /** 撤销申请走到哪了。 */
    static final String CANCEL_STATUS = "cancelStatus";
    /** 撤销申请自动关闭时的说明。 */
    static final String CANCEL_NOTE = "cancelNote";
    /** 提交时算出的影响说明里有几个受影响的对象、是哪些（对象键）。 */
    static final String IMPACT_COUNT = "impactCount";
    static final String IMPACT_OBJECTS = "impactObjects";
    /** 生效时实际跟着改了几个对象、是哪些（对象键）。每个对象另有一条它自己的留痕。 */
    static final String FOLLOW_UP_COUNT = "followUpCount";
    static final String FOLLOW_UP_OBJECTS = "followUpObjects";

    private ParamAudit() {
    }

    static AuditEvent.Builder event(ReviewableChangeType type, ParamChange change, String what) {
        return AuditEvent.of(type.auditAction())
                .object(type.code(), change.objectKey())
                .refNo(change.changeNo())
                .summary(what + "：" + type.label() + "“" + change.objectName() + "”");
    }

    /** 提交、生效时记的变更前内容。 */
    static AuditValues before(ReviewableChangeType type, ParamChange change, Integer versionNo) {
        AuditValues.Builder values = AuditValues.builder();
        if (type.auditValues()) {
            values.platformParam("content", change.beforeValue());
        }
        if (versionNo != null) {
            values.put("versionNo", versionNo);
        }
        return values.build();
    }

    /** 提交、生效时记的变更后内容。 */
    static AuditValues after(ReviewableChangeType type, ParamChange change, ParamChangeStatus status,
            Integer versionNo) {
        return after(type, change, status, versionNo, null);
    }

    /**
     * 同上，多记一项变更单编号：“一起改”的几条变更各记各的，靠这一项认出是同一张变更单。
     *
     * @param pairNo 变更单编号；还不知道、或者不是一起改时为 null
     */
    static AuditValues after(ReviewableChangeType type, ParamChange change, ParamChangeStatus status,
            Integer versionNo, String pairNo) {
        return after(type, change, status, versionNo, pairNo, null);
    }

    /**
     * 同上，生效时多记一项：实际跟着改了哪些别的对象（{@link ParamChangeFollowUp}）。
     *
     * @param followedUp 生效时实际跟着改的；没有要跟着改的为 null
     */
    static AuditValues after(ReviewableChangeType type, ParamChange change, ParamChangeStatus status,
            Integer versionNo, String pairNo, ParamChangeImpact followedUp) {
        AuditValues.Builder values = AuditValues.builder();
        if (type.auditValues()) {
            values.platformParam("content", change.afterValue());
        }
        values.put("status", status);
        values.put("direction", change.direction());
        if (change.effectiveAt() != null) {
            values.put("effectiveAt", change.effectiveAt());
        }
        if (change.announceOn()) {
            values.put(ANNOUNCE_DAYS, change.announceDays());
        }
        if (change.announceOff()) {
            // 关闭公告的原因是提交的人填的说明，随变更单给复核人看，也留在审计里
            values.put(ANNOUNCE_OFF, true);
            values.put(ANNOUNCE_OFF_REASON, change.announceOffReason());
        }
        if (versionNo != null) {
            values.put("versionNo", versionNo);
        }
        if (pairNo != null) {
            values.put(PAIR_NO, pairNo);
        }
        ParamChangeImpact impact = submittedImpact(change);
        if (impact != null) {
            values.put(IMPACT_COUNT, impact.items().size());
            if (!impact.items().isEmpty()) {
                values.putCodes(IMPACT_OBJECTS, impact.objectKeys());
            }
        }
        if (followedUp != null) {
            values.put(FOLLOW_UP_COUNT, followedUp.items().size());
            if (!followedUp.items().isEmpty()) {
                values.putCodes(FOLLOW_UP_OBJECTS, followedUp.objectKeys());
            }
        }
        return values.build();
    }

    /** 变更单上存的影响说明；没有、或者读不懂（不该有）时为 null，留痕不因为它失败。 */
    private static ParamChangeImpact submittedImpact(ParamChange change) {
        try {
            return ParamChangeImpact.parse(change.impact());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** 只改状态的动作（复核、驳回、撤回）记的前后值。 */
    static AuditValues status(ParamChangeStatus status) {
        return AuditValues.builder().put("status", status).build();
    }

    /** “一起改”里只改状态的动作记的变更后的值：状态和变更单编号。 */
    static AuditValues status(ParamChangeStatus status, String pairNo) {
        return AuditValues.builder().put("status", status).put(PAIR_NO, pairNo).build();
    }

    /**
     * 撤销申请的各个动作（申请、复核通过、驳回、随变更生效自动关闭）记的前后值：变更的状态和撤销申请走到哪了。
     *
     * @param cancelStatus 撤销申请的状态；还没有申请（申请这个动作的变更前）为 null
     * @param pairNo       变更单编号；不是一起改时为 null
     */
    static AuditValues cancel(ParamChangeStatus status, ParamCancelStatus cancelStatus, String pairNo) {
        AuditValues.Builder values = AuditValues.builder().put("status", status);
        if (cancelStatus != null) {
            values.put(CANCEL_STATUS, cancelStatus);
        }
        if (pairNo != null) {
            values.put(PAIR_NO, pairNo);
        }
        return values.build();
    }

    /** 撤销申请随变更生效自动关闭以后的值。 */
    static AuditValues cancelClosed(String pairNo) {
        AuditValues.Builder values = AuditValues.builder().put("status", ParamChangeStatus.EFFECTIVE)
                .put(CANCEL_STATUS, ParamCancelStatus.CLOSED).put(CANCEL_NOTE, ParamCancelStatus.CLOSED_NOTE);
        if (pairNo != null) {
            values.put(PAIR_NO, pairNo);
        }
        return values.build();
    }
}
