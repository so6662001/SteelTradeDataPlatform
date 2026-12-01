package com.sdp.params;

import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.params.ReviewableChangeType;

/**
 * 变更留痕的写法：提交、复核、驳回、撤回、撤销、生效各记一条，动作取变更类型自己的审计动作
 * （平台参数是“后台参数变更”），对象是“变更类型 + 对象键”，关联单号是申请编号。
 * 内容是平台自己定的参数和规则，照原样记（太长的由审计组件截断）；类型声明了内容里有企业经营数据的不记内容。
 */
final class ParamAudit {

    /** “两项一起改”的变更单编号在前后值里的名字。 */
    static final String PAIR_NO = "pairChangeNo";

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
     * 同上，多记一项变更单编号：“两项一起改”的两条变更各记各的，靠这一项认出是同一张变更单。
     *
     * @param pairNo 变更单编号（主的一条的申请编号）；还不知道、或者不是两项一起改时为 null
     */
    static AuditValues after(ReviewableChangeType type, ParamChange change, ParamChangeStatus status,
            Integer versionNo, String pairNo) {
        AuditValues.Builder values = AuditValues.builder();
        if (type.auditValues()) {
            values.platformParam("content", change.afterValue());
        }
        values.put("status", status);
        values.put("direction", change.direction());
        if (change.effectiveAt() != null) {
            values.put("effectiveAt", change.effectiveAt());
        }
        if (versionNo != null) {
            values.put("versionNo", versionNo);
        }
        if (pairNo != null) {
            values.put(PAIR_NO, pairNo);
        }
        return values.build();
    }

    /** 只改状态的动作（复核、驳回、撤回、撤销）记的前后值。 */
    static AuditValues status(ParamChangeStatus status) {
        return AuditValues.builder().put("status", status).build();
    }

    /** “两项一起改”里只改状态的动作记的变更后的值：状态和变更单编号。 */
    static AuditValues status(ParamChangeStatus status, String pairNo) {
        return AuditValues.builder().put("status", status).put(PAIR_NO, pairNo).build();
    }
}
