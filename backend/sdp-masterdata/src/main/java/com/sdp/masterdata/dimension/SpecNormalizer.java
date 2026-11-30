package com.sdp.masterdata.dimension;

import com.sdp.masterdata.dimension.NormalizedSpec.DimValue;
import com.sdp.masterdata.dimension.NormalizedSpec.Kind;
import com.sdp.masterdata.dimension.ProductDimensions.DimView;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 规格归一的算法（MD-33 至 MD-39，PRD 08 第 3.3 节）。照原型 mock.js 的 parseSpec 写，同一批写法的结果要和它一样
 * （对照用例在 docs/dev/acceptance/T-M1-02/norm-vectors.tsv）。和原型不一样的地方只有三处，都是原型没有的功能：
 * 登记过的别名和等价写法会用上；数值先按维度的精度修约再匹配；建材、型材、其他品类的规格也能归一（原型只做了管材、板材）。
 *
 * <p>只用 {@link ProductDimensions} 里已经读出来的内容，不查库。
 */
final class SpecNormalizer {

    private static final Pattern INCH = Pattern.compile("寸|分|\"");
    private static final Pattern EXPLICIT_OD = Pattern.compile("^(Φ|外径|OD).*");
    private static final Pattern PLAIN_DIAMETER = Pattern.compile("^Φ?\\d+(\\.\\d+)?(MM)?$");
    private static final String TO_QUEUE = "进入待归一队列";

    private SpecNormalizer() {
    }

    static NormalizedSpec normalize(ProductDimensions pd, String raw, long enterpriseId) {
        Run run = new Run(pd, SpecKeys.text(raw), enterpriseId);
        if (run.text.isEmpty() || pd.dims().isEmpty()) {
            return run.pending("没有填规格，" + TO_QUEUE);
        }
        return switch (pd.dims().get(0).def().specNorm()) {
            case NUMERIC -> run.plate();
            case SQUARE_TUBE -> run.squareTube();
            case NOMINAL_DN -> run.nominalDn();
            case OUTER_DIAMETER -> run.outerDiameter();
            default -> run.exact();
        };
    }

    /** 一次归一：带着已经做过的步骤往下走。 */
    private static final class Run {

        private final ProductDimensions pd;
        private final String text;
        private final long enterpriseId;
        private final String productName;
        private final DimView d1;
        private final DimView d2;
        private final List<String> parts;
        private final List<String> steps = new ArrayList<>();

        Run(ProductDimensions pd, String text, long enterpriseId) {
            this.pd = pd;
            this.text = text;
            this.enterpriseId = enterpriseId;
            this.productName = pd.info().product().name();
            this.d1 = pd.dims().isEmpty() ? null : pd.dims().get(0);
            this.d2 = pd.dims().size() > 1 ? pd.dims().get(1) : null;
            this.parts = Arrays.stream(text.split("\\*")).map(String::strip).filter(s -> !s.isEmpty()).toList();
        }

        private String part(int index) {
            return index < parts.size() ? parts.get(index) : "";
        }

        NormalizedSpec pending(String reason) {
            return new NormalizedSpec(pd.productId(), text, true, reason, null, null, null, null, null, null, steps);
        }

        private NormalizedSpec done(DimValue dim1, DimValue dim2, String specCode, String mergeGroup,
                BigDecimal stdOuterDiameter, String extra) {
            return new NormalizedSpec(pd.productId(), text, false, null, dim1, dim2, specCode, mergeGroup,
                    stdOuterDiameter, extra, steps);
        }

        /** 数值维度：修约以后和取值表精确匹配，不就近归并（PV-110）。 */
        private DimValue numeric(DimView dim, BigDecimal value) {
            String name = dim.dim().name();
            if (value == null) {
                steps.add("没有写" + name + "，归“" + dim.blankLabel() + "”");
                return new DimValue(dim.dim().dimId(), name, Kind.BLANK, null, null, dim.blankLabel(), null,
                        NormalizedSpec.HINT_UNBANDED);
            }
            Integer scale = dim.def().roundScale();
            BigDecimal rounded = scale == null ? value : value.setScale(scale, RoundingMode.HALF_UP);
            Optional<StdValue> hit = dim.enabledOrAlias(SpecKeys.plain(rounded), enterpriseId);
            if (hit.isPresent()) {
                steps.add(name + " " + hit.get().displayName() + " 在标准取值表内");
                return matched(dim, hit.get(), hit.get().displayName(), null);
            }
            steps.add(name + " " + SpecKeys.plain(value) + " 不在标准取值表内，归“" + dim.otherLabel()
                    + "”，同时进入候选取值清单");
            return new DimValue(dim.dim().dimId(), name, Kind.OTHER, null, null, dim.otherLabel(), null,
                    NormalizedSpec.HINT_VALUE_UNLISTED);
        }

        private static DimValue matched(DimView dim, StdValue value, String label, String bandName) {
            return new DimValue(dim.dim().dimId(), dim.dim().name(), Kind.MATCHED, value.valueId(), value.code(),
                    label, bandName, null);
        }

        // ------------------------------------------------------------ 板材：厚度*宽度*长度，长度写 C 是卷

        NormalizedSpec plate() {
            BigDecimal thickness = SpecKeys.firstNumber(part(0));
            BigDecimal width = SpecKeys.firstNumber(part(1));
            String length = part(2).toUpperCase(java.util.Locale.ROOT);
            if (thickness == null) {
                return pending("没有识别出" + d1.dim().name() + "，" + TO_QUEUE);
            }
            String widthName = d2 == null ? "宽度" : d2.dim().name();
            steps.add("按“" + d1.dim().name() + "*" + widthName + "*长度”拆开：" + d1.dim().name() + " "
                    + SpecKeys.plain(thickness) + "，" + widthName + " "
                    + (width == null ? "未填" : SpecKeys.plain(width))
                    + (length.isEmpty() ? "" : "，长度 " + ("C".equals(length) ? "C（卷，不定尺）" : length)));
            DimValue first = numeric(d1, thickness);
            DimValue second = d2 == null ? null : numeric(d2, width);
            String extra = length.isEmpty() ? null : "C".equals(length) ? "卷" : "定尺 " + length;
            return done(first, second, null, null, null, extra);
        }

        // ------------------------------------------------------------ 方矩管：边长*边长*壁厚

        NormalizedSpec squareTube() {
            List<BigDecimal> numbers = SpecKeys.numbers(text);
            StdValue spec;
            BigDecimal wall;
            if (numbers.size() < 2) {
                Optional<StdValue> alias = d1.byAlias(SpecKeys.key(text), enterpriseId);
                if (alias.isEmpty()) {
                    return pending("没有识别出两个边长，" + TO_QUEUE);
                }
                spec = alias.get();
                wall = null;
                steps.add("“" + text + "”是登记过的写法，对到 " + spec.code());
            } else {
                BigDecimal a = numbers.get(0).min(numbers.get(1));
                BigDecimal b = numbers.get(0).max(numbers.get(1));
                String written = SpecKeys.plain(numbers.get(0)) + "*" + SpecKeys.plain(numbers.get(1));
                String code = SpecKeys.plain(a) + "*" + SpecKeys.plain(b);
                wall = numbers.size() >= 3 ? numbers.get(2) : null;
                steps.add("按“边长*边长*壁厚”拆开：边长 " + SpecKeys.plain(numbers.get(0)) + " 和 "
                        + SpecKeys.plain(numbers.get(1)) + (wall == null ? "" : "，壁厚 " + SpecKeys.plain(wall)));
                steps.add(numbers.get(0).compareTo(numbers.get(1)) > 0
                        ? "边长按“小边*大边”归一：" + written + " 与 " + code + " 是同一个规格"
                        : "边长已是“小边*大边”的写法：" + code);
                Optional<StdValue> listed = d1.enabled(SpecKeys.key(code));
                if (listed.isEmpty()) {
                    listed = d1.byAlias(SpecKeys.key(code), enterpriseId);
                    if (listed.isEmpty()) {
                        return pending(code + " 不在" + productName + "的标准规格清单内，" + TO_QUEUE
                                + "，由运营人员新增规格或对到已有规格");
                    }
                    steps.add(code + " 是登记过的写法，对到 " + listed.get().code());
                }
                spec = listed.get();
            }
            Optional<MergeGroup> group = pd.mergeGroupOf(spec.code());
            String label = spec.displayName();
            String groupName = null;
            if (group.isPresent()) {
                groupName = group.get().name();
                steps.add(spec.code() + " 在规格合并组“" + groupName + "”里，对上游显示为“" + groupName + "”一行");
                // 这个品名的清单里没有的成员不显示在它的这一行上
                label = String.join("/", group.get().members().stream()
                        .filter(m -> d1.enabled(SpecKeys.key(m)).isPresent()).toList());
            }
            DimValue second = d2 == null ? null : numeric(d2, wall);
            return done(matched(d1, spec, label, null), second, spec.code(), groupName, null, null);
        }

        // ------------------------------------------------------------ 焊管、镀锌管：公称口径

        NormalizedSpec nominalDn() {
            String head = part(0);
            BigDecimal wall = parts.size() >= 2 ? SpecKeys.firstNumber(parts.get(1)) : null;
            String key = SpecKeys.inchText(head);
            String dn = null;
            String how = null;
            Optional<StdValue> confirmed = d1.byAlias(SpecKeys.key(head), enterpriseId);
            if (confirmed.isPresent()) {
                dn = confirmed.get().code();
                how = "“" + head + "”是登记过的写法，对到 " + dn;
            } else if (key.startsWith("DN")) {
                BigDecimal number = SpecKeys.firstNumber(key);
                dn = number == null ? null : knownDn("DN" + SpecKeys.plain(number));
                how = "写的是公称口径，直接对到 " + dn;
            } else if (INCH.matcher(key).find()) {
                String inchKey = "IN:" + key;
                dn = pd.dnEntries().stream().filter(e -> e.kind() == DnEntry.Kind.INCH && e.matchKey().equals(inchKey))
                        .map(DnEntry::dnCode).findFirst().orElse(null);
                how = "写的是英制或俗称“" + head + "”，按对照表对到 " + dn;
            } else {
                BigDecimal value = SpecKeys.firstNumber(key);
                if (value != null) {
                    boolean explicitOd = EXPLICIT_OD.matcher(key).matches();
                    Optional<DnEntry> byOd = nearestOuterDiameter(value);
                    String byDn = explicitOd ? null : knownDn("DN" + SpecKeys.plain(value));
                    String shown = SpecKeys.plain(value);
                    if (byOd.isPresent() && byDn == null) {
                        dn = byOd.get().dnCode();
                        how = "写的是外径 " + shown + "，与 " + dn + " 的外径 " + byOd.get().text() + " 相差在 ±"
                                + SpecKeys.plain(pd.tolerance()) + " mm 内，归到 " + dn;
                    } else if (byDn != null && byOd.isEmpty()) {
                        dn = byDn;
                        how = "数值 " + shown + " 不是对照表里的外径，是公称口径的数值，对到 " + dn;
                    } else if (byDn != null) {
                        return pending("数值 " + shown + " 既可能是公称口径 " + byDn + "，也可能是 "
                                + byOd.get().dnCode() + " 的外径，不自动归一，" + TO_QUEUE + "，由运营人员确认");
                    }
                }
            }
            if (dn == null) {
                return pending("“" + head + "”没有对到公称口径：不是 DN、英制写法，也不在外径对照表的范围内，" + TO_QUEUE);
            }
            Optional<StdValue> spec = d1.enabled(SpecKeys.key(dn));
            if (spec.isEmpty()) {
                steps.add(how);
                return pending(dn + " 不在" + productName + "的标准规格清单内，" + TO_QUEUE);
            }
            steps.add(how);
            String code = dn;
            BigDecimal stdOd = pd.dnEntries().stream()
                    .filter(e -> e.kind() == DnEntry.Kind.STD_OD && e.dnCode().equals(code))
                    .map(DnEntry::numValue).findFirst().orElse(null);
            DimValue second = d2 == null ? null : numeric(d2, wall);
            return done(matched(d1, spec.get(), spec.get().displayName(), null), second, code, null, stdOd, null);
        }

        private String knownDn(String dnCode) {
            return pd.dnEntries().stream().anyMatch(e -> e.dnCode().equals(dnCode)) ? dnCode : null;
        }

        /** 容差以内离得最近的那个外径；对照表保存时保证了不同公称口径的外径范围不重叠，所以最多对到一个公称口径。 */
        private Optional<DnEntry> nearestOuterDiameter(BigDecimal value) {
            BigDecimal tolerance = pd.tolerance();
            return pd.dnEntries().stream()
                    .filter(e -> e.kind().outerDiameter() && e.numValue() != null
                            && e.numValue().subtract(value).abs().compareTo(tolerance) <= 0)
                    .min(Comparator.comparing(e -> e.numValue().subtract(value).abs()));
        }

        // ------------------------------------------------------------ 无缝管：外径

        NormalizedSpec outerDiameter() {
            BigDecimal od = SpecKeys.firstNumber(part(0));
            BigDecimal wall = parts.size() >= 2 ? SpecKeys.firstNumber(parts.get(1)) : null;
            Optional<StdValue> spec = od == null ? Optional.empty() : d1.enabled(SpecKeys.key("Φ" + SpecKeys.plain(od)));
            if (spec.isEmpty()) {
                spec = d1.byAlias(SpecKeys.key(part(0)), enterpriseId);
                if (spec.isEmpty()) {
                    return pending((od == null ? "没有识别出外径"
                            : "外径 " + SpecKeys.plain(od) + " 不在" + productName + "的标准规格清单内") + "，" + TO_QUEUE);
                }
                steps.add("“" + part(0) + "”是登记过的写法，对到 " + spec.get().code());
            } else {
                steps.add(productName + "按外径：外径 " + SpecKeys.plain(od) + " 对到 " + spec.get().code());
            }
            DimValue second = d2 == null ? null : numeric(d2, wall);
            return done(matched(d1, spec.get(), spec.get().displayName(), null), second, spec.get().code(), null,
                    null, null);
        }

        // ------------------------------------------------------------ 建材、型材、其他品类：和清单精确匹配

        NormalizedSpec exact() {
            String key = SpecKeys.key(text);
            Optional<StdValue> spec = d1.enabledOrAlias(key, enterpriseId);
            if (spec.isEmpty() && PLAIN_DIAMETER.matcher(key).matches()) {
                // 只写了一个数（12、12mm）的，按直径的写法 Φ12 再对一次
                spec = d1.enabledOrAlias("Φ" + SpecKeys.plain(SpecKeys.firstNumber(key)), enterpriseId);
            }
            Optional<BandScheme> scheme = d1.scheme();
            if (spec.isPresent()) {
                StdValue value = spec.get();
                String band = scheme.flatMap(s -> s.bandOfSpec(value.code())).map(BandScheme.Band::name).orElse(null);
                steps.add("“" + text + "”对到标准规格 " + value.code() + (band == null ? "" : "，规格段“" + band + "”"));
                return done(matched(d1, value, value.displayName(), band), null, value.code(), null, null, null);
            }
            String band = scheme.flatMap(s -> s.bandOfSpec(text)).map(BandScheme.Band::name).orElse(null);
            steps.add("“" + text + "”不在" + productName + "的标准规格清单内，按原写法保留，只参与规格段及以上层级"
                    + (band == null ? "" : "；规格段“" + band + "”"));
            DimValue unlisted = new DimValue(d1.dim().dimId(), d1.dim().name(), Kind.UNLISTED, null, null, text,
                    band, null);
            return done(unlisted, null, null, null, null, null);
        }
    }
}
