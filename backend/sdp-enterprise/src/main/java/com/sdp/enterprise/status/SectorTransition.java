package com.sdp.enterprise.status;

import static com.sdp.enterprise.status.SectorStatus.EXITED;
import static com.sdp.enterprise.status.SectorStatus.EXITING;
import static com.sdp.enterprise.status.SectorStatus.NORMAL;
import static com.sdp.enterprise.status.SectorStatus.ONBOARDING;
import static com.sdp.enterprise.status.SectorStatus.PAUSED;
import static com.sdp.enterprise.status.StatusActorType.ENTERPRISE;
import static com.sdp.enterprise.status.StatusActorType.OPERATOR;
import static com.sdp.enterprise.status.StatusActorType.SYSTEM;

import java.util.Set;

/**
 * SM-04 的全部转换：从哪些状态出发、到哪个状态、哪一方可以触发。只有这里列的能走，其余一律不允许。
 * 有测试对着 PRD 04 的状态图逐条核对，一条不多一条不少。
 *
 * <p>触发方里有两处是 SM-04 的转换表没有、但 PRD 留了口子的：
 * <ul>
 *   <li>运营暂停：SM-04 的说明写明保留这个操作，须写明依据并留痕，效果和“已暂停”相同；</li>
 *   <li>运营恢复〔自行决定〕：运营暂停的企业要有人能恢复。运营暂停的只能运营恢复，企业自己暂停的只能企业管理员恢复，
 *       否则运营的暂停等于没有。运营“办理退出”PRD 列为待确认（09 第 6.4 节第 1 条），这里不支持。</li>
 * </ul>
 * 名字会写进业务库和事件，定了以后不要改名。
 */
public enum SectorTransition {

    /** 准入通过：第一次进入板块。出发时还没有板块状态。 */
    ADMIT("准入通过", Set.of(), ONBOARDING, Set.of(OPERATOR, SYSTEM)),
    FIRST_VALID_REPORT("首次有效报送", Set.of(ONBOARDING), NORMAL, Set.of(SYSTEM)),
    PAUSE("暂停", Set.of(NORMAL), PAUSED, Set.of(ENTERPRISE, OPERATOR)),
    RESUME("恢复", Set.of(PAUSED), NORMAL, Set.of(ENTERPRISE, OPERATOR)),
    REQUEST_EXIT("申请退出", Set.of(NORMAL, PAUSED, ONBOARDING), EXITING, Set.of(ENTERPRISE)),
    WITHDRAW_EXIT("冷静期内撤回", Set.of(EXITING), PAUSED, Set.of(ENTERPRISE)),
    COMPLETE_EXIT("冷静期结束", Set.of(EXITING), EXITED, Set.of(SYSTEM)),
    READMIT("重新认证、签约、联调", Set.of(EXITED), ONBOARDING, Set.of(OPERATOR, SYSTEM));

    private final String label;
    private final Set<SectorStatus> from;
    private final SectorStatus to;
    private final Set<StatusActorType> triggers;

    SectorTransition(String label, Set<SectorStatus> from, SectorStatus to, Set<StatusActorType> triggers) {
        this.label = label;
        this.from = from;
        this.to = to;
        this.triggers = triggers;
    }

    public String label() {
        return label;
    }

    /** 可以从哪些状态出发。空集合的意思是出发时还没有板块状态（{@link #ADMIT}）。 */
    public Set<SectorStatus> from() {
        return from;
    }

    public SectorStatus to() {
        return to;
    }

    public Set<StatusActorType> triggers() {
        return triggers;
    }
}
