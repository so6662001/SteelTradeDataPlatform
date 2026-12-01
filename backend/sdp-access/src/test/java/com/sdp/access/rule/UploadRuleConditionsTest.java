package com.sdp.access.rule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class UploadRuleConditionsTest {

    private static UploadRuleCondition include(UploadRuleDim dim, UploadRuleOp op, String... values) {
        return new UploadRuleCondition(UploadRuleMode.INCLUDE, dim, op, List.of(values));
    }

    private static UploadRuleCondition exclude(UploadRuleDim dim, UploadRuleOp op, String... values) {
        return new UploadRuleCondition(UploadRuleMode.EXCLUDE, dim, op, List.of(values));
    }

    private static void assertInvalid(UploadRuleDataType dataType, List<UploadRuleCondition> raw, String part) {
        assertThatThrownBy(() -> UploadRuleConditions.normalize(dataType, raw))
                .isInstanceOfSatisfying(BizException.class, e -> {
                    assertThat(e.errorCode()).isEqualTo(UploadRuleErrorCode.UPLOAD_RULE_CONDITION_INVALID);
                    assertThat(e.getMessage()).startsWith("上传条件不对：").contains(part);
                });
    }

    @Test
    void 维度正好十八个_接口里的写法不重复_原型示例里的五个写法没有变() {
        assertThat(UploadRuleDim.values()).hasSize(18);
        assertThat(java.util.Arrays.stream(UploadRuleDim.values()).map(UploadRuleDim::apiName).distinct())
                .hasSize(18);
        assertThat(UploadRuleDim.CATEGORY.apiName()).isEqualTo("category");
        assertThat(UploadRuleDim.WAREHOUSE.apiName()).isEqualTo("warehouse");
        assertThat(UploadRuleDim.BIZ_DATE_FROM.apiName()).isEqualTo("bizDate");
        assertThat(UploadRuleDim.MILL.apiName()).isEqualTo("mill");
        assertThat(UploadRuleDim.LINE_WEIGHT.apiName()).isEqualTo("lineWeight");
        assertThat(UploadRuleDim.ofApiName("wallThickness")).contains(UploadRuleDim.WALL_THICKNESS);
        assertThat(UploadRuleDim.ofApiName("WALL_THICKNESS")).isEmpty();
    }

    @Test
    void 库存规则没有流向地_客户类型_单笔吨位_单笔数量_别的维度两种数据类型都有() {
        for (UploadRuleDim dim : UploadRuleDim.values()) {
            boolean salesOnly = List.of(UploadRuleDim.DEST_REGION, UploadRuleDim.CUSTOMER_TYPE,
                    UploadRuleDim.LINE_WEIGHT, UploadRuleDim.LINE_QUANTITY).contains(dim);
            assertThat(dim.availableFor(UploadRuleDataType.SALES)).as(dim.name()).isTrue();
            assertThat(dim.availableFor(UploadRuleDataType.INVENTORY)).as(dim.name()).isEqualTo(!salesOnly);
        }
        assertInvalid(UploadRuleDataType.INVENTORY, List.of(exclude(UploadRuleDim.LINE_WEIGHT, UploadRuleOp.GT, "500")),
                "库存规则不能用“单笔吨位”");
    }

    @Test
    void 只在ERP端执行的只有单笔吨位和单笔数量_只和钢材有关的是规格条件和单笔吨位() {
        for (UploadRuleDim dim : UploadRuleDim.values()) {
            assertThat(dim.erpOnlyInDailySummary()).as(dim.name())
                    .isEqualTo(dim == UploadRuleDim.LINE_WEIGHT || dim == UploadRuleDim.LINE_QUANTITY);
            assertThat(dim.steelOnly()).as(dim.name())
                    .isEqualTo(dim.kind() == UploadRuleDim.Kind.RANGE || dim == UploadRuleDim.LINE_WEIGHT);
        }
        assertThat(UploadRuleDim.THICKNESS.template()).isEqualTo("PLATE");
        assertThat(UploadRuleDim.WIDTH.template()).isEqualTo("PLATE");
        assertThat(UploadRuleDim.DIAMETER.template()).isEqualTo("CONSTRUCTION");
        assertThat(UploadRuleDim.WALL_THICKNESS.template()).isEqualTo("PIPE");
        assertThat(UploadRuleDim.NEG_TOLERANCE_PCT.template()).isEqualTo("SECTION");
        assertThat(UploadRuleDim.NEG_TOLERANCE_PCT.secondDim()).isEqualTo("NEG_BAND");
        assertThat(UploadRuleDim.UNIT_WEIGHT_KG.secondDim()).isEqualTo("KG_BAND");
        assertThat(UploadRuleDim.CATEGORY.template()).isNull();
    }

    @Test
    void 整理_只上传的排在排除的前面_取值去空白去重按编码排好_数字去掉多余的零() {
        List<UploadRuleCondition> normalized = UploadRuleConditions.normalize(UploadRuleDataType.SALES, List.of(
                exclude(UploadRuleDim.LINE_WEIGHT, UploadRuleOp.GT, " 500.00 "),
                include(UploadRuleDim.WAREHOUSE, UploadRuleOp.IN, " WH02", "WH01", "WH02 "),
                exclude(UploadRuleDim.THICKNESS, UploadRuleOp.BETWEEN, "2.0", "6"),
                include(UploadRuleDim.BIZ_DATE_FROM, UploadRuleOp.GTE, "2026-01-01")));

        assertThat(normalized).containsExactly(
                include(UploadRuleDim.WAREHOUSE, UploadRuleOp.IN, "WH01", "WH02"),
                include(UploadRuleDim.BIZ_DATE_FROM, UploadRuleOp.GTE, "2026-01-01"),
                exclude(UploadRuleDim.LINE_WEIGHT, UploadRuleOp.GT, "500"),
                exclude(UploadRuleDim.THICKNESS, UploadRuleOp.BETWEEN, "2", "6"));
    }

    @Test
    void 整理_名称跟着取值走_有的取值没给名称就用取值本身() {
        UploadRuleCondition raw = new UploadRuleCondition(UploadRuleMode.INCLUDE, UploadRuleDim.CATEGORY,
                UploadRuleOp.IN, List.of("HRC", "CONSTRUCTION", "HRC"), List.of("热轧板卷", "", "重复的名称"));

        UploadRuleCondition normalized = UploadRuleConditions.normalize(UploadRuleDataType.SALES, List.of(raw)).get(0);

        assertThat(normalized.values()).containsExactly("CONSTRUCTION", "HRC");
        assertThat(normalized.labels()).containsExactly("CONSTRUCTION", "热轧板卷");
    }

    @Test
    void 没有条件是全量上传_整理以后还是空的() {
        assertThat(UploadRuleConditions.normalize(UploadRuleDataType.INVENTORY, List.of())).isEmpty();
        assertThat(UploadRuleConditions.describeAll(List.of())).isEqualTo("全量上传");
    }

    @Test
    void 不对的条件报3969_提示里写明哪里不对() {
        UploadRuleDataType sales = UploadRuleDataType.SALES;
        assertInvalid(sales, List.of(exclude(UploadRuleDim.BIZ_DATE_FROM, UploadRuleOp.GTE, "2026-01-01")),
                "“业务日期”不能用作“排除”条件");
        assertInvalid(sales, List.of(include(UploadRuleDim.CATEGORY, UploadRuleOp.GT, "HRC")), "“大类”不支持这种运算");
        assertInvalid(sales, List.of(include(UploadRuleDim.CATEGORY, UploadRuleOp.IN)), "“大类”至少选一个取值");
        assertInvalid(sales, List.of(include(UploadRuleDim.CATEGORY, UploadRuleOp.IN, " ")), "取值不能为空");
        assertInvalid(sales, List.of(include(UploadRuleDim.CATEGORY, UploadRuleOp.IN, "长".repeat(65))), "不能超过 64 个字");
        assertInvalid(sales, List.of(include(UploadRuleDim.WAREHOUSE_REGION, UploadRuleOp.IN, "3100")),
                "6 位行政区划代码");
        assertInvalid(sales, List.of(include(UploadRuleDim.CUSTOMER_TYPE, UploadRuleOp.IN, "个人")), "只能是终端、贸易商");
        assertInvalid(sales, List.of(include(UploadRuleDim.MEASURE_TYPE, UploadRuleOp.IN, "吨位")), "“计量类型”只能是");
        assertInvalid(sales, List.of(include(UploadRuleDim.BIZ_DATE_FROM, UploadRuleOp.GTE, "2026-13-01")), "要填一个日期");
        assertInvalid(sales, List.of(include(UploadRuleDim.BIZ_DATE_FROM, UploadRuleOp.GTE, "2026-01-01", "2026-02-01")),
                "要填一个取值");
        assertInvalid(sales, List.of(exclude(UploadRuleDim.LINE_WEIGHT, UploadRuleOp.GT, "0")), "“单笔吨位”要大于零");
        assertInvalid(sales, List.of(exclude(UploadRuleDim.LINE_WEIGHT, UploadRuleOp.GT, "五百")), "要填数字");
        assertInvalid(sales, List.of(exclude(UploadRuleDim.LINE_WEIGHT, UploadRuleOp.GT, "1.2345")), "位小数");
        assertInvalid(sales, List.of(exclude(UploadRuleDim.THICKNESS, UploadRuleOp.BETWEEN, "6")), "下限和上限两个数");
        assertInvalid(sales, List.of(exclude(UploadRuleDim.THICKNESS, UploadRuleOp.BETWEEN, "6", "6")), "上限要大于下限");
        assertInvalid(sales, List.of(exclude(UploadRuleDim.THICKNESS, UploadRuleOp.BETWEEN, "-1", "6")), "下限不能小于零");
        assertInvalid(sales, List.of(include(UploadRuleDim.WAREHOUSE, UploadRuleOp.IN, "WH01"),
                include(UploadRuleDim.WAREHOUSE, UploadRuleOp.IN, "WH02")), "“仓库”的同一种运算只能有一条");
        assertInvalid(sales, List.of(new UploadRuleCondition(UploadRuleMode.INCLUDE, UploadRuleDim.CATEGORY,
                UploadRuleOp.IN, List.of("HRC", "CRC"), List.of("热轧板卷"))), "名称和取值的个数对不上");
    }

    @Test
    void 条件个数和取值个数有上限_正好到上限的可以() {
        List<UploadRuleCondition> tooMany = new ArrayList<>();
        IntStream.rangeClosed(1, UploadRuleConditions.MAX_CONDITIONS + 1)
                .forEach(i -> tooMany.add(include(UploadRuleDim.WAREHOUSE, UploadRuleOp.IN, "WH" + i)));
        assertInvalid(UploadRuleDataType.SALES, tooMany, "最多 50 个条件");

        String[] values = IntStream.rangeClosed(1, UploadRuleConditions.MAX_VALUES).mapToObj(i -> "WH" + i)
                .toArray(String[]::new);
        assertThat(UploadRuleConditions.normalize(UploadRuleDataType.SALES,
                List.of(include(UploadRuleDim.WAREHOUSE, UploadRuleOp.IN, values))).get(0).values()).hasSize(200);
        String[] over = IntStream.rangeClosed(1, UploadRuleConditions.MAX_VALUES + 1).mapToObj(i -> "WH" + i)
                .toArray(String[]::new);
        assertInvalid(UploadRuleDataType.SALES, List.of(include(UploadRuleDim.WAREHOUSE, UploadRuleOp.IN, over)),
                "最多 200 个取值");
    }

    @Test
    void 同一个维度可以既有只上传又有排除_大于和小于可以各有一条() {
        List<UploadRuleCondition> normalized = UploadRuleConditions.normalize(UploadRuleDataType.SALES, List.of(
                include(UploadRuleDim.MILL, UploadRuleOp.IN, "11"), exclude(UploadRuleDim.MILL, UploadRuleOp.IN, "12"),
                exclude(UploadRuleDim.LINE_WEIGHT, UploadRuleOp.GT, "500"),
                exclude(UploadRuleDim.LINE_WEIGHT, UploadRuleOp.LT, "0.5")));

        assertThat(normalized).hasSize(4);
    }

    @Test
    void 存进库里再读回来_内容和名称都不变() {
        List<UploadRuleCondition> conditions = List.of(
                new UploadRuleCondition(UploadRuleMode.INCLUDE, UploadRuleDim.CATEGORY, UploadRuleOp.IN,
                        List.of("CONSTRUCTION", "HRC"), List.of("建筑钢材", "热轧板卷")),
                exclude(UploadRuleDim.THICKNESS, UploadRuleOp.BETWEEN, "2", "6"),
                exclude(UploadRuleDim.WAREHOUSE, UploadRuleOp.IN, "引号\"和\\斜杠"));

        List<UploadRuleCondition> back = UploadRuleConditions.fromJson(UploadRuleConditions.toJson(conditions));

        assertThat(back).isEqualTo(conditions);
        assertThat(UploadRuleConditions.fromJson("[]")).isEmpty();
        assertThatThrownBy(() -> UploadRuleConditions.fromJson("不是 JSON")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 内容指纹_名称不算_取值变了运算变了条件类型变了都不一样() {
        UploadRuleCondition base = include(UploadRuleDim.CATEGORY, UploadRuleOp.IN, "HRC");
        String digest = UploadRuleConditions.digest(List.of(base));

        assertThat(digest).hasSize(64).matches("[0-9a-f]+");
        assertThat(UploadRuleConditions.digest(List.of(new UploadRuleCondition(UploadRuleMode.INCLUDE,
                UploadRuleDim.CATEGORY, UploadRuleOp.IN, List.of("HRC"), List.of("热轧板卷"))))).isEqualTo(digest);
        assertThat(UploadRuleConditions.digest(List.of(include(UploadRuleDim.CATEGORY, UploadRuleOp.IN, "CRC"))))
                .isNotEqualTo(digest);
        assertThat(UploadRuleConditions.digest(List.of(exclude(UploadRuleDim.CATEGORY, UploadRuleOp.IN, "HRC"))))
                .isNotEqualTo(digest);
        assertThat(UploadRuleConditions.digest(List.of(include(UploadRuleDim.PRODUCT, UploadRuleOp.IN, "HRC"))))
                .isNotEqualTo(digest);
        assertThat(UploadRuleConditions.digest(List.of())).isNotEqualTo(digest);
        // 两个取值和一个带分隔符的取值不能算成一样
        assertThat(UploadRuleConditions.digest(List.of(include(UploadRuleDim.WAREHOUSE, UploadRuleOp.IN, "A", "B"))))
                .isNotEqualTo(UploadRuleConditions.digest(
                        List.of(include(UploadRuleDim.WAREHOUSE, UploadRuleOp.IN, "A|1:B"))));
        assertThat(UploadRuleConditions.digest(List.of(exclude(UploadRuleDim.LINE_WEIGHT, UploadRuleOp.GT, "5"))))
                .isNotEqualTo(UploadRuleConditions.digest(
                        List.of(exclude(UploadRuleDim.LINE_WEIGHT, UploadRuleOp.LT, "5"))));
    }

    @Test
    void 增减_多了哪些少了哪些_名称不一样不算改了() {
        UploadRuleCondition category = include(UploadRuleDim.CATEGORY, UploadRuleOp.IN, "HRC");
        UploadRuleCondition warehouse = include(UploadRuleDim.WAREHOUSE, UploadRuleOp.IN, "WH04");
        UploadRuleCondition weight = exclude(UploadRuleDim.LINE_WEIGHT, UploadRuleOp.GT, "500");
        UploadRuleCondition renamed = new UploadRuleCondition(UploadRuleMode.INCLUDE, UploadRuleDim.CATEGORY,
                UploadRuleOp.IN, List.of("HRC"), List.of("热轧板卷"));

        UploadRuleConditions.Diff diff = UploadRuleConditions.diff(List.of(category, warehouse),
                List.of(renamed, weight));

        assertThat(diff.added()).containsExactly(weight);
        assertThat(diff.removed()).containsExactly(warehouse);
        assertThat(diff.isEmpty()).isFalse();
        assertThat(UploadRuleConditions.describeDiff(diff))
                .isEqualTo("新增排除“单笔吨位 大于 500 吨”；移除只上传“仓库 属于 WH04”");
        assertThat(UploadRuleConditions.diff(List.of(category, warehouse), List.of(warehouse, renamed)).isEmpty())
                .isTrue();
    }

    @Test
    void 自然语言的写法照原型的条件列表() {
        UploadRuleCondition category = new UploadRuleCondition(UploadRuleMode.INCLUDE, UploadRuleDim.CATEGORY,
                UploadRuleOp.IN, List.of("CONSTRUCTION", "HRC"), List.of("建筑钢材", "热轧板卷"));
        UploadRuleCondition mill = new UploadRuleCondition(UploadRuleMode.EXCLUDE, UploadRuleDim.MILL,
                UploadRuleOp.IN, List.of("12"), List.of("北辰"));

        assertThat(UploadRuleConditions.describe(category)).isEqualTo("大类 属于 建筑钢材、热轧板卷");
        assertThat(UploadRuleConditions.sentence(category)).isEqualTo("只上传 大类 属于 建筑钢材、热轧板卷");
        assertThat(UploadRuleConditions.sentence(mill)).isEqualTo("排除 品牌 为 北辰");
        assertThat(UploadRuleConditions.describe(include(UploadRuleDim.BIZ_DATE_FROM, UploadRuleOp.GTE, "2026-01-01")))
                .isEqualTo("业务日期 不早于 2026-01-01");
        assertThat(UploadRuleConditions.describe(exclude(UploadRuleDim.LINE_WEIGHT, UploadRuleOp.LT, "0.5")))
                .isEqualTo("单笔吨位 小于 0.5 吨");
        assertThat(UploadRuleConditions.describe(exclude(UploadRuleDim.LINE_QUANTITY, UploadRuleOp.GT, "5000")))
                .isEqualTo("单笔数量 大于 5000（按品名的数量单位，只对非钢材生效）");
        assertThat(UploadRuleConditions.describe(exclude(UploadRuleDim.THICKNESS, UploadRuleOp.BETWEEN, "2", "6")))
                .isEqualTo("厚度 介于 2–6 mm（只对板材生效）");
        assertThat(UploadRuleConditions.describe(exclude(UploadRuleDim.NEG_TOLERANCE_PCT, UploadRuleOp.BETWEEN, "3", "5")))
                .isEqualTo("负差 介于 3–5 %（只对型材生效）");
        assertThat(UploadRuleConditions.describe(include(UploadRuleDim.MEASURE_TYPE, UploadRuleOp.IN, "TONNAGE")))
                .isEqualTo("计量类型 属于 吨位（钢材）");
        assertThat(UploadRuleConditions.describeAll(List.of(category,
                include(UploadRuleDim.WAREHOUSE, UploadRuleOp.IN, "WH01"), mill,
                exclude(UploadRuleDim.LINE_WEIGHT, UploadRuleOp.GT, "500"))))
                .isEqualTo("只上传：大类 属于 建筑钢材、热轧板卷，且仓库 属于 WH01；排除：品牌 为 北辰，或单笔吨位 大于 500 吨");
    }
}
