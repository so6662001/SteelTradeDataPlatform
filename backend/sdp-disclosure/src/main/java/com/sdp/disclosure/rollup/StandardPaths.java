package com.sdp.disclosure.rollup;

import java.util.List;

/**
 * 五个统计维度模板的标准路径（PRD 08 第 3.2 节），和种子数据 {@code md_dim_rollup} 的 17 行一一对应
 * （测试读迁移脚本逐行核对）。运行时以主数据读出来的为准，这里给测试和没有接主数据的场合用。
 */
public final class StandardPaths {

    private StandardPaths() {
    }

    /** 建材：规格 → 规格段 → 品名。 */
    public static RollupPath rebar() {
        return RollupPath.of(List.of(
                new PathLevel(1, 1, "规格", Grain.VALUE, Grain.NONE),
                new PathLevel(2, 1, "规格段", Grain.BAND, Grain.NONE),
                new PathLevel(3, 1, "品名", Grain.ALL, Grain.NONE)));
    }

    /** 板材：实际厚度 × 实际宽度 → 厚度 → 品名（PV-121，不分段）。 */
    public static RollupPath plate() {
        return RollupPath.of(List.of(
                new PathLevel(1, 1, "厚度 × 宽度", Grain.VALUE, Grain.VALUE),
                new PathLevel(2, 1, "厚度（不分宽度）", Grain.VALUE, Grain.ALL),
                new PathLevel(3, 1, "品名", Grain.ALL, Grain.ALL)));
    }

    /** 管材：单一规格 × 实际壁厚 → 规格 → 品名（PV-121，不分段）。 */
    public static RollupPath pipe() {
        return RollupPath.of(List.of(
                new PathLevel(1, 1, "规格 × 壁厚", Grain.VALUE, Grain.VALUE),
                new PathLevel(2, 1, "规格（不分壁厚）", Grain.VALUE, Grain.ALL),
                new PathLevel(3, 1, "品名", Grain.ALL, Grain.ALL)));
    }

    /**
     * 型材：规格 × 段 → 规格（不分段）→ 规格段（型号系列）→ 品名。并存的“规格段 × 段”列在路径里，
     * 但这个库不用它（见 {@link RollupPath}）。
     */
    public static RollupPath section() {
        return RollupPath.of(List.of(
                new PathLevel(1, 1, "规格 × 段", Grain.VALUE, Grain.BAND),
                new PathLevel(2, 1, "规格（不分段）", Grain.VALUE, Grain.ALL),
                new PathLevel(2, 2, "规格段 × 段", Grain.BAND, Grain.BAND),
                new PathLevel(3, 1, "规格段（型号系列）", Grain.BAND, Grain.ALL),
                new PathLevel(4, 1, "品名", Grain.ALL, Grain.ALL)));
    }

    /** 其他品类：规格 → 规格段（如已定义）→ 品名。品名没有定义规格段时用 {@code other().without(2)}。 */
    public static RollupPath other() {
        return RollupPath.of(List.of(
                new PathLevel(1, 1, "规格", Grain.VALUE, Grain.NONE),
                new PathLevel(2, 1, "规格段（如已定义）", Grain.BAND, Grain.NONE),
                new PathLevel(3, 1, "品名", Grain.ALL, Grain.NONE)));
    }
}
