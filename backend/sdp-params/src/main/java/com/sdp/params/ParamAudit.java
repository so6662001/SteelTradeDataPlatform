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
        return values.build();
    }

    /** 只改状态的动作（复核、驳回、撤回、撤销）记的前后值。 */
    static AuditValues status(ParamChangeStatus status) {
        return AuditValues.builder().put("status", status).build();
    }
}
