package com.sdp.common.params;

import java.util.List;

/**
 * 已向下游公示、因此不算秘密的披露参数（需求 DN-52，V0.28 修订：公示范围以下游透明账本“披露规则公示”一节实际写出的数值为准）。
 *
 * <p>业务方 2026-12-04 13:46 UTC 的答复（修订 2026-12-03 15:56 UTC 对 OQ-466 的答复）：没有“防反推参数”权限的后台角色
 * 仍然进不了参数页、看不到待生效变更、变更历史和没有公示的参数；但已经向下游公示的当前值可以出现在其他页面的说明文字里。
 * 业务方 2026-12-04 14:39、14:55 UTC：公示范围以透明账本现在画的为准；价格类的现在就公示，不等上游价格功能开放；
 * 最小变更批量（PV-33）不公示。协调方 2026-12-04 15:40 UTC 按 14:39 的答复解释（OQ-481 已确认）：透明账本“披露规则公示”
 * 里画着的参数项都算已公示，企业数展示区间、吨位修约、最细地区与时间粒度、池变更频率与单次替换比例上限、回补生效周期也在清单里。
 *
 * <p>不在这里的：最小变更批量、上卷保留成员数、价格参数定期复核周期（透明账本上没有写）。整周期的起步值（旬）透明账本上有，
 * 但它现在只有按大类的配置、没有全平台的标量参数（T-M4-25 还没做），随分品类披露粒度一节一起给（OQ-482，T-M4-27）。
 * 数据时效 T+1、可见范围、量价联动是说明文字，不是参数，不在清单里（开发文档 OQ-477、OQ-478、OQ-481）。
 *
 * <p>平台运营后台（任何登录的人）和下游侧的公示页（T-M5-10）都从这一份清单取，保证两边是同一个来源、同一组值。
 * 这里只给“当前生效的值”；待生效的变更、历史版本仍只有有权限的人经参数中心看。
 */
public final class PublishedDisclosureParams {

    private static final List<ParamDefinition> ALL = List.of(
            // 销量与库存（透明账本量类一表）
            PlatformParams.DISCLOSURE_N_MIN,
            PlatformParams.DISCLOSURE_K,
            PlatformParams.DISCLOSURE_DOMINANCE_1,
            PlatformParams.DISCLOSURE_DOMINANCE_2,
            PlatformParams.DISCLOSURE_CONTRIBUTOR_BANDS,
            PlatformParams.DISCLOSURE_TONNAGE_ROUNDING,
            PlatformParams.DISCLOSURE_FINEST_REGION,
            PlatformParams.DISCLOSURE_FINEST_TIME,
            PlatformParams.DISCLOSURE_POOL_CHANGE_FREQUENCY,
            PlatformParams.TRADE_REPLACE_RATIO_MAX,
            // 归一回补（透明账本“三项处理”第 3 项）
            PlatformParams.DISCLOSURE_BACKFILL_FREQUENCY,
            PlatformParams.DISCLOSURE_MIN_BACKFILL_BATCH,
            // 价格类（透明账本价格类一表；闸口关着时也公示）
            PlatformParams.PRICE_K,
            PlatformParams.PRICE_DOMINANCE_1,
            PlatformParams.PRICE_DOMINANCE_2,
            PlatformParams.PRICE_OTHER_BRAND_MIN_BRANDS,
            PlatformParams.PRICE_OTHER_BRAND_MAX_SHARE,
            PlatformParams.PRICE_ROUNDING,
            PlatformParams.PRICE_COVERAGE_BANDS,
            PlatformParams.PRICE_FINEST_TIME);

    private PublishedDisclosureParams() {
    }

    /** 公示的各项，按透明账本的次序：量类十项、回补两项、价格类八项，共二十项。 */
    public static List<ParamDefinition> all() {
        return ALL;
    }

    /** 这个参数是不是已向下游公示的。 */
    public static boolean isPublished(String code) {
        return ALL.stream().anyMatch(definition -> definition.code().equals(code));
    }
}
