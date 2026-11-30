package com.sdp.datagen.domain.enterprise;

import com.sdp.datagen.core.Allocation;
import com.sdp.datagen.core.GenContext;
import com.sdp.datagen.core.GenIds;
import com.sdp.datagen.core.GenRandom;
import com.sdp.datagen.scale.Apportion;
import com.sdp.datagen.scale.ScaleProfile;
import com.sdp.datagen.scale.SizeClass;
import com.sdp.enterprise.EnterpriseSource;
import com.sdp.enterprise.buyer.AffiliationBasis;
import com.sdp.enterprise.buyer.MemberStatus;

/**
 * 一档规模下企业怎么排：有多少家、标识怎么排、哪些有两种身份、哪些是集团的本部和关联企业、
 * 每家下游企业是什么规模档和板块状态。企业的生成器和购买主体的生成器都按它来，两边才对得上。
 * 只做算术，随便问哪一家都是直接算出来的。
 *
 * <p>标识的排法：
 * <pre>
 * 有上游身份的企业  8,000,001 起，按下面的顺序连着排：
 *     同时有下游身份的（双身份）          dual 家
 *     集团的本部                          groups 家
 *     普通的上游厂家                      pools - dual - groups 家
 *     已经归并到某个集团名下的关联钢厂    mergedMills 家（它们自己的购买主体是“已归并”，不算有效的购买主体）
 * 只有下游身份的企业  8,100,001 起：
 *     前 groups × 6 家是各集团的关联贸易公司的位置（每个集团 6 个位置，不是每个位置都有关系）
 *     其余是普通的经销企业
 * </pre>
 *
 * <p>performance.md 第 1 节只写了下游企业数、上游企业数（等于数据池数）和规模档的占比。下面这些比例第 1 节没有，
 * 是造数工具自己定的〔自行决定〕，都写成了这个类开头的常量：
 * <ul>
 *   <li>双身份企业：数据池数的 4%，至少 1 家；</li>
 *   <li>集团：数据池数的 20%，至少 1 个；归并到集团名下的关联钢厂：数据池数的 2%，至少 1 家，在数据池数之外另加；</li>
 *   <li>板块状态：正常 90%（其中 5% 暂停过又恢复了）、入驻中 4%、已暂停 3%（企业自己暂停 2%、运营暂停 1%）、
 *       退出冷静期 1.5%、已退出 1.5%；</li>
 *   <li>入驻来源：厂家带动 50%、一级代理带动 20%、平台运营邀请 15%、自主注册 15%。</li>
 * </ul>
 */
public final class EnterpriseLayout {

    static final int DUAL_PERMILLE_OF_POOLS = 40;
    static final int GROUP_PERMILLE_OF_POOLS = 200;
    static final int MERGED_MILL_PERMILLE_OF_POOLS = 20;

    /** 每个集团在“只有下游身份的企业”里占几个位置。 */
    public static final int GROUP_SLOTS = 6;

    /** 下游企业的板块状态是怎么走到今天的。 */
    public enum StatusPlan {
        /** 准入通过，首次有效报送，现在正常 */
        NORMAL(850, 2),
        /** 正常以后企业自己暂停过一次又恢复了，现在正常 */
        NORMAL_RESUMED(50, 4),
        /** 刚准入，还没有首次有效报送 */
        ONBOARDING(40, 1),
        /** 企业自己暂停了 */
        PAUSED_BY_ENTERPRISE(20, 3),
        /** 被运营暂停了 */
        PAUSED_BY_OPERATOR(10, 3),
        /** 申请了退出，还在冷静期里 */
        EXITING(15, 3),
        /** 冷静期结束，已经退出 */
        EXITED(15, 4);

        private final int permille;
        private final int events;

        StatusPlan(int permille, int events) {
            this.permille = permille;
            this.events = events;
        }

        /** 占下游企业的千分之几。 */
        public int permille() {
            return permille;
        }

        /** 走到今天一共有几条状态变更事件，也就是现在的状态版本号。 */
        public int events() {
            return events;
        }
    }

    /** 集团里一个位置上的归并关系。 */
    public record Slot(MemberStatus status, AffiliationBasis basis) {
    }

    private static final EnterpriseSource[] SOURCES = EnterpriseSource.values();
    private static final int[] SOURCE_PERMILLE = sourcePermille();

    private final int pools;
    private final int downstream;
    private final int dual;
    private final int groups;
    private final int mergedMills;
    private final long[] statusCounts;
    private final Allocation sizes;
    private final Allocation statuses;
    private final Allocation sources;

    private EnterpriseLayout(ScaleProfile profile, GenRandom random) {
        this.pools = profile.pools();
        this.downstream = profile.downstreamEnterprises();
        this.dual = Math.min(Math.min(atLeastOne(pools, DUAL_PERMILLE_OF_POOLS), pools), downstream);
        int pureDownstream = downstream - dual;
        this.groups = Math.min(Math.min(atLeastOne(pools, GROUP_PERMILLE_OF_POOLS), pools - dual),
                pureDownstream / GROUP_SLOTS);
        this.mergedMills = groups == 0 ? 0 : atLeastOne(pools, MERGED_MILL_PERMILLE_OF_POOLS);
        if (pools + mergedMills > GenIds.MAX_UPSTREAM || pureDownstream > GenIds.MAX_PURE_DOWNSTREAM) {
            throw new IllegalArgumentException("规模超出了造数企业的标识段：" + profile);
        }

        StatusPlan[] plans = StatusPlan.values();
        int[] statusWeights = new int[plans.length];
        for (int i = 0; i < plans.length; i++) {
            statusWeights[i] = plans[i].permille();
        }
        this.statusCounts = Apportion.split(downstream, statusWeights);
        // 双身份企业和集团位置上的企业固定是“正常”：它们要有上传的数据、要能被归并，状态不该是入驻中或已退出。
        // 这几家从“正常”的名额里出，各状态的家数不变
        long[] free = statusCounts.clone();
        free[StatusPlan.NORMAL.ordinal()] -= fixedNormal();
        if (free[StatusPlan.NORMAL.ordinal()] < 0) {
            throw new IllegalArgumentException("下游企业太少，放不下双身份企业和集团的关联企业：" + profile);
        }
        this.statuses = Allocation.of(free, random.bits("enterprise.status", 0, 0));

        long[] sizeCounts = new long[SizeClass.values().length];
        for (SizeClass size : SizeClass.values()) {
            sizeCounts[size.ordinal()] = profile.enterprises(size);
        }
        this.sizes = Allocation.of(sizeCounts, random.bits("enterprise.size", 0, 0));
        this.sources = Allocation.of(Apportion.split(downstream, SOURCE_PERMILLE),
                random.bits("enterprise.source", 0, 0));
    }

    public static EnterpriseLayout of(GenContext context) {
        return new EnterpriseLayout(context.profile(), context.random());
    }

    public static EnterpriseLayout of(ScaleProfile profile, GenRandom random) {
        return new EnterpriseLayout(profile, random);
    }

    // ------------------------------------------------------------ 家数

    /** 有效的上游购买主体数，也就是数据池数。 */
    public int pools() {
        return pools;
    }

    /** 有下游身份的企业数（含双身份）。 */
    public int downstream() {
        return downstream;
    }

    /** 同时有上游、下游身份的企业数。 */
    public int dual() {
        return dual;
    }

    /** 集团数。 */
    public int groups() {
        return groups;
    }

    /** 已经归并到集团名下的关联钢厂数。 */
    public int mergedMills() {
        return mergedMills;
    }

    /** 有上游身份的企业数：数据池数加上已归并的关联钢厂。 */
    public int upstream() {
        return pools + mergedMills;
    }

    /** 只有下游身份的企业数。 */
    public int pureDownstream() {
        return downstream - dual;
    }

    /** 企业总数。 */
    public int total() {
        return upstream() + pureDownstream();
    }

    /** 这种状态走法的下游企业有多少家。 */
    public long enterprises(StatusPlan plan) {
        return statusCounts[plan.ordinal()];
    }

    // ------------------------------------------------------------ 第几家是谁

    /** 第 u 家有上游身份的企业（从 0 起）的标识。 */
    public long upstreamId(int u) {
        return GenIds.UPSTREAM_BASE + requireIndex(u, upstream());
    }

    /** 第 j 家只有下游身份的企业（从 0 起）的标识。 */
    public long pureDownstreamId(int j) {
        return GenIds.DOWNSTREAM_BASE + requireIndex(j, pureDownstream());
    }

    /** 第 d 家下游企业（从 0 起，双身份的排在最前面）的标识。 */
    public long downstreamId(int d) {
        return d < dual ? upstreamId(d) : pureDownstreamId(d - dual);
    }

    public boolean isDual(int u) {
        return u < dual;
    }

    /** 第 u 家上游企业是不是集团的本部。 */
    public boolean isGroupPrincipal(int u) {
        return u >= dual && u < dual + groups;
    }

    /** 第 g 个集团（从 0 起）的本部是第几家上游企业。 */
    public int principalOfGroup(int g) {
        return dual + requireIndex(g, groups);
    }

    /** 第 u 家上游企业是不是已经归并到集团名下的关联钢厂。 */
    public boolean isMergedMill(int u) {
        return u >= pools;
    }

    /** 第 u 家上游企业（必须是已归并的关联钢厂）归并在第几个集团名下。 */
    public int groupOfMergedMill(int u) {
        if (!isMergedMill(u)) {
            throw new IllegalArgumentException("第 " + u + " 家上游企业不是已归并的关联钢厂");
        }
        return (u - pools) % groups;
    }

    /**
     * 第 g 个集团的第 slot 个位置上是什么归并关系；这个位置上没有关系返回 null。
     * 位置 0、1 每个集团都有（已生效），位置 2 每三个集团有一个（已生效），
     * 位置 3、4、5 每五个集团有一组（待复核、已解除、复核不通过各一条）。
     */
    public Slot slot(int g, int slot) {
        requireIndex(g, groups);
        return switch (slot) {
            case 0 -> new Slot(MemberStatus.ACTIVE, AffiliationBasis.EQUITY);
            case 1 -> new Slot(MemberStatus.ACTIVE, AffiliationBasis.SAME_CONTROLLER);
            case 2 -> g % 3 == 0 ? new Slot(MemberStatus.ACTIVE, AffiliationBasis.CONTRACT_CONTROL) : null;
            case 3 -> g % 5 == 0 ? new Slot(MemberStatus.PENDING_REVIEW, AffiliationBasis.SELF_DECLARED) : null;
            case 4 -> g % 5 == 0 ? new Slot(MemberStatus.REMOVED, AffiliationBasis.EQUITY) : null;
            case 5 -> g % 5 == 0 ? new Slot(MemberStatus.REJECTED, AffiliationBasis.SELF_DECLARED) : null;
            default -> throw new IllegalArgumentException("位置要在 0 到 " + (GROUP_SLOTS - 1) + " 之间：" + slot);
        };
    }

    /** 第 g 个集团的第 slot 个位置对应第几家只有下游身份的企业。 */
    public int pureDownstreamOfSlot(int g, int slot) {
        return requireIndex(g, groups) * GROUP_SLOTS + slot;
    }

    /** 第 j 家只有下游身份的企业在集团里的归并关系；它不在集团的位置上、或者那个位置上没有关系，返回 null。 */
    public Slot slotOfPureDownstream(int j) {
        return j < groups * GROUP_SLOTS ? slot(j / GROUP_SLOTS, j % GROUP_SLOTS) : null;
    }

    /** 集团关联企业的关系一共有多少条（不含关联钢厂的）。 */
    public long traderMembers() {
        long thirds = (groups + 2) / 3;
        long fifths = (groups + 4) / 5;
        return 2L * groups + thirds + 3 * fifths;
    }

    // ------------------------------------------------------------ 下游企业的属性

    /** 第 d 家下游企业的规模档。 */
    public SizeClass sizeOf(int d) {
        return SizeClass.values()[sizes.classOf(requireIndex(d, downstream))];
    }

    /** 第 d 家下游企业的板块状态是怎么走到今天的。 */
    public StatusPlan statusPlanOf(int d) {
        requireIndex(d, downstream);
        return d < fixedNormal() ? StatusPlan.NORMAL : StatusPlan.values()[statuses.classOf(d - fixedNormal())];
    }

    /** 第 d 家下游企业的入驻来源。 */
    public EnterpriseSource sourceOf(int d) {
        return SOURCES[sources.classOf(requireIndex(d, downstream))];
    }

    private int fixedNormal() {
        return dual + groups * GROUP_SLOTS;
    }

    private static int atLeastOne(int base, int permille) {
        return Math.max(1, Math.round(base * permille / 1000f));
    }

    private static int requireIndex(int index, int size) {
        if (index < 0 || index >= size) {
            throw new IndexOutOfBoundsException("序号要在 0 到 " + (size - 1) + " 之间：" + index);
        }
        return index;
    }

    private static int[] sourcePermille() {
        int[] permille = new int[SOURCES.length];
        permille[EnterpriseSource.MILL_REFERRAL.ordinal()] = 500;
        permille[EnterpriseSource.AGENT_REFERRAL.ordinal()] = 200;
        permille[EnterpriseSource.PLATFORM_INVITE.ordinal()] = 150;
        permille[EnterpriseSource.SELF_REGISTERED.ordinal()] = 150;
        return permille;
    }
}
