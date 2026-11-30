package com.sdp.enterprise.ops;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditCategory;
import com.sdp.enterprise.EnterpriseErrorCode;
import com.sdp.enterprise.status.SectorStatus;
import com.sdp.enterprise.status.SectorTransition;
import com.sdp.enterprise.status.StatusActorType;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/**
 * 这个任务加的错误码、审计动作，和状态变更记录里“是谁操作的”的算法。不连数据库。
 */
class EnterpriseOpsModelTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 30, 10, 0);

    private static StatusChange change(SectorTransition transition, StatusActorType actorType, Long actorUserId) {
        return new StatusChange(9_560_003L, 4, transition, SectorStatus.EXITING, SectorStatus.EXITED, actorType,
                actorUserId, "写的依据里可能有企业的事", AT);
    }

    @Test
    void 运营侧的错误码_编号和状态固定不变() {
        assertThat(EnterpriseErrorCode.OPERATOR_PAUSE_DISABLED.code()).isEqualTo(3681);
        assertThat(EnterpriseErrorCode.OPERATOR_PAUSE_DISABLED.httpStatus()).isEqualTo(409);
        assertThat(EnterpriseErrorCode.INGEST_QUOTA_OUT_OF_RANGE.code()).isEqualTo(3682);
        assertThat(EnterpriseErrorCode.INGEST_QUOTA_OUT_OF_RANGE.httpStatus()).isEqualTo(400);
        assertThat(EnterpriseErrorCode.INGEST_QUOTA_CONFLICT.code()).isEqualTo(3683);
        assertThat(EnterpriseErrorCode.INGEST_QUOTA_CONFLICT.httpStatus()).isEqualTo(409);
        assertThat(EnterpriseErrorCode.INGEST_QUOTA_UNCHANGED.code()).isEqualTo(3684);
        assertThat(EnterpriseErrorCode.INGEST_QUOTA_UNCHANGED.httpStatus()).isEqualTo(409);
        assertThat(EnterpriseErrorCode.AFFILIATE_NAME_MISMATCH.code()).isEqualTo(3685);
        assertThat(EnterpriseErrorCode.AFFILIATE_NAME_MISMATCH.httpStatus()).isEqualTo(409);
        assertThat(EnterpriseErrorCode.GROUP_ENTERPRISE_NOT_FOUND.code()).isEqualTo(3686);
        assertThat(EnterpriseErrorCode.GROUP_ENTERPRISE_NOT_FOUND.httpStatus()).isEqualTo(404);
        assertThat(EnterpriseErrorCode.GROUP_ENTERPRISE_AMBIGUOUS.code()).isEqualTo(3687);
        assertThat(EnterpriseErrorCode.GROUP_ENTERPRISE_AMBIGUOUS.httpStatus()).isEqualTo(409);
    }

    @Test
    void 限流配额调整的审计动作归在后台参数变更() {
        assertThat(AuditAction.INGEST_QUOTA_CHANGE.category()).isEqualTo(AuditCategory.PARAM_CHANGE);
        assertThat(AuditAction.INGEST_QUOTA_CHANGE.label()).isNotBlank();
    }

    @Test
    void 状态变更记录_运营办理的退出看得出是运营办的_到期自动办结的是系统() {
        assertThat(change(SectorTransition.COMPLETE_EXIT, StatusActorType.SYSTEM, 9_100_031L).operatedBy())
                .isEqualTo(StatusActorType.OPERATOR);
        assertThat(change(SectorTransition.COMPLETE_EXIT, StatusActorType.SYSTEM, null).operatedBy())
                .isEqualTo(StatusActorType.SYSTEM);
    }

    @Test
    void 状态变更记录_其余的转换是谁触发的就是谁() {
        assertThat(change(SectorTransition.PAUSE, StatusActorType.OPERATOR, 9_100_031L).operatedBy())
                .isEqualTo(StatusActorType.OPERATOR);
        assertThat(change(SectorTransition.PAUSE, StatusActorType.ENTERPRISE, 95_600_031L).operatedBy())
                .isEqualTo(StatusActorType.ENTERPRISE);
        assertThat(change(SectorTransition.FIRST_VALID_REPORT, StatusActorType.SYSTEM, null).operatedBy())
                .isEqualTo(StatusActorType.SYSTEM);
        assertThat(change(SectorTransition.ADMIT, StatusActorType.OPERATOR, 9_100_031L).operatedBy())
                .isEqualTo(StatusActorType.OPERATOR);
    }

    @Test
    void 状态变更记录_依据不进日志() {
        assertThat(change(SectorTransition.PAUSE, StatusActorType.OPERATOR, 1L).toString()).doesNotContain("依据");
    }
}
