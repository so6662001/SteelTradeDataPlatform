package com.sdp.masterdata.dimension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 分段字典里一个品名一个维度的一版分段（PRD 05 第 3 节 BAND_DICT，MD-19）。
 *
 * @param schemeId      标识
 * @param productId     品名
 * @param dimId         维度
 * @param kind          怎么分段
 * @param versionNo     第几版，从 1 起
 * @param effectiveDate 生效日期
 * @param active        是不是现行的一版
 * @param bands         各段，按显示的顺序
 */
public record BandScheme(long schemeId, long productId, long dimId, Kind kind, int versionNo,
                         LocalDate effectiveDate, boolean active, List<Band> bands) {

    public BandScheme {
        bands = List.copyOf(bands);
    }

    /** 怎么分段。 */
    public enum Kind {
        /** 按数值的分段点。规格取写法里的第一个数。 */
        CUT,
        /** 把规格逐个归到段。 */
        GROUP,
        /** 按“实际单重 ÷ 理论单重”的比值分段（公斤段，MD-25）。 */
        RATIO;

        public boolean numeric() {
            return this != GROUP;
        }
    }

    /**
     * 一段。数值段左闭右开，首段、末段开口（PV-79）。
     *
     * @param bandId  标识
     * @param seq     显示时排第几
     * @param name    显示名称
     * @param lower   下界（含）；开口的首段、按规格归组的段为 null
     * @param upper   上界（不含）；开口的末段、按规格归组的段为 null
     * @param members 按规格归组的段里的规格（标准写法）；数值段为空
     */
    public record Band(long bandId, int seq, String name, BigDecimal lower, BigDecimal upper, List<String> members) {

        public Band {
            members = List.copyOf(members);
        }

        boolean contains(BigDecimal value) {
            return (lower == null || value.compareTo(lower) >= 0) && (upper == null || value.compareTo(upper) < 0);
        }
    }

    /** 一个数值落在哪一段。按规格归组的分段不能这样问。 */
    public Optional<Band> bandOf(BigDecimal value) {
        if (!kind.numeric() || value == null) {
            return Optional.empty();
        }
        return bands.stream().filter(b -> b.contains(value)).findFirst();
    }

    /**
     * 一个规格落在哪一段：按规格归组的看它在哪一段的成员里；按分段点的取写法里的第一个数。
     * 比值分段（公斤段）不能这样问。
     */
    public Optional<Band> bandOfSpec(String spec) {
        if (spec == null || kind == Kind.RATIO) {
            return Optional.empty();
        }
        if (kind == Kind.CUT) {
            return bandOf(SpecKeys.firstNumber(spec));
        }
        String key = SpecKeys.key(spec);
        return bands.stream().filter(b -> b.members().stream().anyMatch(m -> SpecKeys.key(m).equals(key)))
                .findFirst();
    }
}
