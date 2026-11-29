package com.sdp.common.params;

import com.sdp.common.auth.Feature;
import java.math.BigDecimal;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 一个键值型参数的定义：编码、分组、类型、取值范围、默认值、单位、是否须双人复核、改了以后什么时候起作用，
 * 以及它在 PRD 08 第 7 节里是哪一行。全部定义登记在 {@link PlatformParams}。
 *
 * <p>取值一律是字符串。{@link #normalize} 把提交上来的取值按类型和范围检查一遍并整理成固定的写法；
 * 读参数时也用它检查库里的值，库里出现不认识的值不当成合法的值用。
 */
public final class ParamDefinition {

    /** CHOICE 类型的一个选项。 */
    public record Option(String value, String label) {
    }

    /** 往哪个方向改算放宽披露。 */
    public enum LoosenWhen {
        /** 数值变大算放宽；选项类不用 */
        HIGHER,
        /** 数值变小算放宽；选项类是换到排在前面的选项算放宽（选项从细到粗排） */
        LOWER,
        /** 看不出方向 */
        NONE
    }

    /** INT_LIST 类型各项的顺序。 */
    public enum ListOrder {
        ASCENDING, DESCENDING
    }

    /** 取值范围的出处。 */
    public enum RangeSource {
        /** PRD 08 第 7 节写了建议范围 */
        PRD,
        /** PRD 没写，取原型参数页上的范围 */
        PROTOTYPE,
        /** PRD 和原型都没写，开发定的保护性范围〔自行决定〕 */
        DEV
    }

    private static final Pattern CODE = Pattern.compile("[a-z][A-Za-z0-9]*(\\.[a-z][A-Za-z0-9]*)+");
    private static final Pattern INTEGER = Pattern.compile("-?\\d{1,9}");
    private static final Pattern TIME = Pattern.compile("([01]\\d|2[0-3]):[0-5]\\d");
    private static final int MAX_LIST_SIZE = 10;

    private final String code;
    private final ParamGroup group;
    private final String name;
    private final ParamValueType type;
    private final String defaultValue;
    private final String unit;
    private final String min;
    private final String max;
    private final int scale;
    private final List<Option> options;
    private final ListOrder listOrder;
    private final Feature feature;
    private final boolean reviewRequired;
    private final boolean announce;
    private final ParamEffect effect;
    private final LoosenWhen loosenWhen;
    private final RangeSource rangeSource;
    private final String prdRow;
    private final String prdText;
    private final boolean tentative;
    private final String openIssue;

    private ParamDefinition(Builder builder) {
        this.code = builder.code;
        this.group = builder.group;
        this.name = builder.name;
        this.type = builder.type;
        this.unit = builder.unit;
        this.min = builder.min;
        this.max = builder.max;
        this.scale = builder.scale;
        this.options = List.copyOf(builder.options);
        this.listOrder = builder.listOrder;
        this.feature = builder.feature != null ? builder.feature : builder.group.feature();
        this.reviewRequired = builder.reviewRequired != null ? builder.reviewRequired : builder.group.reviewRequired();
        this.announce = builder.announce != null ? builder.announce : builder.group.announce();
        this.effect = builder.effect != null ? builder.effect : builder.group.effect();
        this.loosenWhen = builder.loosenWhen;
        this.rangeSource = builder.rangeSource;
        this.prdRow = builder.prdRow;
        this.prdText = builder.prdText;
        this.tentative = builder.tentative;
        this.openIssue = builder.openIssue;
        if (!CODE.matcher(code).matches() || code.length() > 64) {
            throw new IllegalArgumentException("参数编码的写法是 分组.名字，只用字母和数字：" + code);
        }
        if (name == null || name.isBlank() || prdRow == null || prdText == null) {
            throw new IllegalArgumentException(code + " 要写明名称和它在 PRD 里的出处");
        }
        if (type == ParamValueType.CHOICE && options.isEmpty()) {
            throw new IllegalArgumentException(code + " 是选项类的参数，要给出选项");
        }
        if ((type == ParamValueType.INTEGER || type == ParamValueType.DECIMAL || type == ParamValueType.TIME
                || type == ParamValueType.INT_LIST) && (min == null || max == null)) {
            throw new IllegalArgumentException(code + " 要给出取值范围");
        }
        try {
            this.defaultValue = normalize(builder.defaultValue);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(code + " 的默认值不合自己的定义：" + e.getMessage(), e);
        }
        if (!this.defaultValue.equals(builder.defaultValue)) {
            throw new IllegalArgumentException(code + " 的默认值要写成整理以后的样子：" + this.defaultValue);
        }
    }

    public static Builder integer(String code, ParamGroup group, String name) {
        return new Builder(code, group, name, ParamValueType.INTEGER);
    }

    public static Builder decimal(String code, ParamGroup group, String name, int scale) {
        Builder builder = new Builder(code, group, name, ParamValueType.DECIMAL);
        builder.scale = scale;
        return builder;
    }

    public static Builder choice(String code, ParamGroup group, String name) {
        return new Builder(code, group, name, ParamValueType.CHOICE);
    }

    public static Builder time(String code, ParamGroup group, String name) {
        return new Builder(code, group, name, ParamValueType.TIME);
    }

    public static Builder intList(String code, ParamGroup group, String name, ListOrder order) {
        Builder builder = new Builder(code, group, name, ParamValueType.INT_LIST);
        builder.listOrder = order;
        return builder;
    }

    // ---------------------------------------------------------------- 取值的检查和显示

    /**
     * 按类型和取值范围检查一个取值，返回整理以后的写法（去掉首尾空白、多余的零）。
     *
     * @throws IllegalArgumentException 取值不合要求；异常的说明可以直接给提交的人看
     */
    public String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("取值不能为空");
        }
        String text = raw.strip();
        return switch (type) {
            case INTEGER -> Integer.toString(checkedInt(text));
            case DECIMAL -> normalizeDecimal(text);
            case CHOICE -> normalizeChoice(text);
            case TIME -> normalizeTime(text);
            case INT_LIST -> normalizeList(text);
        };
    }

    private int checkedInt(String text) {
        if (!INTEGER.matcher(text).matches()) {
            throw new IllegalArgumentException("要填整数");
        }
        int value = Integer.parseInt(text);
        if (value < Integer.parseInt(min) || value > Integer.parseInt(max)) {
            throw new IllegalArgumentException("要在 " + min + " 到 " + max + " 之间");
        }
        return value;
    }

    private String normalizeDecimal(String text) {
        if (!text.matches("-?\\d{1,9}(\\.\\d{1," + scale + "})?")) {
            throw new IllegalArgumentException("要填数字，小数最多 " + scale + " 位");
        }
        BigDecimal value = new BigDecimal(text);
        if (value.compareTo(new BigDecimal(min)) < 0 || value.compareTo(new BigDecimal(max)) > 0) {
            throw new IllegalArgumentException("要在 " + min + " 到 " + max + " 之间");
        }
        BigDecimal stripped = value.stripTrailingZeros();
        return (stripped.scale() < 0 ? stripped.setScale(0) : stripped).toPlainString();
    }

    private String normalizeChoice(String text) {
        for (Option option : options) {
            if (option.value().equals(text)) {
                return text;
            }
        }
        throw new IllegalArgumentException("不在可选的范围内");
    }

    private String normalizeTime(String text) {
        if (!TIME.matcher(text).matches()) {
            throw new IllegalArgumentException("要填时点，写成 HH:mm");
        }
        LocalTime value = LocalTime.parse(text);
        if (value.isBefore(LocalTime.parse(min)) || value.isAfter(LocalTime.parse(max))) {
            throw new IllegalArgumentException("要在 " + min + " 到 " + max + " 之间");
        }
        return text;
    }

    private String normalizeList(String text) {
        String[] parts = text.split(",", -1);
        if (parts.length > MAX_LIST_SIZE) {
            throw new IllegalArgumentException("最多 " + MAX_LIST_SIZE + " 项");
        }
        List<String> values = new ArrayList<>();
        Integer previous = null;
        for (String part : parts) {
            int value = checkedInt(part.strip());
            if (previous != null && (listOrder == ListOrder.ASCENDING ? value <= previous : value >= previous)) {
                throw new IllegalArgumentException(listOrder == ListOrder.ASCENDING ? "各项要从小到大，不能重复" : "各项要从大到小，不能重复");
            }
            previous = value;
            values.add(Integer.toString(value));
        }
        return String.join(",", values);
    }

    /** 给人看的写法：数值带单位，选项是选项的文字。取值不合定义时原样返回。 */
    public String label(String value) {
        if (value == null) {
            return "";
        }
        return switch (type) {
            case INTEGER, DECIMAL -> withUnit(value);
            case CHOICE -> options.stream().filter(option -> option.value().equals(value)).map(Option::label)
                    .findFirst().orElse(value);
            case TIME -> value;
            case INT_LIST -> withUnit(value.replace(",", "、"));
        };
    }

    private String withUnit(String text) {
        if (unit == null) {
            return text;
        }
        return "%".equals(unit) ? text + unit : text + " " + unit;
    }

    /** 从 before 改到 after 是放宽还是收紧。两个值都要是整理过的合法取值；没有 before 时按默认值比。 */
    public ChangeDirection direction(String before, String after) {
        if (loosenWhen == LoosenWhen.NONE) {
            return ChangeDirection.ADJUST;
        }
        int order;
        String from = before == null ? defaultValue : before;
        if (type == ParamValueType.INTEGER || type == ParamValueType.DECIMAL) {
            order = new BigDecimal(after).compareTo(new BigDecimal(from));
        } else if (type == ParamValueType.CHOICE) {
            order = Integer.compare(indexOf(after), indexOf(from));
        } else {
            return ChangeDirection.ADJUST;
        }
        if (order == 0) {
            return ChangeDirection.ADJUST;
        }
        boolean higher = order > 0;
        return higher == (loosenWhen == LoosenWhen.HIGHER) ? ChangeDirection.LOOSEN : ChangeDirection.TIGHTEN;
    }

    private int indexOf(String value) {
        for (int i = 0; i < options.size(); i++) {
            if (options.get(i).value().equals(value)) {
                return i;
            }
        }
        throw new IllegalArgumentException("不在可选的范围内");
    }

    // ---------------------------------------------------------------- 把取值读成具体的类型

    public int asInt(String value) {
        require(ParamValueType.INTEGER);
        return Integer.parseInt(normalize(value));
    }

    public BigDecimal asDecimal(String value) {
        if (type != ParamValueType.INTEGER && type != ParamValueType.DECIMAL) {
            throw new IllegalStateException(code + " 不是数值类的参数");
        }
        return new BigDecimal(normalize(value));
    }

    public LocalTime asTime(String value) {
        require(ParamValueType.TIME);
        try {
            return LocalTime.parse(normalize(value));
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("要填时点，写成 HH:mm", e);
        }
    }

    public List<Integer> asIntList(String value) {
        require(ParamValueType.INT_LIST);
        List<Integer> values = new ArrayList<>();
        for (String part : normalize(value).split(",")) {
            values.add(Integer.valueOf(part));
        }
        return List.copyOf(values);
    }

    /** 选项类参数的取值（选项的编码）。 */
    public String asChoice(String value) {
        require(ParamValueType.CHOICE);
        return normalize(value);
    }

    private void require(ParamValueType expected) {
        if (type != expected) {
            throw new IllegalStateException(code + " 的类型是 " + type + "，不是 " + expected);
        }
    }

    // ---------------------------------------------------------------- 各项

    public String code() {
        return code;
    }

    public ParamGroup group() {
        return group;
    }

    public String name() {
        return name;
    }

    public ParamValueType type() {
        return type;
    }

    public String defaultValue() {
        return defaultValue;
    }

    /** 单位；没有单位时为 null。 */
    public String unit() {
        return unit;
    }

    /** 取值范围的下限（含）；选项类为 null。INT_LIST 是每一项的范围。 */
    public String min() {
        return min;
    }

    public String max() {
        return max;
    }

    public List<Option> options() {
        return options;
    }

    /** 归权限矩阵里的哪一项功能管：有这项功能“可操作”的人能提交、能复核，“只读”的人能看。 */
    public Feature feature() {
        return feature;
    }

    public boolean reviewRequired() {
        return reviewRequired;
    }

    /** 修改是否要在生效前公告并通知全部下游。 */
    public boolean announce() {
        return announce;
    }

    public ParamEffect effect() {
        return effect;
    }

    public LoosenWhen loosenWhen() {
        return loosenWhen;
    }

    public RangeSource rangeSource() {
        return rangeSource;
    }

    /** PRD 08 第 7 节里这一行第一格的原文。 */
    public String prdRow() {
        return prdRow;
    }

    /** PRD 那一行里说默认值的那段原文。 */
    public String prdText() {
        return prdText;
    }

    /** 默认值是不是业务方还没有确认的暂定值（PRD 标了〔待确认〕或“示例”）。 */
    public boolean tentative() {
        return tentative;
    }

    /** 对应的待确认事项编号，例如 D-09；没有时为 null。 */
    public String openIssue() {
        return openIssue;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ParamDefinition that && code.equals(that.code);
    }

    @Override
    public int hashCode() {
        return Objects.hash(code);
    }

    @Override
    public String toString() {
        return code;
    }

    public static final class Builder {

        private final String code;
        private final ParamGroup group;
        private final String name;
        private final ParamValueType type;
        private String defaultValue;
        private String unit;
        private String min;
        private String max;
        private int scale;
        private final List<Option> options = new ArrayList<>();
        private ListOrder listOrder = ListOrder.ASCENDING;
        private Feature feature;
        private Boolean reviewRequired;
        private Boolean announce;
        private ParamEffect effect;
        private LoosenWhen loosenWhen = LoosenWhen.NONE;
        private RangeSource rangeSource = RangeSource.DEV;
        private String prdRow;
        private String prdText;
        private boolean tentative;
        private String openIssue;

        private Builder(String code, ParamGroup group, String name, ParamValueType type) {
            this.code = Objects.requireNonNull(code);
            this.group = Objects.requireNonNull(group);
            this.name = name;
            this.type = type;
        }

        public Builder defaultValue(String value) {
            this.defaultValue = value;
            return this;
        }

        public Builder defaultValue(int value) {
            return defaultValue(Integer.toString(value));
        }

        public Builder unit(String unit) {
            this.unit = unit;
            return this;
        }

        public Builder range(String min, String max, RangeSource source) {
            this.min = min;
            this.max = max;
            this.rangeSource = source;
            return this;
        }

        public Builder range(int min, int max, RangeSource source) {
            return range(Integer.toString(min), Integer.toString(max), source);
        }

        public Builder option(String value, String label) {
            this.options.add(new Option(value, label));
            return this;
        }

        public Builder feature(Feature feature) {
            this.feature = feature;
            return this;
        }

        public Builder reviewRequired(boolean required) {
            this.reviewRequired = required;
            return this;
        }

        public Builder announce(boolean announce) {
            this.announce = announce;
            return this;
        }

        public Builder effect(ParamEffect effect) {
            this.effect = effect;
            return this;
        }

        public Builder loosenWhen(LoosenWhen loosenWhen) {
            this.loosenWhen = loosenWhen;
            return this;
        }

        /** 在 PRD 08 第 7 节里是哪一行（第一格的原文），那一行里说默认值的是哪段原文。 */
        public Builder prd(String row, String text) {
            this.prdRow = row;
            this.prdText = text;
            return this;
        }

        /** 默认值是暂定的；issue 是待确认事项的编号，只是“示例”没有编号时传 null。 */
        public Builder tentative(String issue) {
            this.tentative = true;
            this.openIssue = issue;
            return this;
        }

        public ParamDefinition build() {
            return new ParamDefinition(this);
        }
    }
}
