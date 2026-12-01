package com.sdp.enterprise.qualification;

import com.sdp.common.context.CurrentUser;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * “资格变更”的申请（{@link ApplicationType#CHANGE}）有了结论以后交给谁接着办。可见范围变更（SM-02）实现它：
 * 资格审核通过，变更单从待资格审核到待复核；不通过，到已驳回。
 *
 * <p>都在审核的那个业务库事务里调：这里抛出异常，审核的结论一起回滚，不会出现申请有了结论而变更单还停在原地。
 */
public interface QualificationChangeReviewHook {

    /** 没有人接：应用里没有可见范围变更时用，什么都不做。 */
    QualificationChangeReviewHook NONE = new QualificationChangeReviewHook() {
        @Override
        public void passed(QualificationApplication application, List<ApplicationCategory> registered,
                CurrentUser reviewer, String basis, LocalDateTime now) {
        }

        @Override
        public void rejected(QualificationApplication application, CurrentUser reviewer, String basis,
                LocalDateTime now) {
        }

        @Override
        public Optional<LocalDateTime> registeredAt(long applicationId) {
            return Optional.empty();
        }
    };

    /**
     * 复核通过了。
     *
     * @param application 变更以后的申请
     * @param registered  初审结论是登记的大类，带核实的自产品名
     * @param reviewer    复核的运营
     */
    void passed(QualificationApplication application, List<ApplicationCategory> registered, CurrentUser reviewer,
            String basis, LocalDateTime now);

    /** 初审或者复核驳回了。 */
    void rejected(QualificationApplication application, CurrentUser reviewer, String basis, LocalDateTime now);

    /**
     * 这份申请要增加的大类是什么时候登记到资格上的（变更单到生效日执行的时间）；还没有登记、没有这份申请为空。
     * 到期复核通过时用它分清：一个这次没有申报的大类，是厂家不要了，还是这份到期复核提交以后才加上的。
     */
    Optional<LocalDateTime> registeredAt(long applicationId);
}
