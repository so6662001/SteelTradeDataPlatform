package com.sdp.common.params;

import com.sdp.common.audit.AuditAction;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 一种“可复核的变更类型”：一类要走提交、复核、到时间生效、留版本这套流程（PRD 04 的 SM-26）的内容。
 * 平台参数是其中一种（sdp-params 里已经登记）；带动奖励规则、商品价格、规模档这类整份规则，
 * 由各自的任务实现这个接口并登记成 Spring 组件，流程、接口、审计、通知事件就都有了，不用再写。
 * 例子见 backend/README.md 的“登记一种新的可复核的变更类型”。
 *
 * <p>一个类型下面可以有多个对象（{@code objectKey}），每个对象各自留版本、各自同时只能有一条在途的变更。
 * 整份规则只有一个对象的，对象键用一个固定的值。内容一律是字符串（一般是 JSON），流程不解读它。
 *
 * <p>实现要没有副作用、不依赖登录的人：这些方法在提交、复核、生效、列表里都会被调用。
 */
public interface ReviewableChangeType {

    /** 类型编码：大写字母、数字、下划线，最长 32 个字符。会写进库里，定了以后不要改。 */
    String code();

    /** 类型的名称，给人看的。 */
    String label();

    /** 申请编号的前缀，例如 CHG；编号的样子是 前缀-日期-当日序号。 */
    String numberPrefix();

    /**
     * 这个对象归哪一项功能管、提交和复核各要哪个动作。
     *
     * @throws com.sdp.common.error.BizException 没有这个对象（{@link ParamErrorCode#UNKNOWN_OBJECT}）
     */
    ChangeAccess access(String objectKey);

    /** 对象的名称，给人看的。 */
    String objectName(String objectKey);

    /**
     * 检查提交上来的内容，返回整理以后的写法（存进库里、以后原样给读的一方）。
     *
     * @throws com.sdp.common.error.BizException 内容不合要求（{@link ParamErrorCode#VALUE_INVALID}），说明会给提交的人看
     */
    String normalize(String objectKey, String rawValue);

    /** 这个类型下面全部的对象键；对象不固定、列不出来的返回空列表（这时必须自己实现 {@link #accesses()}）。 */
    default List<String> objectKeys() {
        return List.of();
    }

    /**
     * 这个类型下面的对象一共归哪几项功能管（去重）。用来判断登录的人看不看得到这个类型、
     * 在这个类型里有没有能提交、能复核的对象。默认按 {@link #objectKeys()} 逐个算。
     */
    default Set<ChangeAccess> accesses() {
        Set<ChangeAccess> accesses = new LinkedHashSet<>();
        for (String objectKey : objectKeys()) {
            accesses.add(access(objectKey));
        }
        return accesses;
    }

    /** 内容给人看的写法（列表、通知里用），最长 500 个字符，超出的会被截断。默认就是内容本身。 */
    default String describe(String objectKey, String value) {
        return value;
    }

    /** 从来没有生效过任何变更时，这个对象的内容。没有默认内容的返回空。 */
    default Optional<String> defaultValue(String objectKey) {
        return Optional.empty();
    }

    /** 这个对象的变更是否须双人复核。不须复核的，提交以后直接进入“待生效”。 */
    default boolean reviewRequired(String objectKey) {
        return true;
    }

    /** 从 before 改到 after 是放宽还是收紧；before 为 null 表示之前没有内容。 */
    default ChangeDirection direction(String objectKey, String before, String after) {
        return ChangeDirection.ADJUST;
    }

    /** 这个对象的变更要不要向全部下游公告（PRD 08 第 8.2 节“披露参数将调整”）。 */
    default boolean announces(String objectKey) {
        return false;
    }

    /**
     * 这个方向的变更至少要提前公告多少天。只在 {@link #announces} 为真时有意义。
     *
     * <p>大于 0：必须提前公告，不能关闭，天数不能比它少（放宽类，至少 {@link PlatformParams#LOOSEN_ANNOUNCE_MIN_DAYS} 天）。
     * 0：收紧类。默认提前 {@link PlatformParams#TIGHTEN_ANNOUNCE_DEFAULT_DAYS} 天公告，天数可以填
     * {@link PlatformParams#ANNOUNCE_MIN_DAYS} 天及以上；可以关闭公告，关闭必须填原因，关闭了的在生效时通知下游。
     */
    default int minAnnounceDays(String objectKey, ChangeDirection direction) {
        return 0;
    }

    /**
     * 检查这条变更和同一类里别的对象冲突不冲突。提交和复核时各调用一次。
     *
     * @throws com.sdp.common.error.BizException 冲突（{@link ParamErrorCode#CONSTRAINT_CONFLICT}）
     */
    default void check(ChangeCheck check) {
    }

    /** 审计里记成哪个动作。带动奖励规则用 {@link AuditAction#REWARD_RULE_CHANGE}。 */
    default AuditAction auditAction() {
        return AuditAction.PARAM_CHANGE;
    }

    /**
     * 审计里要不要记变更前后的内容。内容是平台自己定的参数和规则时记（默认）；
     * 内容里带着某一家企业的价格、金额这类经营数据的（例如合同价），返回 false，审计里只记“变过”。
     */
    default boolean auditValues() {
        return true;
    }
}
