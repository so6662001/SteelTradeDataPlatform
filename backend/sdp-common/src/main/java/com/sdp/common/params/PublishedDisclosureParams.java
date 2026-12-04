package com.sdp.common.params;

import java.util.List;

/**
 * 已向下游公示、因此不算秘密的披露参数（需求 DN-52：在下游侧固定入口公示当前生效的 k 门槛、优势度门槛、最小数据池规模）。
 *
 * <p>业务方 2026-12-04 13:46 UTC 的答复（修订 2026-12-03 15:56 UTC 对 OQ-466 的答复）：没有“防反推参数”权限的后台角色
 * 仍然进不了参数页、看不到待生效变更、变更历史和没有公示的参数；但已经向下游公示的当前值可以出现在其他页面的说明文字里。
 * 范围以“确实已向下游公示的当前值”为准，就是 DN-52 写明的这几项。k_价、“其他品牌”门槛、企业数区间、修约、上卷保留成员数、
 * 最小回补批量等各项，需求文档里没有写明向下游公示的条文，不在这里；要加必须先有条文（开发文档 OQ-477、OQ-478）。
 *
 * <p>平台运营后台（任何登录的人）和下游侧的公示页（T-M5-10）都从这一份清单取，保证两边是同一个来源、同一组值。
 * 这里只给“当前生效的值”；待生效的变更、历史版本仍只有有权限的人经参数中心看。
 */
public final class PublishedDisclosureParams {

    private static final List<ParamDefinition> ALL = List.of(
            PlatformParams.DISCLOSURE_K,
            PlatformParams.DISCLOSURE_DOMINANCE_1,
            PlatformParams.DISCLOSURE_DOMINANCE_2,
            PlatformParams.DISCLOSURE_N_MIN);

    private PublishedDisclosureParams() {
    }

    /** 公示的各项，按公示页的次序：k 门槛、优势度 1、优势度 2、最小数据池规模。 */
    public static List<ParamDefinition> all() {
        return ALL;
    }

    /** 这个参数是不是已向下游公示的。 */
    public static boolean isPublished(String code) {
        return ALL.stream().anyMatch(definition -> definition.code().equals(code));
    }
}
