package com.sdp.masterdata.dimension;

import com.sdp.common.error.BizException;
import com.sdp.masterdata.dimension.DimensionChange.BandDraft;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 统计维度、分段与取值表的规则，都是不碰数据库的纯函数：给它现在的数据和想改成什么，不合规则就抛出带错误码的异常。
 * {@link DimensionChangeService} 校验和生效时用的是同一套。
 *
 * <p>规则和出处（没有写出处的是〔自行决定〕，在 backend/README.md“统计维度、分段与取值表”里逐条列了）：
 * <ul>
 *   <li>标准写法：数值取值是正数，小数位不超过这个维度的修约精度（PV-110“按该维度的精度修约后精确匹配”）；
 *       方矩管的规格是“小边*大边”（MD-36）；公称口径是 DN 加数字；外径是 Φ 加数字；别的规格是不超过 64 个字的文字；</li>
 *   <li>公称口径与外径对照表：标准外径不能改（MD-38）；不同公称口径的外径范围（外径加减容差）互不重叠（MD-38“保存时校验”），
 *       所以两个不同公称口径的外径至少相差两倍容差以上；调整容差时用新的容差再校验一遍；</li>
 *   <li>规格合并组：至少两个规格，一个规格只属于一个组（MD-37）；最多 20 个规格；</li>
 *   <li>分段：互不重叠、覆盖全部取值、左闭右开、首末段开口（PV-79）。数值段只给下界，上界就是下一个下界，
 *       所以不可能重叠或留空；恰好一段没有下界（开口的首段）。按规格归组的，一个规格只在一段里。一套分段 2 到 50 段；</li>
 *   <li>理论重量是正数，不超过 3 位小数（MD-21）。</li>
 * </ul>
 */
public final class DimensionRules {

    public static final int MAX_TEXT_LENGTH = 64;
    public static final int MAX_INCH_NAME_LENGTH = 32;
    public static final int MAX_GROUP_MEMBERS = 20;
    public static final int MIN_BANDS = 2;
    public static final int MAX_BANDS = 50;
    public static final int MAX_BAND_MEMBERS = 500;
    public static final int MAX_STANDARD_LENGTH = 32;
    /** 容差的上限，和参数中心登记的范围一样。 */
    public static final BigDecimal MAX_TOLERANCE = BigDecimal.TEN;

    private static final Pattern NUMBER = Pattern.compile("\\d{1,8}(\\.\\d{1,4})?");
    private static final Pattern SQUARE = Pattern.compile("\\d{1,5}(\\.\\d{1,2})?\\*\\d{1,5}(\\.\\d{1,2})?");
    private static final Pattern DN = Pattern.compile("DN\\d{1,4}");
    private static final Pattern DIAMETER = Pattern.compile("Φ?\\d{1,5}(\\.\\d{1,2})?");
    private static final Pattern INCH = Pattern.compile("寸|分|\"");
    private static final Pattern CONTROL = Pattern.compile("\\p{Cntrl}");
    private static final BigDecimal MAX_WEIGHT = new BigDecimal("100000");
    private static final BigDecimal TWO = BigDecimal.valueOf(2);

    private DimensionRules() {
    }

    /**
     * 整理好的一个标准取值。
     *
     * @param code        标准写法
     * @param numValue    数值取值的数值；规格为 null
     * @param displayName 显示的写法
     */
    public record ValueDraft(String code, BigDecimal numValue, String displayName) {

        public String matchKey() {
            return SpecKeys.key(code);
        }
    }

    // ---------------------------------------------------------------- 标准规格和标准取值

    /** 把要新增的规格或取值按这个维度的归一方式整理成标准写法。 */
    public static ValueDraft valueDraft(DimDef def, String value, String displayName) {
        if (!def.valueSource().listed()) {
            throw new BizException(DimensionErrorCode.VALUE_SOURCE_NOT_LISTED);
        }
        String text = SpecKeys.text(value);
        String key = SpecKeys.key(value);
        String code;
        BigDecimal number = null;
        switch (def.specNorm()) {
            case NUMERIC -> {
                number = positive(text, "取值");
                if (def.roundScale() != null && number.stripTrailingZeros().scale() > def.roundScale()) {
                    throw invalid("取值的小数位不能超过这个维度的修约精度（" + def.roundScale() + " 位）");
                }
                code = SpecKeys.plain(number);
            }
            case SQUARE_TUBE -> code = squareSpec(value);
            case NOMINAL_DN -> code = dnCode(value);
            case OUTER_DIAMETER -> {
                if (!DIAMETER.matcher(key).matches()) {
                    throw invalid("外径规格写成 Φ 加数字，如 Φ108");
                }
                code = "Φ" + SpecKeys.plain(SpecKeys.firstNumber(key));
            }
            case EXACT -> {
                code = value == null ? "" : value.strip();
                if (key.isEmpty() || code.length() > MAX_TEXT_LENGTH || CONTROL.matcher(code).find()) {
                    throw invalid("规格不能为空，不超过六十四个字");
                }
            }
            default -> throw new BizException(DimensionErrorCode.VALUE_SOURCE_NOT_LISTED);
        }
        String display = displayName == null || displayName.isBlank()
                ? (number == null ? code : SpecKeys.display(number)) : displayName.strip();
        if (display.length() > MAX_TEXT_LENGTH || CONTROL.matcher(display).find()) {
            throw invalid("显示的写法不超过六十四个字");
        }
        return new ValueDraft(code, number, display);
    }

    /** 别名、等价写法：不能为空，不超过 64 个字。返回原写法（去掉前后的空白）。 */
    public static String aliasText(String raw) {
        String text = raw == null ? "" : raw.strip();
        if (SpecKeys.key(text).isEmpty() || text.length() > MAX_TEXT_LENGTH || CONTROL.matcher(text).find()) {
            throw invalid("写法不能为空，不超过六十四个字");
        }
        return text;
    }

    public static long enterpriseScope(long enterpriseId) {
        if (enterpriseId < 0) {
            throw invalid("企业标识不对");
        }
        return enterpriseId;
    }

    // ---------------------------------------------------------------- 方矩管的边长和合并组

    /** 方矩管的规格整理成“小边*大边”。 */
    public static String squareSpec(String raw) {
        String key = SpecKeys.key(raw);
        if (!SQUARE.matcher(key).matches()) {
            throw invalid("方矩管的规格写成“边长*边长”，如 50*100");
        }
        List<BigDecimal> sides = SpecKeys.numbers(key);
        if (sides.get(0).signum() <= 0 || sides.get(1).signum() <= 0) {
            throw invalid("边长要大于 0");
        }
        return SpecKeys.plain(sides.get(0).min(sides.get(1))) + "*" + SpecKeys.plain(sides.get(0).max(sides.get(1)));
    }

    /** 合并组里规格的顺序（照原型）：两边之和小的在前，一样时小边小的在前。 */
    public static final Comparator<String> SQUARE_ORDER = Comparator
            .comparing((String spec) -> SpecKeys.numbers(spec).stream().reduce(BigDecimal.ZERO, BigDecimal::add))
            .thenComparing(spec -> SpecKeys.numbers(spec).get(0));

    /** 合并组的成员：整理成标准写法，至少两个、不重复、不超过上限，按 {@link #SQUARE_ORDER} 排好。 */
    public static List<String> groupMembers(DimDef.SpecNorm family, List<String> members) {
        if (family == null || !family.mergeable()) {
            throw new BizException(DimensionErrorCode.MERGE_GROUP_INVALID,
                    DimensionErrorCode.MERGE_GROUP_INVALID.message() + "：这个品名族没有规格合并组");
        }
        List<String> specs = new ArrayList<>();
        for (String member : members) {
            String spec = squareSpec(member);
            if (specs.contains(spec)) {
                throw mergeInvalid("规格 " + spec + " 重复了");
            }
            specs.add(spec);
        }
        if (specs.size() < 2) {
            throw mergeInvalid("一个组至少两个规格");
        }
        if (specs.size() > MAX_GROUP_MEMBERS) {
            throw mergeInvalid("一个组最多 " + MAX_GROUP_MEMBERS + " 个规格");
        }
        specs.sort(SQUARE_ORDER);
        return specs;
    }

    // ---------------------------------------------------------------- 公称口径与外径对照表

    public static String dnCode(String raw) {
        String key = SpecKeys.key(raw);
        if (!DN.matcher(key).matches()) {
            throw invalid("公称口径写成 DN 加数字，如 DN50");
        }
        return "DN" + SpecKeys.plain(SpecKeys.firstNumber(key));
    }

    /** 外径，毫米：正数，不超过 3 位小数。 */
    public static BigDecimal outerDiameter(String raw) {
        BigDecimal value = positive(SpecKeys.text(raw), "外径");
        if (value.stripTrailingZeros().scale() > 3) {
            throw invalid("外径不超过三位小数");
        }
        return value;
    }

    /** 英制、俗称：要带“寸”“分”或英寸的引号（归一时靠这个认出它是叫法），不能带乘号，不超过 32 个字。 */
    public static String inchName(String raw) {
        String name = raw == null ? "" : raw.strip();
        String key = SpecKeys.inchText(name);
        if (name.isEmpty() || name.length() > MAX_INCH_NAME_LENGTH || key.contains("*") || key.startsWith("DN")
                || !INCH.matcher(key).find()) {
            throw invalid("英制或俗称要带“寸”“分”或英寸的引号，不带乘号，不超过三十二个字");
        }
        return name;
    }

    public static BigDecimal tolerance(BigDecimal value) {
        if (value == null || value.signum() < 0 || value.compareTo(MAX_TOLERANCE) > 0
                || value.stripTrailingZeros().scale() > 2) {
            throw invalid("容差在 0 到 10 毫米之间，不超过两位小数");
        }
        return value;
    }

    /**
     * 不同公称口径的外径范围（外径加减容差）互不重叠（MD-38）。有重叠就抛 {@link DimensionErrorCode#DN_OD_OVERLAP}。
     *
     * @param entries   对照表里的行（叫法的不看）
     * @param tolerance 容差，毫米
     */
    public static void outerDiametersApart(List<DnEntry> entries, BigDecimal tolerance) {
        List<DnEntry> ods = entries.stream().filter(e -> e.kind().outerDiameter() && e.numValue() != null)
                .sorted(Comparator.comparing(DnEntry::numValue)).toList();
        BigDecimal gap = tolerance.multiply(TWO);
        for (int i = 0; i < ods.size(); i++) {
            for (int j = i + 1; j < ods.size(); j++) {
                DnEntry a = ods.get(i);
                DnEntry b = ods.get(j);
                if (b.numValue().subtract(a.numValue()).compareTo(gap) > 0) {
                    break;
                }
                if (!a.dnCode().equals(b.dnCode())) {
                    throw new BizException(DimensionErrorCode.DN_OD_OVERLAP, DimensionErrorCode.DN_OD_OVERLAP.message()
                            + "：" + a.dnCode() + " 的外径 " + SpecKeys.plain(a.numValue()) + " 和 " + b.dnCode()
                            + " 的外径 " + SpecKeys.plain(b.numValue()) + " 在容差 ±" + SpecKeys.plain(tolerance)
                            + " 毫米内分不开");
                }
            }
        }
    }

    // ---------------------------------------------------------------- 分段

    /**
     * 校验一套要发布的分段，返回整理好的各段（标识先记 0，上界已经推出来）。
     */
    public static List<BandScheme.Band> bands(BandScheme.Kind kind, List<BandDraft> drafts) {
        if (kind == null) {
            throw bandInvalid("要说明怎么分段");
        }
        if (drafts.size() < MIN_BANDS || drafts.size() > MAX_BANDS) {
            throw bandInvalid("一套分段 " + MIN_BANDS + " 到 " + MAX_BANDS + " 段");
        }
        Set<String> names = new HashSet<>();
        for (BandDraft draft : drafts) {
            String name = draft.name() == null ? "" : draft.name().strip();
            if (name.isEmpty() || name.length() > MAX_TEXT_LENGTH || CONTROL.matcher(name).find()) {
                throw bandInvalid("段的名称不能为空，不超过六十四个字");
            }
            if (!names.add(name)) {
                throw bandInvalid("段的名称“" + name + "”重复了");
            }
        }
        return kind.numeric() ? numericBands(kind, drafts) : groupBands(drafts);
    }

    private static List<BandScheme.Band> numericBands(BandScheme.Kind kind, List<BandDraft> drafts) {
        List<BigDecimal> lowers = new ArrayList<>();
        int open = 0;
        for (BandDraft draft : drafts) {
            if (!draft.members().isEmpty()) {
                throw bandInvalid("按数值分段的段不能带规格成员");
            }
            if (draft.lower() == null) {
                open++;
                continue;
            }
            if (draft.lower().signum() < 0 || draft.lower().stripTrailingZeros().scale() > 4
                    || draft.lower().precision() - draft.lower().scale() > 10
                    || (kind == BandScheme.Kind.RATIO && draft.lower().signum() == 0)) {
                throw bandInvalid("分段点要是不小于 0 的数（比值分段要大于 0），不超过四位小数");
            }
            if (lowers.stream().anyMatch(l -> l.compareTo(draft.lower()) == 0)) {
                throw bandInvalid("分段点 " + SpecKeys.plain(draft.lower()) + " 重复了，两段会重叠");
            }
            lowers.add(draft.lower());
        }
        if (open != 1) {
            throw bandInvalid("要有而且只有一段不给下界（开口的首段），这样才覆盖全部取值");
        }
        lowers.sort(Comparator.naturalOrder());
        List<BandScheme.Band> bands = new ArrayList<>();
        int seq = 0;
        for (BandDraft draft : drafts) {
            BigDecimal upper = draft.lower() == null ? lowers.get(0)
                    : lowers.stream().filter(l -> l.compareTo(draft.lower()) > 0).findFirst().orElse(null);
            bands.add(new BandScheme.Band(0, ++seq, draft.name().strip(), draft.lower(), upper, List.of()));
        }
        return bands;
    }

    private static List<BandScheme.Band> groupBands(List<BandDraft> drafts) {
        Set<String> seen = new HashSet<>();
        List<BandScheme.Band> bands = new ArrayList<>();
        int seq = 0;
        int total = 0;
        for (BandDraft draft : drafts) {
            if (draft.lower() != null) {
                throw bandInvalid("按规格归组的段不能带分段点");
            }
            if (draft.members().isEmpty()) {
                throw bandInvalid("段“" + draft.name().strip() + "”里没有规格");
            }
            List<String> members = new ArrayList<>();
            for (String member : draft.members()) {
                String spec = member == null ? "" : member.strip();
                String key = SpecKeys.key(spec);
                if (key.isEmpty() || spec.length() > MAX_TEXT_LENGTH || CONTROL.matcher(spec).find()) {
                    throw bandInvalid("段里的规格不能为空，不超过六十四个字");
                }
                if (!seen.add(key)) {
                    throw bandInvalid("规格 " + spec + " 出现在了两段里，一个规格只能属于一段");
                }
                members.add(spec);
            }
            total += members.size();
            bands.add(new BandScheme.Band(0, ++seq, draft.name().strip(), null, null, members));
        }
        if (total > MAX_BAND_MEMBERS) {
            throw bandInvalid("一套分段里最多 " + MAX_BAND_MEMBERS + " 个规格");
        }
        return bands;
    }

    /** 两套分段是不是一样（不看标识）。 */
    public static boolean sameBands(BandScheme current, BandScheme.Kind kind, List<BandScheme.Band> bands) {
        if (current.kind() != kind || current.bands().size() != bands.size()) {
            return false;
        }
        for (int i = 0; i < bands.size(); i++) {
            BandScheme.Band a = current.bands().get(i);
            BandScheme.Band b = bands.get(i);
            if (!a.name().equals(b.name()) || !sameNumber(a.lower(), b.lower()) || !sameNumber(a.upper(), b.upper())
                    || !a.members().stream().map(SpecKeys::key).toList()
                            .equals(b.members().stream().map(SpecKeys::key).toList())) {
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- 理论重量

    public static String modelCode(String raw) {
        String model = raw == null ? "" : raw.strip();
        if (SpecKeys.key(model).isEmpty() || model.length() > MAX_TEXT_LENGTH || CONTROL.matcher(model).find()) {
            throw invalid("型号不能为空，不超过六十四个字");
        }
        return model;
    }

    public static BigDecimal kgPerMeter(BigDecimal value) {
        if (value == null || value.signum() <= 0 || value.compareTo(MAX_WEIGHT) >= 0
                || value.stripTrailingZeros().scale() > 3) {
            throw invalid("每米的理论重量要大于 0，不超过三位小数");
        }
        return value;
    }

    public static String standard(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String standard = raw.strip();
        if (standard.length() > MAX_STANDARD_LENGTH || CONTROL.matcher(standard).find()) {
            throw invalid("依据的标准不超过三十二个字");
        }
        return standard;
    }

    // ---------------------------------------------------------------- 小工具

    static boolean sameNumber(BigDecimal a, BigDecimal b) {
        return a == null ? b == null : b != null && a.compareTo(b) == 0;
    }

    private static BigDecimal positive(String text, String what) {
        if (!NUMBER.matcher(text).matches()) {
            throw invalid(what + "要是一个数");
        }
        BigDecimal value = new BigDecimal(text);
        if (value.signum() <= 0) {
            throw invalid(what + "要大于 0");
        }
        return value;
    }

    static BizException invalid(String detail) {
        return new BizException(DimensionErrorCode.CHANGE_INVALID,
                DimensionErrorCode.CHANGE_INVALID.message() + "：" + detail);
    }

    private static BizException mergeInvalid(String detail) {
        return new BizException(DimensionErrorCode.MERGE_GROUP_INVALID,
                DimensionErrorCode.MERGE_GROUP_INVALID.message() + "：" + detail);
    }

    private static BizException bandInvalid(String detail) {
        return new BizException(DimensionErrorCode.BAND_INVALID,
                DimensionErrorCode.BAND_INVALID.message() + "：" + detail);
    }
}
