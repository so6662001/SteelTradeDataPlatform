package com.sdp.enterprise.admission;

import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.Permissions;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.error.BizException;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.admission.persistence.biz.JdbcAdmissionStore;
import com.sdp.enterprise.admission.persistence.biz.JdbcOnboardingStore;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 入驻步骤的进度（DN-04）：看进度，以及给办理各个步骤的业务动作标进度的入口。
 *
 * <p>这里只记“哪一步开始了、完成了”，不管那一步本身怎么办。标进度的三个方法是内部入口，
 * 给别的流程在自己的业务动作成功时调用（放在它们自己的业务库事务里调，就和业务动作一起成败），权限由调用的流程负责。
 * 重复调用没有副作用：已经开始的再标开始、已经完成的再标完成都不动。
 *
 * <p>准入通过以前只能标“确认带动关系”“企业认证”“签署协议”三步，别的步骤要准入通过以后才能办，否则报 3656。
 */
public class OnboardingProgressService {

    private final JdbcOnboardingStore steps;
    private final JdbcAdmissionStore admissions;
    private final TransactionOperations bizTransaction;
    private final Clock clock;

    public OnboardingProgressService(JdbcOnboardingStore steps, JdbcAdmissionStore admissions,
            TransactionOperations bizTransaction, Clock clock) {
        this.steps = steps;
        this.admissions = admissions;
        this.bizTransaction = bizTransaction;
        this.clock = clock;
    }

    /** 登录的人所在企业的入驻进度。要有工作台的查看权限；企业取登录态，不接受传入。 */
    public OnboardingProgress mine() {
        CurrentUser user = Permissions.require(Feature.DN_WORKBENCH, AccessLevel.READ);
        return of(user.enterpriseId());
    }

    /** 一家企业的入驻进度。内部入口，权限由调用方负责。 */
    public OnboardingProgress of(long enterpriseId) {
        Optional<AdmissionApplication> admission = admissions.findByEnterprise(enterpriseId);
        Map<OnboardingStep, OnboardingStepState> recorded = new EnumMap<>(OnboardingStep.class);
        steps.stepsOf(enterpriseId).forEach(state -> recorded.put(state.step(), state));
        List<OnboardingStepState> shown = new ArrayList<>();
        for (OnboardingStep step : OnboardingStep.values()) {
            OnboardingStepState state = recorded.get(step);
            if (state != null) {
                shown.add(state);
            } else if (step.always()) {
                shown.add(OnboardingStepState.todo(step));
            }
        }
        return new OnboardingProgress(enterpriseId, admission.map(AdmissionApplication::status).orElse(null),
                admission.map(AdmissionApplication::nonSteelOnly).orElse(false), shown);
    }

    /** 这一步开始办了：未开始的变成进行中，已经在进行中或已完成的不动。 */
    public void markStarted(long enterpriseId, OnboardingStep step) {
        bizTransaction.executeWithoutResult(tx -> {
            requireAvailable(enterpriseId, step);
            LocalDateTime now = EnterpriseTime.now(clock);
            steps.insertIfAbsent(enterpriseId, step, now, null, now);
        });
    }

    /** 这一步办完了：未开始、进行中的变成已完成，已经完成的不动（完成时间不改）。 */
    public void markCompleted(long enterpriseId, OnboardingStep step) {
        bizTransaction.executeWithoutResult(tx -> {
            requireAvailable(enterpriseId, step);
            LocalDateTime now = EnterpriseTime.now(clock);
            Optional<OnboardingStepState> current = steps.find(enterpriseId, step);
            if (current.isEmpty() && steps.insertIfAbsent(enterpriseId, step, now, now, now)) {
                return;
            }
            // 已经完成的不去碰：这样只做插入的账号（下游业务服务）重复确认协议时不会用到更新
            if (current.isEmpty() || current.get().status() == OnboardingStepStatus.DOING) {
                steps.complete(enterpriseId, step, now);
            }
        });
    }

    /** 已完成的步骤又有事要办了（例如映射又出现了没处理的条目）：放回进行中。不是已完成的不动。 */
    public void reopen(long enterpriseId, OnboardingStep step) {
        bizTransaction.executeWithoutResult(tx -> {
            requireAvailable(enterpriseId, step);
            steps.reopen(enterpriseId, step, EnterpriseTime.now(clock));
        });
    }

    private void requireAvailable(long enterpriseId, OnboardingStep step) {
        if (!step.afterAdmission()) {
            return;
        }
        boolean approved = admissions.findByEnterprise(enterpriseId)
                .map(admission -> admission.status() == AdmissionStatus.APPROVED).orElse(false);
        if (!approved) {
            throw new BizException(AdmissionErrorCode.ONBOARDING_STEP_NOT_AVAILABLE);
        }
    }
}
