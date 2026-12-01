package com.sdp.access.rule;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sdp.common.error.BizException;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 一份规则的条件集合：校验、整理成固定的写法、存成 JSON、算内容指纹、写成自然语言、比出两份之间的增减。
 *
 * <p>规则（DN-21、DN-22、DN-113，原型 downstream/upload-rules.html 的“添加条件”弹窗）：
 * <ul>
 *   <li>一个条件是“只上传”或“排除”加一个维度、一种运算、一组取值；业务日期起点只能是“只上传”；</li>
 *   <li>库存规则没有流向地、客户类型、单笔吨位、单笔数量这些只属于销售单据的条件；</li>
 *   <li>同一种条件类型、同一个维度、同一种运算只能有一条〔自行决定：两条“只上传 大类 属于”取交集没有人会这么配，
 *       多半是配错了；要多选就在一条里多选取值〕；</li>
 *   <li>没有条件就是全量上传；</li>
 *   <li>区间是下限含、上限不含（原型：“按原始值判断（左闭右开），与平台的分段无关”）。</li>
 * </ul>
 * 取值在主数据里有没有不在这里核对，由 {@link UploadRuleValueLookup} 核对。
 */
public final class UploadRuleConditions {

    /** 一份规则最多多少个条件。 */
    public static final int MAX_CONDITIONS = 50;

    /** 一个条件最多多少个取值。 */
    public static final int MAX_VALUES = 200;

    /** 一个取值、一个名称最多多少个字。 */
    public static final int MAX_VALUE_LENGTH = 64;

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final BigDecimal MAX_NUMBER = new BigDecimal("1000000000");

    private static final int MAX_SCALE = 3;

    private static final Map<String, String> TEMPLATE_LABELS = Map.of("CONSTRUCTION", "建材", "PLATE", "板材", "PIPE",
            "管材", "SECTION", "型材");

    private static final Map<String, String> MEASURE_LABELS = Map.of(UploadRuleDim.MEASURE_TONNAGE, "吨位（钢材）",
            UploadRuleDim.MEASURE_QUANTITY, "数量（非钢材）");

    private UploadRuleConditions() {
    }

    /**
     * 两份规则之间的增减。
     *
     * @param added   新的一份里多出来的条件
     * @param removed 新的一份里没有了的条件
     */
    public record Diff(List<UploadRuleCondition> added, List<UploadRuleCondition> removed) {

        public boolean isEmpty() {
            return added.isEmpty() && removed.isEmpty();
        }
    }

    /**
     * 校验并整理：去掉取值两头的空白和重复的取值，一组编码按编码排好，数字写成不带多余零的样子，“只上传”的排在“排除”的前面（各自保持原来的先后）。
     * 有不对的地方报 3969，提示里写明哪一条哪里不对。
     */
    public static List<UploadRuleCondition> normalize(UploadRuleDataType dataType, List<UploadRuleCondition> raw) {
        if (dataType == null || raw == null) {
            throw new BizException(UploadRuleErrorCode.UPLOAD_RULE_REQUEST_INVALID);
        }
        if (raw.size() > MAX_CONDITIONS) {
            throw invalid("一份规则最多 " + MAX_CONDITIONS + " 个条件");
        }
        List<UploadRuleCondition> includes = new ArrayList<>();
        List<UploadRuleCondition> excludes = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (UploadRuleCondition each : raw) {
            if (each == null) {
                throw invalid("条件不能为空");
            }
            UploadRuleDim dim = each.dim();
            if (!dim.availableFor(dataType)) {
                throw invalid(dataType.label() + "规则不能用“" + dim.label() + "”这个条件");
            }
            if (!dim.modes().contains(each.mode())) {
                throw invalid("“" + dim.label() + "”不能用作“" + each.mode().label() + "”条件");
            }
            if (!dim.ops().contains(each.op())) {
                throw invalid("“" + dim.label() + "”不支持这种运算");
            }
            if (!seen.add(each.mode() + "/" + dim + "/" + each.op())) {
                throw invalid("同一种条件类型下，“" + dim.label() + "”的同一种运算只能有一条");
            }
            UploadRuleCondition normalized = normalizeValues(each);
            (normalized.mode() == UploadRuleMode.INCLUDE ? includes : excludes).add(normalized);
        }
        List<UploadRuleCondition> all = new ArrayList<>(includes);
        all.addAll(excludes);
        return List.copyOf(all);
    }

    private static UploadRuleCondition normalizeValues(UploadRuleCondition each) {
        UploadRuleDim dim = each.dim();
        if (!each.labels().isEmpty() && each.labels().size() != each.values().size()) {
            throw invalid("“" + dim.label() + "”的名称和取值的个数对不上");
        }
        return switch (dim.kind()) {
            case VALUES, REGIONS -> normalizeCodes(each);
            case DATE -> {
                String value = single(each);
                try {
                    yield new UploadRuleCondition(each.mode(), dim, each.op(), List.of(LocalDate.parse(value).toString()));
                } catch (DateTimeParseException e) {
                    throw invalid("“" + dim.label() + "”要填一个日期");
                }
            }
            case THRESHOLD -> {
                BigDecimal number = number(dim, single(each));
                if (number.signum() <= 0) {
                    throw invalid("“" + dim.label() + "”要大于零");
                }
                yield new UploadRuleCondition(each.mode(), dim, each.op(), List.of(plain(number)));
            }
            case RANGE -> {
                if (each.values().size() != 2) {
                    throw invalid("“" + dim.label() + "”要填下限和上限两个数");
                }
                BigDecimal lower = number(dim, each.values().get(0));
                BigDecimal upper = number(dim, each.values().get(1));
                if (lower.signum() < 0 || lower.compareTo(upper) >= 0) {
                    throw invalid("“" + dim.label() + "”的下限不能小于零，上限要大于下限");
                }
                yield new UploadRuleCondition(each.mode(), dim, each.op(), List.of(plain(lower), plain(upper)));
            }
        };
    }

    private static UploadRuleCondition normalizeCodes(UploadRuleCondition each) {
        UploadRuleDim dim = each.dim();
        if (each.values().isEmpty()) {
            throw invalid("“" + dim.label() + "”至少选一个取值");
        }
        if (each.values().size() > MAX_VALUES) {
            throw invalid("“" + dim.label() + "”最多 " + MAX_VALUES + " 个取值");
        }
        Map<String, String> labelOf = new LinkedHashMap<>();
        for (int i = 0; i < each.values().size(); i++) {
            String value = each.values().get(i) == null ? "" : each.values().get(i).strip();
            if (value.isEmpty() || value.length() > MAX_VALUE_LENGTH) {
                throw invalid("“" + dim.label() + "”的取值不能为空，也不能超过 " + MAX_VALUE_LENGTH + " 个字");
            }
            if (dim.kind() == UploadRuleDim.Kind.REGIONS && !value.matches("[0-9]{6}")) {
                throw invalid("“" + dim.label() + "”的取值要是 6 位行政区划代码");
            }
            if (dim == UploadRuleDim.CUSTOMER_TYPE && !UploadRuleDim.CUSTOMER_TYPES.contains(value)) {
                throw invalid("“" + dim.label() + "”只能是终端、贸易商");
            }
            if (dim == UploadRuleDim.MEASURE_TYPE && !MEASURE_LABELS.containsKey(value)) {
                throw invalid("“" + dim.label() + "”只能是吨位（钢材）、数量（非钢材）");
            }
            String label = each.labels().isEmpty() || each.labels().get(i) == null ? ""
                    : each.labels().get(i).strip();
            if (label.length() > MAX_VALUE_LENGTH) {
                throw invalid("“" + dim.label() + "”的名称不能超过 " + MAX_VALUE_LENGTH + " 个字");
            }
            labelOf.putIfAbsent(value, label);
        }
        // 取值按编码排好：选的先后不一样、内容一样的两份规则算同一份
        List<String> values = labelOf.keySet().stream().sorted().toList();
        boolean named = labelOf.values().stream().anyMatch(label -> !label.isEmpty());
        List<String> labels = named
                ? values.stream().map(value -> labelOf.get(value).isEmpty() ? value : labelOf.get(value)).toList()
                : List.of();
        return new UploadRuleCondition(each.mode(), dim, each.op(), values, labels);
    }

    private static String single(UploadRuleCondition each) {
        if (each.values().size() != 1 || each.values().get(0) == null || each.values().get(0).isBlank()) {
            throw invalid("“" + each.dim().label() + "”要填一个取值");
        }
        return each.values().get(0).strip();
    }

    private static BigDecimal number(UploadRuleDim dim, String text) {
        try {
            BigDecimal number = new BigDecimal(text == null ? "" : text.strip());
            if (number.stripTrailingZeros().scale() > MAX_SCALE || number.abs().compareTo(MAX_NUMBER) > 0) {
                throw invalid("“" + dim.label() + "”的数最多 " + MAX_SCALE + " 位小数，而且不能太大");
            }
            return number;
        } catch (NumberFormatException e) {
            throw invalid("“" + dim.label() + "”要填数字");
        }
    }

    private static String plain(BigDecimal number) {
        BigDecimal stripped = number.stripTrailingZeros();
        return (stripped.scale() < 0 ? stripped.setScale(0) : stripped).toPlainString();
    }

    private static BizException invalid(String detail) {
        return new BizException(UploadRuleErrorCode.UPLOAD_RULE_CONDITION_INVALID, "上传条件不对：" + detail);
    }

    /** 存进库里的写法：一个 JSON 数组，一个条件一个对象。 */
    public static String toJson(List<UploadRuleCondition> conditions) {
        ArrayNode array = JSON.createArrayNode();
        for (UploadRuleCondition each : conditions) {
            ObjectNode node = array.addObject();
            node.put("mode", each.mode().name());
            node.put("dim", each.dim().name());
            node.put("op", each.op().name());
            ArrayNode values = node.putArray("values");
            each.values().forEach(values::add);
            if (!each.labels().isEmpty()) {
                ArrayNode labels = node.putArray("labels");
                each.labels().forEach(labels::add);
            }
        }
        return array.toString();
    }

    /** 把库里的写法读回来。库里的内容是 {@link #toJson} 写的，读不懂说明数据坏了。 */
    public static List<UploadRuleCondition> fromJson(String json) {
        try {
            List<UploadRuleCondition> conditions = new ArrayList<>();
            for (JsonNode node : JSON.readTree(json)) {
                List<String> values = new ArrayList<>();
                node.get("values").forEach(value -> values.add(value.asText()));
                List<String> labels = new ArrayList<>();
                if (node.has("labels")) {
                    node.get("labels").forEach(label -> labels.add(label.asText()));
                }
                conditions.add(new UploadRuleCondition(UploadRuleMode.valueOf(node.get("mode").asText()),
                        UploadRuleDim.valueOf(node.get("dim").asText()), UploadRuleOp.valueOf(node.get("op").asText()),
                        values, labels));
            }
            return List.copyOf(conditions);
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("库里的上传条件读不出来", e);
        }
    }

    /**
     * 内容指纹：只看判定用得到的东西（条件类型、维度、运算、取值），名称不算。
     * 用来认“试算过的是不是现在这一份”（DN-24：保存前必须试算）。
     */
    public static String digest(List<UploadRuleCondition> conditions) {
        StringBuilder text = new StringBuilder();
        for (UploadRuleCondition each : conditions) {
            text.append(each.mode()).append('|').append(each.dim()).append('|').append(each.op());
            each.values().forEach(value -> text.append('|').append(value.length()).append(':').append(value));
            text.append('\n');
        }
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(text.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 新的一份相对旧的一份多了哪些条件、少了哪些条件。 */
    public static Diff diff(List<UploadRuleCondition> before, List<UploadRuleCondition> after) {
        List<UploadRuleCondition> added = after.stream()
                .filter(each -> before.stream().noneMatch(each::sameAs)).toList();
        List<UploadRuleCondition> removed = before.stream()
                .filter(each -> after.stream().noneMatch(each::sameAs)).toList();
        return new Diff(added, removed);
    }

    /**
     * 一个条件的自然语言写法（US-D11 第 4 条），不带前面的“只上传”“排除”，例如“大类 属于 建筑钢材、热轧板卷”
     * “厚度 介于 2–6 mm（只对板材生效）”。写法照原型的条件列表。
     */
    public static String describe(UploadRuleCondition each) {
        UploadRuleDim dim = each.dim();
        List<String> shown = each.labels().isEmpty() ? each.values() : each.labels();
        return switch (dim.kind()) {
            case VALUES, REGIONS -> {
                List<String> names = dim == UploadRuleDim.MEASURE_TYPE
                        ? each.values().stream().map(MEASURE_LABELS::get).toList() : shown;
                String verb = each.mode() == UploadRuleMode.EXCLUDE && names.size() == 1 ? "为" : "属于";
                yield dim.label() + " " + verb + " " + String.join("、", names);
            }
            case DATE -> dim.label() + " 不早于 " + each.values().get(0);
            case THRESHOLD -> dim.label() + (each.op() == UploadRuleOp.GT ? " 大于 " : " 小于 ") + each.values().get(0)
                    + (dim == UploadRuleDim.LINE_QUANTITY ? "（按品名的数量单位，只对非钢材生效）" : " " + dim.unit());
            case RANGE -> dim.label() + " 介于 " + each.values().get(0) + "–" + each.values().get(1) + " " + dim.unit()
                    + "（只对" + TEMPLATE_LABELS.get(dim.template()) + "生效）";
        };
    }

    /**
     * 取值固定的维度（客户类型、计量类型）的全部可选值：取值到名称，按页面上的先后。别的维度是空的。
     */
    public static Map<String, String> fixedOptions(UploadRuleDim dim) {
        Map<String, String> options = new LinkedHashMap<>();
        if (dim == UploadRuleDim.CUSTOMER_TYPE) {
            UploadRuleDim.CUSTOMER_TYPES.forEach(value -> options.put(value, value));
        } else if (dim == UploadRuleDim.MEASURE_TYPE) {
            options.put(UploadRuleDim.MEASURE_TONNAGE, MEASURE_LABELS.get(UploadRuleDim.MEASURE_TONNAGE));
            options.put(UploadRuleDim.MEASURE_QUANTITY, MEASURE_LABELS.get(UploadRuleDim.MEASURE_QUANTITY));
        }
        return options;
    }

    /** 带上“只上传”“排除”的整句，例如“只上传 大类 属于 建筑钢材”。 */
    public static String sentence(UploadRuleCondition each) {
        return each.mode().label() + " " + describe(each);
    }

    /**
     * 一份规则的自然语言写法，例如“只上传：大类 属于 建筑钢材，且仓库 属于 WH01；排除：品牌 为 北辰”。没有条件是“全量上传”。
     */
    public static String describeAll(List<UploadRuleCondition> conditions) {
        if (conditions.isEmpty()) {
            return "全量上传";
        }
        List<String> includes = conditions.stream().filter(each -> each.mode() == UploadRuleMode.INCLUDE)
                .map(UploadRuleConditions::describe).toList();
        List<String> excludes = conditions.stream().filter(each -> each.mode() == UploadRuleMode.EXCLUDE)
                .map(UploadRuleConditions::describe).toList();
        List<String> parts = new ArrayList<>();
        if (!includes.isEmpty()) {
            parts.add("只上传：" + String.join("，且", includes));
        }
        if (!excludes.isEmpty()) {
            parts.add("排除：" + String.join("，或", excludes));
        }
        return String.join("；", parts);
    }

    /** 变更摘要里“改了什么”的那一段，例如“新增排除“单笔吨位 大于 500 吨”；移除只上传“仓库 属于 WH04””。没有增减时为空串。 */
    public static String describeDiff(Diff diff) {
        List<String> parts = new ArrayList<>();
        diff.added().forEach(each -> parts.add("新增" + each.mode().label() + "“" + describe(each) + "”"));
        diff.removed().forEach(each -> parts.add("移除" + each.mode().label() + "“" + describe(each) + "”"));
        return String.join("；", parts);
    }
}
