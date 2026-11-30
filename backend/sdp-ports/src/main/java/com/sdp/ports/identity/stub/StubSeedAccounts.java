package com.sdp.ports.identity.stub;

import com.sdp.common.auth.LoginAccount;
import com.sdp.common.auth.Role;
import com.sdp.common.context.PortalSide;
import com.sdp.ports.identity.ProvisionalUpstreamProfile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 本地替身里的种子账号：15 个角色各至少一个，另有各种资格状态的上游企业、同时有上游和下游身份的企业、
 * 以及用来看拒绝效果的账号。
 *
 * <p>企业和人都是虚构的，名字里带着“虚构”二字；不对应任何真实企业，也不是原型里的示例企业。
 * 用户标识从 9100001 起，企业标识从 9200001 起，避开以后真实数据会用到的范围。
 * 给人看的清单是 deploy/seed-accounts.txt，由 {@link #renderTable()} 生成，有测试保证两边一致。
 */
public final class StubSeedAccounts {

    /** 一家种子企业。upstreamProfile 只有上游企业有。 */
    public record SeedEnterprise(long enterpriseId, String name, String shortName,
                                 ProvisionalUpstreamProfile upstreamProfile) {
    }

    /** 一个种子账号。enterprise 为 null 的是平台运营人员。 */
    public record SeedAccount(long userId, String account, String userName, SeedEnterprise enterprise,
                              Map<PortalSide, Set<String>> rolesBySide, String note) {

        public LoginAccount toLoginAccount() {
            return new LoginAccount(userId, account, userName,
                    enterprise == null ? null : enterprise.enterpriseId(),
                    enterprise == null ? PLATFORM_DEPARTMENT : enterprise.name(),
                    enterprise == null ? null : enterprise.shortName(), rolesBySide);
        }
    }

    /** 平台运营人员没有所属企业，会话里显示的是所在部门。 */
    public static final String PLATFORM_DEPARTMENT = "虚构平台运营部";

    private static final ProvisionalUpstreamProfile QUALIFIED_WITH_STEEL = new ProvisionalUpstreamProfile("ok", true,
            false);
    private static final ProvisionalUpstreamProfile QUALIFIED_WITHOUT_STEEL = new ProvisionalUpstreamProfile("ok",
            false, false);

    private static final SeedEnterprise UP_STEEL = new SeedEnterprise(9200001L, "虚构甲钢铁有限公司", "虚构甲钢",
            QUALIFIED_WITH_STEEL);
    private static final SeedEnterprise UP_NO_STEEL = new SeedEnterprise(9200002L, "虚构乙五金制造有限公司", "虚构乙五金",
            QUALIFIED_WITHOUT_STEEL);
    private static final SeedEnterprise UP_NOT_APPLIED = new SeedEnterprise(9200003L, "虚构丙建材有限公司", "虚构丙建材",
            new ProvisionalUpstreamProfile("none", false, false));
    private static final SeedEnterprise UP_REVIEWING = new SeedEnterprise(9200004L, "虚构丁机电有限公司", "虚构丁机电",
            new ProvisionalUpstreamProfile("wait1", false, false));
    private static final SeedEnterprise UP_REJECTED = new SeedEnterprise(9200005L, "虚构戊化工有限公司", "虚构戊化工",
            new ProvisionalUpstreamProfile("rejected", false, false));
    private static final SeedEnterprise DOWNSTREAM = new SeedEnterprise(9200011L, "虚构庚钢贸有限公司", "虚构庚钢贸", null);
    private static final SeedEnterprise DUAL = new SeedEnterprise(9200021L, "虚构辛实业有限公司", "虚构辛实业",
            QUALIFIED_WITH_STEEL);
    private static final SeedEnterprise NO_IDENTITY = new SeedEnterprise(9200031L, "虚构壬贸易有限公司", "虚构壬贸易", null);

    private static final List<SeedAccount> ACCOUNTS = List.of(
            upstream(9100001L, "up_admin", "虚构用户01", UP_STEEL, Role.UP_ADMIN, "资格已通过，有钢材大类"),
            upstream(9100002L, "up_analyst", "虚构用户02", UP_STEEL, Role.UP_ANALYST, "同上一家企业"),
            upstream(9100003L, "up_readonly", "虚构用户03", UP_STEEL, Role.UP_READONLY, "同上一家企业"),
            upstream(9100004L, "up_finance", "虚构用户04", UP_STEEL, Role.UP_FINANCE, "同上一家企业"),
            upstream(9100005L, "up_channel", "虚构用户05", UP_STEEL, Role.UP_CHANNEL, "同上一家企业"),
            upstream(9100006L, "up2_admin", "虚构用户06", UP_NO_STEEL, Role.UP_ADMIN, "资格已通过，没有钢材大类"),
            upstream(9100007L, "up3_admin", "虚构用户07", UP_NOT_APPLIED, Role.UP_ADMIN, "还没有申请厂家资格"),
            upstream(9100008L, "up4_admin", "虚构用户08", UP_REVIEWING, Role.UP_ADMIN, "厂家资格审核中（待初审）"),
            upstream(9100009L, "up5_admin", "虚构用户09", UP_REJECTED, Role.UP_ADMIN, "厂家资格申请已驳回"),

            downstream(9100011L, "dn_admin", "虚构用户11", DOWNSTREAM, Role.DN_ADMIN, "下游经销企业"),
            downstream(9100012L, "dn_data", "虚构用户12", DOWNSTREAM, Role.DN_DATA, "同上一家企业"),
            downstream(9100013L, "dn_integrator", "虚构用户13", DOWNSTREAM, Role.DN_INTEGRATOR, "同上一家企业"),
            downstream(9100014L, "dn_readonly", "虚构用户14", DOWNSTREAM, Role.DN_READONLY, "同上一家企业"),

            new SeedAccount(9100021L, "dual_admin", "虚构用户21", DUAL,
                    sides(PortalSide.UPSTREAM, Set.of(Role.UP_ADMIN.code()),
                            PortalSide.DOWNSTREAM, Set.of(Role.DN_ADMIN.code())),
                    "同时有上游和下游身份，登录后先在下游经销端，要切换才能进上游厂家端"),
            downstream(9100022L, "dual_dn_data", "虚构用户22", DUAL, Role.DN_DATA, "企业有两种身份，这个人只有下游身份，切不到上游"),

            platform(9100031L, "op_operator", "虚构用户31", "平台运营人员", Role.OP_OPERATOR),
            platform(9100032L, "op_master", "虚构用户32", "平台运营人员", Role.OP_MASTER),
            platform(9100033L, "op_quality", "虚构用户33", "平台运营人员", Role.OP_QUALITY),
            platform(9100034L, "op_finance", "虚构用户34", "平台运营人员", Role.OP_FINANCE),
            platform(9100035L, "op_auditor", "虚构用户35", "平台运营人员", Role.OP_AUDITOR),
            platform(9100036L, "op_super", "虚构用户36", "平台运营人员", Role.OP_SUPER),
            platform(9100037L, "op_conflict", "虚构用户37", "同时带了互斥的两个角色，两个都不生效，用来看拒绝的效果",
                    Role.OP_OPERATOR, Role.OP_AUDITOR),

            new SeedAccount(9100041L, "no_identity", "虚构用户41", NO_IDENTITY, Map.of(),
                    "货袋子有这个账号，但没有开通本板块的任何身份，用来看拒绝的效果"));

    private StubSeedAccounts() {
    }

    public static List<SeedAccount> all() {
        return ACCOUNTS;
    }

    public static Optional<SeedAccount> find(String account) {
        return ACCOUNTS.stream().filter(seed -> seed.account().equals(account)).findFirst();
    }

    /** 种子企业，不重复。 */
    public static List<SeedEnterprise> enterprises() {
        return ACCOUNTS.stream().map(SeedAccount::enterprise).filter(java.util.Objects::nonNull).distinct().toList();
    }

    /** 清单的表头。 */
    public static final List<String> TABLE_HEADER = List.of("账号", "姓名", "企业", "端", "角色", "说明");

    /** 给人看的清单：一行一个账号，列之间用“ | ”分开。deploy/seed-accounts.txt 里的表格就是这个。 */
    public static List<String> renderTable() {
        List<String> lines = new ArrayList<>();
        lines.add(String.join(" | ", TABLE_HEADER));
        for (SeedAccount seed : ACCOUNTS) {
            lines.add(String.join(" | ", seed.account(), seed.userName(),
                    seed.enterprise() == null ? PLATFORM_DEPARTMENT + "（不属于企业）" : seed.enterprise().name(),
                    describeSides(seed), describeRoles(seed), seed.note()));
        }
        return lines;
    }

    static String sideName(PortalSide side) {
        return switch (side) {
            case UPSTREAM -> "上游厂家端";
            case DOWNSTREAM -> "下游经销端";
            case PLATFORM -> "平台运营后台";
        };
    }

    static String describeSides(SeedAccount seed) {
        if (seed.rolesBySide().isEmpty()) {
            return "无";
        }
        return seed.rolesBySide().keySet().stream().map(StubSeedAccounts::sideName).collect(Collectors.joining("、"));
    }

    static String describeRoles(SeedAccount seed) {
        if (seed.rolesBySide().isEmpty()) {
            return "无";
        }
        return seed.rolesBySide().values().stream().flatMap(Set::stream)
                .map(code -> code + " " + Role.fromCode(code).map(Role::displayName).orElse("？"))
                .collect(Collectors.joining("、"));
    }

    private static SeedAccount upstream(long userId, String account, String userName, SeedEnterprise enterprise,
            Role role, String note) {
        return new SeedAccount(userId, account, userName, enterprise,
                sides(PortalSide.UPSTREAM, Set.of(role.code())), note);
    }

    private static SeedAccount downstream(long userId, String account, String userName, SeedEnterprise enterprise,
            Role role, String note) {
        return new SeedAccount(userId, account, userName, enterprise,
                sides(PortalSide.DOWNSTREAM, Set.of(role.code())), note);
    }

    private static SeedAccount platform(long userId, String account, String userName, String note, Role... roles) {
        Set<String> codes = Arrays.stream(roles).map(Role::code)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        return new SeedAccount(userId, account, userName, null, sides(PortalSide.PLATFORM, codes), note);
    }

    private static Map<PortalSide, Set<String>> sides(PortalSide side, Set<String> roles) {
        Map<PortalSide, Set<String>> map = new EnumMap<>(PortalSide.class);
        map.put(side, roles);
        return map;
    }

    private static Map<PortalSide, Set<String>> sides(PortalSide first, Set<String> firstRoles, PortalSide second,
            Set<String> secondRoles) {
        Map<PortalSide, Set<String>> map = new EnumMap<>(PortalSide.class);
        map.put(first, firstRoles);
        map.put(second, secondRoles);
        return map;
    }
}
