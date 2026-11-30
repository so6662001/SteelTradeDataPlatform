package com.sdp.datagen.core;

/**
 * 造数工具自己的标识段和记号。清理命令只认这里的范围，所以这里的数定了以后不要改
 * （改了，以前造的数据就清不掉了）。
 *
 * <p>为什么不用雪花标识：标识要由“档位、种子、第几个”直接算出来，同样的输入才能造出一模一样的数据，
 * 断了以后才能接着造、重复执行才不会多出行，清理才能按范围删。
 *
 * <p>为什么选 8 开头的 7 位数（8,000,001 至 8,999,999）：
 * <ul>
 *   <li>和别人不重叠：种子企业从 9,200,001 起，自动化测试用 9,500,000 至 9,599,999；</li>
 *   <li>比它们都小：后台的列表按标识从大到小排，种子和测试的数据排在前面，不会被几百上万家造数企业挤到后面的页里；</li>
 *   <li>不会和真实数据撞上：真实的标识是雪花，现在已经是 17 位数，往后只会更大。
 *       下面由企业标识乘出来的几种行标识最大不到 9 亿，同样撞不上。</li>
 * </ul>
 */
public final class GenIds {

    /** 造数企业的标识段。 */
    public static final long ENTERPRISE_MIN = 8_000_001L;
    public static final long ENTERPRISE_MAX = 8_999_999L;

    /** 有上游身份的企业从这里起（含同时有下游身份的），最多 10 万家。 */
    public static final long UPSTREAM_BASE = 8_000_001L;
    /** 只有下游身份的企业从这里起，最多 90 万家。 */
    public static final long DOWNSTREAM_BASE = 8_100_001L;
    public static final int MAX_UPSTREAM = (int) (DOWNSTREAM_BASE - UPSTREAM_BASE);
    public static final int MAX_PURE_DOWNSTREAM = (int) (ENTERPRISE_MAX - DOWNSTREAM_BASE + 1);

    /** 造数标准仓库的标识段。和企业标识是两种东西，数值上用同一段只是为了好记。 */
    public static final long WAREHOUSE_MIN = 8_000_001L;
    public static final long WAREHOUSE_MAX = 8_999_999L;

    /**
     * 虚构的两个运营人员的用户标识：登记人和复核人（规则要求不能是同一个人）。
     * 没有对应的账号，只填在“谁操作的”这类列里。
     */
    public static final long OPERATOR_A = 8_900_001L;
    public static final long OPERATOR_B = 8_900_002L;
    /** 虚构的企业管理员的用户标识：企业自己暂停、恢复、申请退出时填的触发人。同样没有对应的账号。 */
    public static final long ENTERPRISE_ADMIN = 8_900_003L;

    /** 造数企业的统一社会信用代码的开头。真的代码不会以 XX 开头；种子企业用的是 XXSEED。 */
    public static final String CREDIT_CODE_PREFIX = "XXGEN";
    /** 造数的企业名称、仓库名称都以它开头，一看就知道是造的。 */
    public static final String NAME_PREFIX = "造数";

    private static final int MEMBER_SLOTS = 10;
    private static final int EVENT_SLOTS = 100;
    private static final int ALIAS_SLOTS = 100;

    private GenIds() {
    }

    /** 18 位的统一社会信用代码：XXGEN 加 13 位的企业标识。 */
    public static String creditCode(long enterpriseId) {
        return CREDIT_CODE_PREFIX + String.format("%013d", enterpriseId);
    }

    /** 购买主体的标识就用它的本部企业的标识。 */
    public static long buyerId(long principalEnterpriseId) {
        return principalEnterpriseId;
    }

    /** 一家企业的第 k 条集团归并关系（k 从 0 起，最多 10 条）。 */
    public static long memberId(long enterpriseId, int k) {
        return enterpriseId * MEMBER_SLOTS + requireBelow(k, MEMBER_SLOTS);
    }

    public static long memberIdMin() {
        return ENTERPRISE_MIN * MEMBER_SLOTS;
    }

    public static long memberIdMax() {
        return ENTERPRISE_MAX * MEMBER_SLOTS + MEMBER_SLOTS - 1;
    }

    /** 一家企业的板块状态变到第 statusVersion 版的那条事件（版本号从 1 起，最多 99）。 */
    public static long eventId(long enterpriseId, long statusVersion) {
        return enterpriseId * EVENT_SLOTS + requireBelow((int) statusVersion, EVENT_SLOTS);
    }

    public static long eventIdMin() {
        return ENTERPRISE_MIN * EVENT_SLOTS;
    }

    public static long eventIdMax() {
        return ENTERPRISE_MAX * EVENT_SLOTS + EVENT_SLOTS - 1;
    }

    /** 一个仓库的第 k 个名称或别名（k 从 0 起，最多 100 个）。 */
    public static long aliasId(long warehouseId, int k) {
        return warehouseId * ALIAS_SLOTS + requireBelow(k, ALIAS_SLOTS);
    }

    public static long aliasIdMin() {
        return WAREHOUSE_MIN * ALIAS_SLOTS;
    }

    public static long aliasIdMax() {
        return WAREHOUSE_MAX * ALIAS_SLOTS + ALIAS_SLOTS - 1;
    }

    private static int requireBelow(int k, int slots) {
        if (k < 0 || k >= slots) {
            throw new IllegalArgumentException("序号要在 0 到 " + (slots - 1) + " 之间：" + k);
        }
        return k;
    }
}
