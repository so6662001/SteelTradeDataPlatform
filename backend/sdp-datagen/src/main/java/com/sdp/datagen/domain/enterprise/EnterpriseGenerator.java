package com.sdp.datagen.domain.enterprise;

import com.sdp.common.app.SdpDatabase;
import com.sdp.datagen.core.DomainGenerator;
import com.sdp.datagen.core.GenContext;
import com.sdp.datagen.core.GenIds;
import com.sdp.datagen.core.GenRandom;
import com.sdp.datagen.core.RowSink;
import com.sdp.datagen.core.TablePlan;
import com.sdp.datagen.core.TableSpec;
import com.sdp.datagen.domain.enterprise.EnterpriseLayout.StatusPlan;
import com.sdp.datagen.scale.ScaleProfile;
import com.sdp.enterprise.EnterpriseProperties;
import com.sdp.enterprise.EnterpriseSource;
import com.sdp.enterprise.EnterpriseType;
import com.sdp.enterprise.buyer.MemberStatus;
import com.sdp.enterprise.status.DownstreamStatus;
import com.sdp.enterprise.status.SectorCommand;
import com.sdp.enterprise.status.SectorStateMachine;
import com.sdp.enterprise.status.SectorStatus;
import com.sdp.enterprise.status.SectorTransition;
import com.sdp.enterprise.status.StatusActorType;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 企业：企业板块档案、下游企业的板块状态、状态变更事件。家数和每家的属性按 {@link EnterpriseLayout}。
 *
 * <p>板块状态不是直接写一个结果，而是用企业模块自己的状态机（{@link SectorStateMachine}）一步一步走出来的：
 * 准入通过、首次有效报送、暂停、申请退出……每走一步留一条事件。这样状态行、事件行和真的操作留下来的一样，
 * 状态机的规则以后改了，这里造不出来不合规则的数据（会直接报错）。
 *
 * <p>事件一律写成“已经发出”：这些是造出来的历史，不该在环境起来以后被补发器当成新事件发通知。
 */
public final class EnterpriseGenerator implements DomainGenerator {

    public static final TableSpec ENTERPRISE = TableSpec.of(SdpDatabase.BIZ, "enterprise", "enterprise_id", "name",
            "credit_code", "upstream_identity", "downstream_identity", "enterprise_type", "source", "joined_at",
            "certified_at", "cert_synced_at", "profile_version", "created_at", "updated_at");
    public static final TableSpec STATUS = TableSpec.of(SdpDatabase.BIZ, "enterprise_downstream_status",
            "enterprise_id", "status", "status_version", "status_changed_at", "paused_by", "exit_requested_at",
            "cooling_off_ends_at", "created_at", "updated_at");
    public static final TableSpec EVENT = TableSpec.of(SdpDatabase.BIZ, "enterprise_status_event", "enterprise_id",
            "status_version", "event_id", "transition", "from_status", "to_status", "actor_type", "actor_user_id",
            "reason", "paused_by", "cooling_off_ends_at", "occurred_at", "dispatch_state", "dispatch_attempts",
            "claimed_until", "dispatched_at");

    /** 每个单元多少家企业。一家企业最多 1 + 1 + 4 行，一个单元一千来行。 */
    static final int UNIT_SIZE = 200;

    private static final Duration COOLING_OFF = Duration.ofDays(new EnterpriseProperties().getExitCoolingOffDays());
    private static final String OPERATOR_REASON = "造数：运营核查期间暂停";

    /**
     * 一家企业的档案。
     *
     * @param downstreamIndex 它是第几家下游企业；没有下游身份为 -1
     */
    public record Profile(long enterpriseId, String name, String creditCode, boolean upstream, boolean downstream,
            EnterpriseType type, EnterpriseSource source, LocalDateTime joinedAt, int downstreamIndex) {
    }

    /** 状态走的一步：走完以后的状态，以及这一步是谁、为什么走的。 */
    public record Step(SectorTransition transition, SectorStatus from, DownstreamStatus after, StatusActorType actor,
            Long actorUserId, String reason) {
    }

    @Override
    public String name() {
        return "enterprise";
    }

    @Override
    public String title() {
        return "企业";
    }

    @Override
    public List<TableSpec> tables() {
        return List.of(ENTERPRISE, STATUS, EVENT);
    }

    @Override
    public List<TablePlan> plan(ScaleProfile profile) {
        EnterpriseLayout layout = EnterpriseLayout.of(profile, new GenRandom(0));
        long events = 0;
        for (StatusPlan plan : StatusPlan.values()) {
            events += layout.enterprises(plan) * plan.events();
        }
        return List.of(
                TablePlan.of(ENTERPRISE, layout.total(), "下游 " + layout.downstream() + " 家、有效上游（数据池）"
                        + layout.pools() + " 家是第 4 节的数；其中 " + layout.dual() + " 家两种身份都有，另有 "
                        + layout.mergedMills() + " 家已归并的关联钢厂（自定）"),
                TablePlan.of(STATUS, layout.downstream(), "每家下游企业一行"),
                TablePlan.of(EVENT, events, "按自定的板块状态分布，每家 1 到 4 条"));
    }

    @Override
    public int units(GenContext context) {
        return (EnterpriseLayout.of(context).total() + UNIT_SIZE - 1) / UNIT_SIZE;
    }

    @Override
    public void generate(GenContext context, int unit, RowSink sink) {
        EnterpriseLayout layout = EnterpriseLayout.of(context);
        int from = unit * UNIT_SIZE;
        int to = Math.min(layout.total(), from + UNIT_SIZE);
        List<Object[]> enterprises = new ArrayList<>();
        List<Object[]> statuses = new ArrayList<>();
        List<Object[]> events = new ArrayList<>();
        for (int e = from; e < to; e++) {
            Profile profile = profile(context, layout, e);
            enterprises.add(new Object[] {profile.enterpriseId(), profile.name(), profile.creditCode(),
                    profile.upstream() ? 1 : 0, profile.downstream() ? 1 : 0, profile.type().name(),
                    profile.source() == null ? null : profile.source().name(), profile.joinedAt(),
                    profile.joinedAt().minusHours(1), profile.joinedAt(), 1L, profile.joinedAt(), profile.joinedAt()});
            if (!profile.downstream()) {
                continue;
            }
            List<Step> history = history(context, layout, profile);
            DownstreamStatus current = history.get(history.size() - 1).after();
            statuses.add(new Object[] {current.enterpriseId(), current.status().name(), current.statusVersion(),
                    current.statusChangedAt(), name(current.pausedBy()), current.exitRequestedAt(),
                    current.coolingOffEndsAt(), profile.joinedAt(), current.statusChangedAt()});
            for (Step step : history) {
                DownstreamStatus after = step.after();
                events.add(new Object[] {after.enterpriseId(), after.statusVersion(),
                        GenIds.eventId(after.enterpriseId(), after.statusVersion()), step.transition().name(),
                        name(step.from()), after.status().name(), step.actor().name(), step.actorUserId(),
                        step.reason(), name(after.pausedBy()), after.coolingOffEndsAt(), after.statusChangedAt(),
                        1, 0, null, after.statusChangedAt()});
            }
        }
        sink.write(ENTERPRISE, enterprises);
        sink.write(STATUS, statuses);
        sink.write(EVENT, events);
    }

    /**
     * 第 e 家企业（从 0 起：先是有上游身份的，再是只有下游身份的）的档案。
     */
    public static Profile profile(GenContext context, EnterpriseLayout layout, int e) {
        boolean upstream = e < layout.upstream();
        int downstreamIndex = upstream ? (layout.isDual(e) ? e : -1) : layout.dual() + (e - layout.upstream());
        boolean downstream = downstreamIndex >= 0;
        long enterpriseId = upstream ? layout.upstreamId(e) : layout.pureDownstreamId(e - layout.upstream());
        StatusPlan plan = downstream ? layout.statusPlanOf(downstreamIndex) : null;

        String name;
        EnterpriseType type;
        if (upstream) {
            name = GenIds.NAME_PREFIX + (layout.isMergedMill(e) ? "关联钢厂" : "厂家") + String.format("%04d", e + 1)
                    + "钢铁有限公司";
            type = EnterpriseType.MANUFACTURER;
        } else {
            int j = e - layout.upstream();
            name = GenIds.NAME_PREFIX + layout.sizeOf(downstreamIndex).label() + "钢贸" + String.format("%06d", j + 1)
                    + "有限公司";
            EnterpriseLayout.Slot slot = layout.slotOfPureDownstream(j);
            if (slot != null && slot.status() == MemberStatus.ACTIVE) {
                type = EnterpriseType.AFFILIATED_TRADER;
            } else {
                // 身份类型是运营认定的，刚准入、还在入驻中的企业还没认定
                type = plan == StatusPlan.ONBOARDING ? EnterpriseType.UNDETERMINED : EnterpriseType.TRADER;
            }
        }

        GenRandom random = context.random();
        LocalDateTime joinedAt;
        if (plan == StatusPlan.ONBOARDING) {
            joinedAt = context.asOfStart().minusDays(random.between("enterprise.joinedAt", e, 0, 1, 14));
        } else {
            // 别的企业都在历史窗口开始以前入驻，至少早 30 天：后面暂停、恢复这些事都排在窗口开始以前，不会排到基准日期以后
            joinedAt = context.windowStart().atStartOfDay()
                    .minusDays(random.between("enterprise.joinedAt", e, 0, 30, 209));
        }
        joinedAt = joinedAt.plusHours(9).plusMinutes(random.below("enterprise.joinedAt", e, 1, 480));
        return new Profile(enterpriseId, name, GenIds.creditCode(enterpriseId), upstream, downstream, type,
                downstream ? layout.sourceOf(downstreamIndex) : null, joinedAt, downstreamIndex);
    }

    /** 一家下游企业的板块状态从准入走到今天的每一步。最后一步走完就是它现在的状态。 */
    public static List<Step> history(GenContext context, EnterpriseLayout layout, Profile profile) {
        if (!profile.downstream()) {
            throw new IllegalArgumentException("没有下游身份的企业没有板块状态：" + profile.enterpriseId());
        }
        GenRandom random = context.random();
        long id = profile.enterpriseId();
        StatusPlan plan = layout.statusPlanOf(profile.downstreamIndex());
        History history = new History(id);
        history.step(SectorCommand.of(SectorTransition.ADMIT, StatusActorType.SYSTEM), profile.joinedAt());
        if (plan == StatusPlan.ONBOARDING) {
            return history.steps;
        }
        LocalDateTime firstReport = profile.joinedAt().plusDays(1).plusMinutes(random.below("enterprise.report", id, 0,
                300));
        history.step(SectorCommand.of(SectorTransition.FIRST_VALID_REPORT, StatusActorType.SYSTEM), firstReport);
        LocalDateTime recent = context.asOfStart().plusHours(10).plusMinutes(random.below("enterprise.recent", id, 0,
                360));
        switch (plan) {
            case NORMAL_RESUMED -> {
                LocalDateTime pausedAt = firstReport.plusDays(random.between("enterprise.pause", id, 0, 2, 9));
                history.step(SectorCommand.enterprisePause(true), pausedAt);
                history.step(SectorCommand.of(SectorTransition.RESUME, StatusActorType.ENTERPRISE),
                        pausedAt.plusDays(random.between("enterprise.pause", id, 1, 1, 6)));
            }
            case PAUSED_BY_ENTERPRISE -> history.step(SectorCommand.enterprisePause(true),
                    recent.minusDays(random.between("enterprise.pause", id, 0, 2, 20)));
            case PAUSED_BY_OPERATOR -> history.step(
                    SectorCommand.withReason(SectorTransition.PAUSE, StatusActorType.OPERATOR, OPERATOR_REASON),
                    recent.minusDays(random.between("enterprise.pause", id, 0, 2, 20)));
            // 冷静期按企业模块的默认值算。还在冷静期里的，申请退出不超过 5 天，到基准日期时冷静期还没结束
            case EXITING -> history.step(SectorCommand.of(SectorTransition.REQUEST_EXIT, StatusActorType.ENTERPRISE),
                    recent.minusDays(random.between("enterprise.exit", id, 0, 1, 5)));
            case EXITED -> {
                LocalDateTime requestedAt = recent.minusDays(random.between("enterprise.exit", id, 0, 10, 25));
                history.step(SectorCommand.of(SectorTransition.REQUEST_EXIT, StatusActorType.ENTERPRISE), requestedAt);
                history.step(SectorCommand.of(SectorTransition.COMPLETE_EXIT, StatusActorType.SYSTEM),
                        requestedAt.plus(COOLING_OFF).plusMinutes(random.between("enterprise.exit", id, 1, 1, 30)));
            }
            default -> {
                // NORMAL：首次有效报送以后一直正常
            }
        }
        return history.steps;
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }

    /** 用状态机一步一步往前走，把每一步记下来。 */
    private static final class History {

        private final long enterpriseId;
        private final List<Step> steps = new ArrayList<>();
        private DownstreamStatus current;

        private History(long enterpriseId) {
            this.enterpriseId = enterpriseId;
        }

        private void step(SectorCommand command, LocalDateTime at) {
            SectorStatus from = current == null ? null : current.status();
            DownstreamStatus next = SectorStateMachine.next(enterpriseId, current, command, at, COOLING_OFF);
            Long actorUserId = switch (command.actor()) {
                case OPERATOR -> GenIds.OPERATOR_A;
                case ENTERPRISE -> GenIds.ENTERPRISE_ADMIN;
                case SYSTEM -> null;
            };
            steps.add(new Step(command.transition(), from, next, command.actor(), actorUserId, command.reason()));
            current = next;
        }
    }
}
