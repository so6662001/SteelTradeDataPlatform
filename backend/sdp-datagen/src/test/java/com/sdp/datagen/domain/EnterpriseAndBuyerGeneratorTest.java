package com.sdp.datagen.domain;

import static com.sdp.datagen.core.GenTestSupport.value;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.datagen.core.GenContext;
import com.sdp.datagen.core.GenIds;
import com.sdp.datagen.core.GenRandom;
import com.sdp.datagen.core.GenTestSupport;
import com.sdp.datagen.core.TablePlan;
import com.sdp.datagen.core.TableSpec;
import com.sdp.datagen.domain.buyer.BuyerGenerator;
import com.sdp.datagen.domain.enterprise.EnterpriseGenerator;
import com.sdp.datagen.domain.enterprise.EnterpriseLayout;
import com.sdp.datagen.domain.enterprise.EnterpriseLayout.StatusPlan;
import com.sdp.datagen.scale.ScaleProfile;
import com.sdp.datagen.scale.ScaleTier;
import com.sdp.datagen.scale.SizeClass;
import com.sdp.enterprise.EnterpriseSource;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.buyer.MemberStatus;
import com.sdp.enterprise.status.SectorStatus;
import com.sdp.enterprise.status.SectorTransition;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * 企业、购买主体和集团归并造出来的行：数量和分布对得上，过得了表上的约束，守得住企业模块的业务规则。
 * 不连数据库；落到真的表里再读回来的检查在集成测试里。
 */
class EnterpriseAndBuyerGeneratorTest {

    private static final TableSpec ENTERPRISE = EnterpriseGenerator.ENTERPRISE;
    private static final TableSpec STATUS = EnterpriseGenerator.STATUS;
    private static final TableSpec EVENT = EnterpriseGenerator.EVENT;
    private static final TableSpec BUYER = BuyerGenerator.BUYER;
    private static final TableSpec MEMBER = BuyerGenerator.MEMBER;

    private final EnterpriseGenerator enterprises = new EnterpriseGenerator();
    private final BuyerGenerator buyers = new BuyerGenerator();

    // ------------------------------------------------------------ 数量和分布

    @ParameterizedTest
    @EnumSource(ScaleTier.class)
    void 每张表造出来的行数和计划的一样(ScaleTier tier) {
        ScaleProfile profile = ScaleProfile.of(tier);
        GenContext context = GenTestSupport.context(profile, 1);
        Map<TableSpec, List<Object[]>> rows = new HashMap<>(GenTestSupport.generateAll(enterprises, context));
        rows.putAll(GenTestSupport.generateAll(buyers, context));
        for (TablePlan plan : enterprises.plan(profile)) {
            assertThat(rows.entrySet().stream().filter(e -> e.getKey().qualifiedName().equals(plan.target()))
                    .findFirst().orElseThrow().getValue()).as(plan.target()).hasSize((int) plan.rows());
        }
        for (TablePlan plan : buyers.plan(profile)) {
            assertThat(rows.entrySet().stream().filter(e -> e.getKey().qualifiedName().equals(plan.target()))
                    .findFirst().orElseThrow().getValue()).as(plan.target()).hasSize((int) plan.rows());
        }
    }

    @Test
    void S档_身份_规模档_板块状态_入驻来源的家数() {
        ScaleProfile profile = ScaleProfile.of(ScaleTier.S);
        GenContext context = GenTestSupport.context(profile, GenContext.DEFAULT_SEED);
        EnterpriseLayout layout = EnterpriseLayout.of(context);
        Map<TableSpec, List<Object[]>> rows = GenTestSupport.generateAll(enterprises, context);

        // 身份：有效的上游 5 家（数据池数）加 1 家已归并的关联钢厂；下游 200 家；其中 1 家两种身份都有
        List<Object[]> all = rows.get(ENTERPRISE);
        assertThat(all.stream().filter(r -> flag(ENTERPRISE, r, "upstream_identity"))).hasSize(6);
        assertThat(all.stream().filter(r -> flag(ENTERPRISE, r, "downstream_identity"))).hasSize(200);
        assertThat(all.stream().filter(r -> flag(ENTERPRISE, r, "upstream_identity")
                && flag(ENTERPRISE, r, "downstream_identity"))).hasSize(1);
        assertThat(all.stream().noneMatch(r -> !flag(ENTERPRISE, r, "upstream_identity")
                && !flag(ENTERPRISE, r, "downstream_identity"))).isTrue();

        // 规模档：第 1 节的 70%、25%、5%
        Map<SizeClass, Integer> sizes = new EnumMap<>(SizeClass.class);
        Map<EnterpriseSource, Integer> sources = new EnumMap<>(EnterpriseSource.class);
        Map<StatusPlan, Integer> plans = new EnumMap<>(StatusPlan.class);
        for (int d = 0; d < layout.downstream(); d++) {
            sizes.merge(layout.sizeOf(d), 1, Integer::sum);
            sources.merge(layout.sourceOf(d), 1, Integer::sum);
            plans.merge(layout.statusPlanOf(d), 1, Integer::sum);
        }
        assertThat(sizes).containsExactly(Map.entry(SizeClass.SMALL, 140), Map.entry(SizeClass.MEDIUM, 50),
                Map.entry(SizeClass.LARGE, 10));
        // 入驻来源（自定）：厂家带动 50%、一级代理带动 20%、平台运营邀请 15%、自主注册 15%
        assertThat(sources).containsExactly(Map.entry(EnterpriseSource.MILL_REFERRAL, 100),
                Map.entry(EnterpriseSource.AGENT_REFERRAL, 40), Map.entry(EnterpriseSource.PLATFORM_INVITE, 30),
                Map.entry(EnterpriseSource.SELF_REGISTERED, 30));
        // 板块状态（自定）：正常 90%（其中 5% 暂停过又恢复）、入驻中 4%、已暂停 3%、退出冷静期 1.5%、已退出 1.5%
        assertThat(plans).containsExactly(Map.entry(StatusPlan.NORMAL, 170), Map.entry(StatusPlan.NORMAL_RESUMED, 10),
                Map.entry(StatusPlan.ONBOARDING, 8), Map.entry(StatusPlan.PAUSED_BY_ENTERPRISE, 4),
                Map.entry(StatusPlan.PAUSED_BY_OPERATOR, 2), Map.entry(StatusPlan.EXITING, 3),
                Map.entry(StatusPlan.EXITED, 3));
        int planTotal = 0;
        for (StatusPlan plan : StatusPlan.values()) {
            assertThat(layout.enterprises(plan)).isEqualTo(plans.get(plan).longValue());
            planTotal += plan.permille();
        }
        assertThat(planTotal).as("状态分布加起来是百分之百").isEqualTo(1_000);

        // 落到状态表里的样子
        Map<String, Long> byStatus = rows.get(STATUS).stream()
                .collect(Collectors.groupingBy(r -> (String) value(STATUS, r, "status"), TreeMap::new,
                        Collectors.counting()));
        assertThat(byStatus).containsExactly(Map.entry("EXITED", 3L), Map.entry("EXITING", 3L),
                Map.entry("NORMAL", 180L), Map.entry("ONBOARDING", 8L), Map.entry("PAUSED", 6L));
        Map<String, Long> pausedBy = rows.get(STATUS).stream().filter(r -> "PAUSED".equals(value(STATUS, r, "status")))
                .collect(Collectors.groupingBy(r -> (String) value(STATUS, r, "paused_by"), TreeMap::new,
                        Collectors.counting()));
        assertThat(pausedBy).containsExactly(Map.entry("ENTERPRISE", 4L), Map.entry("OPERATOR", 2L));
    }

    @ParameterizedTest
    @EnumSource(ScaleTier.class)
    void 三档的状态和来源分布加起来都等于下游企业数(ScaleTier tier) {
        EnterpriseLayout layout = EnterpriseLayout.of(ScaleProfile.of(tier), new GenRandom(5));
        long total = 0;
        for (StatusPlan plan : StatusPlan.values()) {
            total += layout.enterprises(plan);
        }
        assertThat(total).isEqualTo(tier.downstreamEnterprises());
        assertThat(layout.enterprises(StatusPlan.NORMAL) + layout.enterprises(StatusPlan.NORMAL_RESUMED))
                .isEqualTo(tier.downstreamEnterprises() * 90L / 100);
        assertThat(layout.pools()).isEqualTo(tier.pools());
        assertThat(layout.upstream()).isEqualTo(tier.pools() + layout.mergedMills());
        assertThat(layout.total()).isEqualTo(layout.upstream() + tier.downstreamEnterprises() - layout.dual());
        Set<Long> ids = new HashSet<>();
        for (int d = 0; d < layout.downstream(); d++) {
            ids.add(layout.downstreamId(d));
        }
        assertThat(ids).as("每家下游企业的标识不一样").hasSize(tier.downstreamEnterprises());
    }

    @Test
    void 规模小到放不下的时候_集团自动减少_放不下双身份企业就报错() {
        // 12 家下游、1 个数据池：只有 1 家上游，它是双身份，没有集团，也就没有关联钢厂
        EnterpriseLayout tiny = EnterpriseLayout.of(ScaleProfile.custom("T", 12, 1, 3), new GenRandom(1));
        assertThat(tiny.dual()).isEqualTo(1);
        assertThat(tiny.groups()).isZero();
        assertThat(tiny.mergedMills()).isZero();
        assertThat(tiny.traderMembers()).isZero();
        assertThat(GenTestSupport.generateAll(buyers, GenTestSupport.context(ScaleProfile.custom("T", 12, 1, 3), 1))
                .get(MEMBER)).isEmpty();
        // 1 家下游：按比例“正常”的名额是 1 家，正好给双身份企业
        assertThat(EnterpriseLayout.of(ScaleProfile.custom("T", 1, 1, 1), new GenRandom(1)).downstream())
                .isEqualTo(1);
        // 标识段放不下
        assertThatThrownBy(() -> EnterpriseLayout.of(ScaleProfile.custom("X", 1_000_000, 500, 1), new GenRandom(1)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("标识段");
    }

    // ------------------------------------------------------------ 企业档案

    @Test
    void 企业档案_标识在造数段里_名称和信用代码一看就是假的_不重复() {
        GenContext context = GenTestSupport.context(ScaleProfile.of(ScaleTier.M), 1);
        List<Object[]> all = GenTestSupport.generateAll(enterprises, context).get(ENTERPRISE);
        Set<Object> ids = new HashSet<>();
        Set<Object> names = new HashSet<>();
        Set<Object> codes = new HashSet<>();
        LocalDateTime asOf = context.asOfStart();
        for (Object[] row : all) {
            long id = (Long) value(ENTERPRISE, row, "enterprise_id");
            String name = (String) value(ENTERPRISE, row, "name");
            String code = (String) value(ENTERPRISE, row, "credit_code");
            assertThat(id).isBetween(GenIds.ENTERPRISE_MIN, GenIds.ENTERPRISE_MAX);
            assertThat(name).startsWith("造数").endsWith("有限公司").hasSizeLessThanOrEqualTo(128);
            assertThat(code).hasSize(18).startsWith("XXGEN").isEqualTo(GenIds.creditCode(id));
            assertThat(ids.add(id)).isTrue();
            assertThat(names.add(name)).as("名称不重复：%s", name).isTrue();
            assertThat(codes.add(code)).isTrue();

            boolean upstream = flag(ENTERPRISE, row, "upstream_identity");
            boolean downstream = flag(ENTERPRISE, row, "downstream_identity");
            // 上游企业的标识在 8,000,001 起的那一段，只有下游身份的在 8,100,001 起的那一段
            assertThat(id < GenIds.DOWNSTREAM_BASE).isEqualTo(upstream);
            String type = (String) value(ENTERPRISE, row, "enterprise_type");
            if (upstream) {
                assertThat(type).isEqualTo("MANUFACTURER");
            } else {
                assertThat(type).isIn("TRADER", "AFFILIATED_TRADER", "UNDETERMINED");
            }
            assertThat(value(ENTERPRISE, row, "source") != null).as("只有下游身份的企业有入驻来源").isEqualTo(downstream);

            LocalDateTime joinedAt = (LocalDateTime) value(ENTERPRISE, row, "joined_at");
            assertThat(joinedAt).isBefore(asOf);
            assertThat((LocalDateTime) value(ENTERPRISE, row, "certified_at")).isBefore(joinedAt);
            assertThat(value(ENTERPRISE, row, "cert_synced_at")).isEqualTo(joinedAt);
            assertThat(value(ENTERPRISE, row, "created_at")).isEqualTo(joinedAt);
            assertThat(value(ENTERPRISE, row, "profile_version")).isEqualTo(1L);
        }
    }

    // ------------------------------------------------------------ 板块状态和事件

    @Test
    void 每家下游企业的状态和事件对得上_像真的操作留下来的一样() {
        GenContext context = GenTestSupport.context(ScaleProfile.of(ScaleTier.M), 1);
        Map<TableSpec, List<Object[]>> rows = GenTestSupport.generateAll(enterprises, context);
        LocalDateTime asOf = context.asOfStart();
        Map<Long, Object[]> profiles = byId(ENTERPRISE, rows.get(ENTERPRISE), "enterprise_id");
        Map<Long, List<Object[]>> eventsOf = new HashMap<>();
        Set<Object> eventIds = new HashSet<>();
        for (Object[] event : rows.get(EVENT)) {
            eventsOf.computeIfAbsent((Long) value(EVENT, event, "enterprise_id"), k -> new ArrayList<>()).add(event);
            assertThat(eventIds.add(value(EVENT, event, "event_id"))).as("事件标识不重复").isTrue();
        }
        Set<String> transitions = new HashSet<>();

        assertThat(rows.get(STATUS)).hasSize(2_000);
        for (Object[] status : rows.get(STATUS)) {
            long id = (Long) value(STATUS, status, "enterprise_id");
            Object[] profile = profiles.get(id);
            assertThat(flag(ENTERPRISE, profile, "downstream_identity")).as("有状态的都是下游企业").isTrue();
            List<Object[]> events = eventsOf.get(id);
            long version = (Long) value(STATUS, status, "status_version");
            assertThat(events).as("版本号是几就有几条事件").hasSize((int) version);

            String previousTo = null;
            LocalDateTime previousAt = null;
            for (int i = 0; i < events.size(); i++) {
                Object[] event = events.get(i);
                assertThat(value(EVENT, event, "status_version")).isEqualTo((long) i + 1);
                assertThat(value(EVENT, event, "event_id")).isEqualTo(GenIds.eventId(id, i + 1));
                assertThat(value(EVENT, event, "from_status")).as("上一条走到哪，这一条就从哪出发").isEqualTo(previousTo);
                SectorTransition transition = SectorTransition.valueOf((String) value(EVENT, event, "transition"));
                transitions.add(transition.name());
                assertThat(transition.to().name()).isEqualTo(value(EVENT, event, "to_status"));
                LocalDateTime at = (LocalDateTime) value(EVENT, event, "occurred_at");
                assertThat(at).isBefore(asOf);
                if (previousAt != null) {
                    assertThat(at).isAfter(previousAt);
                }
                // 造出来的是历史，都算已经发出，补发器不会拿它们去发通知
                assertThat(value(EVENT, event, "dispatch_state")).isEqualTo(1);
                assertThat(value(EVENT, event, "dispatched_at")).isEqualTo(at);
                assertThat(value(EVENT, event, "claimed_until")).isNull();
                String actor = (String) value(EVENT, event, "actor_type");
                assertThat(value(EVENT, event, "actor_user_id") == null).as("只有系统触发的没有触发人")
                        .isEqualTo(actor.equals("SYSTEM"));
                if (actor.equals("OPERATOR")) {
                    assertThat((String) value(EVENT, event, "reason")).as("运营暂停要写依据").isNotBlank();
                }
                previousTo = (String) value(EVENT, event, "to_status");
                previousAt = at;
            }
            assertThat(value(EVENT, events.get(0), "transition")).isEqualTo("ADMIT");
            assertThat(value(EVENT, events.get(0), "occurred_at")).isEqualTo(value(ENTERPRISE, profile, "joined_at"));

            // 状态行就是最后一条事件走完以后的样子
            Object[] last = events.get(events.size() - 1);
            SectorStatus current = SectorStatus.valueOf((String) value(STATUS, status, "status"));
            assertThat(current.name()).isEqualTo(value(EVENT, last, "to_status"));
            assertThat(value(STATUS, status, "status_changed_at")).isEqualTo(value(EVENT, last, "occurred_at"));
            assertThat(value(STATUS, status, "updated_at")).isEqualTo(value(EVENT, last, "occurred_at"));
            assertThat(value(STATUS, status, "created_at")).isEqualTo(value(ENTERPRISE, profile, "joined_at"));
            assertThat(value(STATUS, status, "paused_by")).isEqualTo(value(EVENT, last, "paused_by"));
            assertThat(value(STATUS, status, "cooling_off_ends_at")).isEqualTo(value(EVENT, last,
                    "cooling_off_ends_at"));

            // 状态表的列注释写的：谁暂停的只在已暂停时有值，退出的两个时间只在退出冷静期和已退出时有值
            LocalDateTime coolingOffEndsAt = (LocalDateTime) value(STATUS, status, "cooling_off_ends_at");
            LocalDateTime exitRequestedAt = (LocalDateTime) value(STATUS, status, "exit_requested_at");
            assertThat(value(STATUS, status, "paused_by") != null).isEqualTo(current == SectorStatus.PAUSED);
            boolean leaving = current == SectorStatus.EXITING || current == SectorStatus.EXITED;
            assertThat(coolingOffEndsAt != null).isEqualTo(leaving);
            assertThat(exitRequestedAt != null).isEqualTo(leaving);
            if (current == SectorStatus.EXITING) {
                assertThat(coolingOffEndsAt).as("还在冷静期里").isAfter(asOf).isEqualTo(exitRequestedAt.plusDays(7));
            }
            if (current == SectorStatus.EXITED) {
                assertThat(coolingOffEndsAt).as("冷静期结束以后才退出")
                        .isBeforeOrEqualTo((LocalDateTime) value(STATUS, status, "status_changed_at"));
            }
            if (current == SectorStatus.ONBOARDING) {
                assertThat(value(ENTERPRISE, profile, "enterprise_type")).isIn("UNDETERMINED", "MANUFACTURER");
            }
        }
        assertThat(rows.get(EVENT)).hasSize(eventsOf.values().stream().mapToInt(List::size).sum());
        assertThat(eventsOf.keySet()).as("没有下游身份的企业没有事件").hasSize(2_000);
        assertThat(transitions).containsExactlyInAnyOrder("ADMIT", "FIRST_VALID_REPORT", "PAUSE", "RESUME",
                "REQUEST_EXIT", "COMPLETE_EXIT");
    }

    @Test
    void 历史天数很短的时候_时间也都排在基准日期以前() {
        GenContext context = GenTestSupport.context(ScaleProfile.custom("T", 400, 5, 1), 9);
        Map<TableSpec, List<Object[]>> rows = GenTestSupport.generateAll(enterprises, context);
        assertThat(rows.get(EVENT)).isNotEmpty().allMatch(event -> ((LocalDateTime) value(EVENT, event,
                "occurred_at")).isBefore(context.asOfStart()));
        Map<Long, LocalDateTime> lastAt = new HashMap<>();
        for (Object[] event : rows.get(EVENT)) {
            LocalDateTime at = (LocalDateTime) value(EVENT, event, "occurred_at");
            LocalDateTime previous = lastAt.put((Long) value(EVENT, event, "enterprise_id"), at);
            assertThat(previous == null || at.isAfter(previous)).isTrue();
        }
    }

    // ------------------------------------------------------------ 购买主体和集团归并

    @ParameterizedTest
    @EnumSource(ScaleTier.class)
    void 购买主体和归并关系守得住企业模块的规则(ScaleTier tier) {
        ScaleProfile profile = ScaleProfile.of(tier);
        GenContext context = GenTestSupport.context(profile, 3);
        EnterpriseLayout layout = EnterpriseLayout.of(context);
        Map<Long, Object[]> profiles = byId(ENTERPRISE, GenTestSupport.generateAll(enterprises, context)
                .get(ENTERPRISE), "enterprise_id");
        Map<TableSpec, List<Object[]>> rows = GenTestSupport.generateAll(buyers, context);
        Map<Long, Object[]> buyerById = byId(BUYER, rows.get(BUYER), "buyer_id");
        Map<Long, Object[]> buyerByPrincipal = byId(BUYER, rows.get(BUYER), "principal_enterprise_id");
        LocalDateTime asOf = context.asOfStart();

        // 每家有上游身份的企业一个购买主体，一家不多一家不少
        Set<Long> upstream = profiles.values().stream().filter(p -> flag(ENTERPRISE, p, "upstream_identity"))
                .map(p -> (Long) value(ENTERPRISE, p, "enterprise_id")).collect(Collectors.toSet());
        assertThat(buyerByPrincipal.keySet()).isEqualTo(upstream);
        assertThat(buyerById).hasSize(upstream.size());
        // 有效的购买主体数正好是数据池数
        assertThat(rows.get(BUYER).stream().filter(b -> "ACTIVE".equals(value(BUYER, b, "status"))))
                .hasSize(tier.pools());
        assertThat(rows.get(BUYER).stream().filter(b -> "GROUP".equals(value(BUYER, b, "buyer_type"))))
                .hasSize(layout.groups());
        for (Object[] buyer : rows.get(BUYER)) {
            long principal = (Long) value(BUYER, buyer, "principal_enterprise_id");
            assertThat((Long) value(BUYER, buyer, "buyer_id")).isBetween(GenIds.ENTERPRISE_MIN,
                    GenIds.ENTERPRISE_MAX);
            assertThat(value(BUYER, buyer, "name")).isEqualTo(value(ENTERPRISE, profiles.get(principal), "name"));
            assertThat(value(BUYER, buyer, "created_at")).isEqualTo(value(ENTERPRISE, profiles.get(principal),
                    "joined_at"));
            assertThat((LocalDateTime) value(BUYER, buyer, "updated_at")).isBefore(asOf)
                    .isAfterOrEqualTo((LocalDateTime) value(BUYER, buyer, "created_at"));
        }

        Map<Long, List<Object[]>> membersOfBuyer = new HashMap<>();
        Set<Object> memberIds = new HashSet<>();
        Set<Long> openEnterprises = new HashSet<>();
        Map<String, Integer> byStatus = new TreeMap<>();
        for (Object[] member : rows.get(MEMBER)) {
            long buyerId = (Long) value(MEMBER, member, "buyer_id");
            long enterpriseId = (Long) value(MEMBER, member, "enterprise_id");
            MemberStatus status = MemberStatus.valueOf((String) value(MEMBER, member, "status"));
            byStatus.merge(status.name(), 1, Integer::sum);
            membersOfBuyer.computeIfAbsent(buyerId, k -> new ArrayList<>()).add(member);
            assertThat(memberIds.add(value(MEMBER, member, "member_id"))).isTrue();
            assertThat((Long) value(MEMBER, member, "member_id")).isBetween(GenIds.memberIdMin(),
                    GenIds.memberIdMax());

            Object[] buyer = buyerById.get(buyerId);
            assertThat(buyer).as("归并到的购买主体存在").isNotNull();
            assertThat(value(BUYER, buyer, "status")).as("只能归并到有效的购买主体名下").isEqualTo("ACTIVE");
            assertThat(profiles).as("被归并的企业有档案").containsKey(enterpriseId);
            // 3674：本部企业不能是自己的关联企业
            assertThat(enterpriseId).isNotEqualTo(value(BUYER, buyer, "principal_enterprise_id"));
            // 唯一键 (enterprise_id, open_marker)：一家企业同一时间只有一条没结束的关系
            assertThat(value(MEMBER, member, "open_marker")).isEqualTo(status.open() ? 1 : null);
            if (status.open()) {
                assertThat(openEnterprises.add(enterpriseId)).as("3673：一家企业只有一条没结束的关系").isTrue();
            }

            // 3677：登记以后要另一个人复核
            LocalDateTime registeredAt = (LocalDateTime) value(MEMBER, member, "registered_at");
            LocalDateTime reviewedAt = (LocalDateTime) value(MEMBER, member, "reviewed_at");
            LocalDateTime endedAt = (LocalDateTime) value(MEMBER, member, "ended_at");
            assertThat(registeredAt).isBefore(asOf)
                    .isAfter((LocalDateTime) value(ENTERPRISE, profiles.get(enterpriseId), "joined_at"));
            assertThat(reviewedAt != null).isEqualTo(status != MemberStatus.PENDING_REVIEW);
            assertThat(value(MEMBER, member, "reviewed_by") != null).isEqualTo(reviewedAt != null);
            if (reviewedAt != null) {
                assertThat(value(MEMBER, member, "reviewed_by")).isNotEqualTo(value(MEMBER, member, "registered_by"));
                assertThat(reviewedAt).isAfter(registeredAt).isBefore(asOf);
            }
            assertThat(endedAt != null).isEqualTo(status == MemberStatus.REMOVED);
            assertThat(value(MEMBER, member, "ended_by") != null).isEqualTo(status == MemberStatus.REMOVED);
            assertThat(value(MEMBER, member, "end_reason") != null).isEqualTo(!status.open());
            if (endedAt != null) {
                assertThat(endedAt).isAfter(reviewedAt).isBefore(asOf);
            }

            String role = (String) value(MEMBER, member, "member_role");
            Object[] own = buyerByPrincipal.get(enterpriseId);
            if (role.equals("AFFILIATED_MILL")) {
                // 关联钢厂自己有购买主体：归并生效以后它变成“已归并”，指向集团，版本号加了 1
                assertThat(status).isEqualTo(MemberStatus.ACTIVE);
                assertThat(value(BUYER, own, "status")).isEqualTo("MERGED");
                assertThat(value(BUYER, own, "merged_into_buyer_id")).isEqualTo(buyerId);
                assertThat(value(BUYER, own, "version")).isEqualTo(2L);
            } else {
                assertThat(own).as("关联贸易公司没有上游身份，没有自己的购买主体").isNull();
                assertThat(value(ENTERPRISE, profiles.get(enterpriseId), "enterprise_type"))
                        .isEqualTo(status == MemberStatus.ACTIVE ? "AFFILIATED_TRADER" : "TRADER");
            }
        }
        assertThat(rows.get(MEMBER)).hasSize((int) (layout.traderMembers() + layout.mergedMills()));
        assertThat(byStatus.keySet()).as("四种状态的关系都有").containsExactly("ACTIVE", "PENDING_REVIEW", "REJECTED",
                "REMOVED");

        for (Object[] buyer : rows.get(BUYER)) {
            long buyerId = (Long) value(BUYER, buyer, "buyer_id");
            List<Object[]> members = membersOfBuyer.getOrDefault(buyerId, List.of());
            long active = members.stream().filter(m -> "ACTIVE".equals(value(MEMBER, m, "status"))).count();
            long open = members.stream().filter(m -> value(MEMBER, m, "open_marker") != null).count();
            boolean group = "GROUP".equals(value(BUYER, buyer, "buyer_type"));
            // 名下有已生效的关联企业才是集团；第一条生效时从单一企业变成集团，版本号加了 1
            assertThat(active > 0).isEqualTo(group);
            assertThat(open).isLessThanOrEqualTo(BuyerQueries.MAX_MEMBERS);
            boolean merged = "MERGED".equals(value(BUYER, buyer, "status"));
            assertThat(value(BUYER, buyer, "version")).isEqualTo(group || merged ? 2L : 1L);
            assertThat(value(BUYER, buyer, "merged_into_buyer_id") != null).isEqualTo(merged);
            if (group) {
                // 3675：集团不套集团。集团的本部自己不能被归并
                assertThat(openEnterprises).doesNotContain((Long) value(BUYER, buyer, "principal_enterprise_id"));
                LocalDateTime firstActive = members.stream().filter(m -> "ACTIVE".equals(value(MEMBER, m, "status")))
                        .map(m -> (LocalDateTime) value(MEMBER, m, "reviewed_at")).min(LocalDateTime::compareTo)
                        .orElseThrow();
                assertThat(value(BUYER, buyer, "updated_at")).as("变成集团是在第一条归并生效的时候").isEqualTo(firstActive);
            }
            if (merged) {
                assertThat(members).as("已归并的购买主体名下没有关联企业").isEmpty();
                assertThat(value(BUYER, buyerById.get((Long) value(BUYER, buyer, "merged_into_buyer_id")),
                        "buyer_type")).isEqualTo("GROUP");
            }
        }
    }

    private static boolean flag(TableSpec table, Object[] row, String column) {
        return Integer.valueOf(1).equals(value(table, row, column));
    }

    private static Map<Long, Object[]> byId(TableSpec table, List<Object[]> rows, String column) {
        Map<Long, Object[]> result = new HashMap<>();
        for (Object[] row : rows) {
            assertThat(result.put((Long) value(table, row, column), row)).as("%s 不重复", column).isNull();
        }
        return result;
    }
}
