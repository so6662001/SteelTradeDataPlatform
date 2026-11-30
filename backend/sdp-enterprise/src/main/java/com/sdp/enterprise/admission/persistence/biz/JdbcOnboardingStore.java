package com.sdp.enterprise.admission.persistence.biz;

import com.sdp.enterprise.admission.OnboardingStep;
import com.sdp.enterprise.admission.OnboardingStepState;
import com.sdp.enterprise.admission.OnboardingStepStatus;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 入驻步骤进度的读写。一家企业最多九行，都按主键读写；没有行就是那一步还没开始。
 */
public final class JdbcOnboardingStore {

    public static final String DEFAULT_STEP = "enterprise_onboarding_step";

    private static final RowMapper<OnboardingStepState> MAPPER = (rs, rowNum) -> new OnboardingStepState(
            OnboardingStep.valueOf(rs.getString("step_code")), OnboardingStepStatus.valueOf(rs.getString("status")),
            rs.getObject("started_at", LocalDateTime.class), rs.getObject("completed_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;
    private final String step;

    public JdbcOnboardingStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, AdmissionTables.DEFAULT);
    }

    public JdbcOnboardingStore(JdbcTemplate bizJdbcTemplate, AdmissionTables tables) {
        this.jdbc = bizJdbcTemplate;
        this.step = tables.onboardingStep();
    }

    /** 一家企业已经开始或完成的步骤。 */
    public List<OnboardingStepState> stepsOf(long enterpriseId) {
        return jdbc.query(stepsOfSql(), MAPPER, enterpriseId);
    }

    /** 一家企业的一个步骤；还没开始是空。 */
    public Optional<OnboardingStepState> find(long enterpriseId, OnboardingStep onboardingStep) {
        return jdbc.query(findSql(), MAPPER, enterpriseId, onboardingStep.name()).stream().findFirst();
    }

    /**
     * 这一步还没有行就插入一行：completedAt 为 null 是进行中，不为 null 是已完成。已经有行就什么都不做。
     * 只用插入权限（下游业务服务的账号对这张表没有更新权限）。
     *
     * @return 插入了没有
     */
    public boolean insertIfAbsent(long enterpriseId, OnboardingStep onboardingStep, LocalDateTime startedAt,
            LocalDateTime completedAt, LocalDateTime now) {
        OnboardingStepStatus status = completedAt == null ? OnboardingStepStatus.DOING : OnboardingStepStatus.DONE;
        return jdbc.update("INSERT IGNORE INTO " + step
                + " (enterprise_id, step_code, status, started_at, completed_at, updated_at) VALUES (?, ?, ?, ?, ?, ?)",
                enterpriseId, onboardingStep.name(), status.name(), startedAt, completedAt, now) == 1;
    }

    /** 进行中的改成已完成。不是进行中的不动。 */
    public boolean complete(long enterpriseId, OnboardingStep onboardingStep, LocalDateTime now) {
        return jdbc.update("UPDATE " + step + " SET status = ?, completed_at = ?, updated_at = ? "
                + "WHERE enterprise_id = ? AND step_code = ? AND status = ?",
                OnboardingStepStatus.DONE.name(), now, now, enterpriseId, onboardingStep.name(),
                OnboardingStepStatus.DOING.name()) == 1;
    }

    /** 已完成的放回进行中（例如映射又出现了没处理的条目）。不是已完成的不动。 */
    public boolean reopen(long enterpriseId, OnboardingStep onboardingStep, LocalDateTime now) {
        return jdbc.update("UPDATE " + step + " SET status = ?, completed_at = NULL, updated_at = ? "
                + "WHERE enterprise_id = ? AND step_code = ? AND status = ?",
                OnboardingStepStatus.DOING.name(), now, enterpriseId, onboardingStep.name(),
                OnboardingStepStatus.DONE.name()) == 1;
    }

    String findSql() {
        return "SELECT step_code, status, started_at, completed_at FROM " + step
                + " WHERE enterprise_id = ? AND step_code = ?";
    }

    String stepsOfSql() {
        return "SELECT step_code, status, started_at, completed_at FROM " + step + " WHERE enterprise_id = ?";
    }
}
