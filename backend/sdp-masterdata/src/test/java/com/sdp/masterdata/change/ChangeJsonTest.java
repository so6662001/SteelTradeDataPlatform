package com.sdp.masterdata.change;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.masterdata.category.CategoryChange;
import com.sdp.masterdata.category.CategoryStatus;
import com.sdp.masterdata.category.MeasureType;
import com.sdp.masterdata.dimension.DimensionChange;
import com.sdp.masterdata.material.MaterialChange;
import com.sdp.masterdata.mill.MillChange;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ChangeJsonTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 15);

    private final ChangeJson json = new ChangeJson();

    private static ChangeOp op(ChangeOpKind kind, Map<String, Object> body) {
        return new ChangeOp(kind, body);
    }

    @Test
    void 二十八种操作各对应四个模块的一种改动_不含自动登记候选和容差() {
        assertThat(ChangeOpKind.values()).hasSize(28);
        List<Class<?>> classes = new ArrayList<>();
        for (ChangeOpKind kind : ChangeOpKind.values()) {
            classes.add(kind.changeClass());
            assertThat(kind.changeClass().isRecord()).as(kind.name()).isTrue();
            assertThat(kind.dicts()).as(kind.name()).isNotEmpty();
            for (String field : kind.required()) {
                assertThat(kind.changeClass().getRecordComponents()).as(kind + " 的必填字段 " + field)
                        .anyMatch(component -> component.getName().equals(field));
            }
        }
        assertThat(classes).doesNotHaveDuplicates()
                .doesNotContain(DimensionChange.RegisterCandidate.class, DimensionChange.AdjustTolerance.class);
        // 四个改动入口的改动一个不落（除了上面两种）
        int expected = CategoryChange.class.getPermittedSubclasses().length
                + DimensionChange.class.getPermittedSubclasses().length - 2
                + MaterialChange.class.getPermittedSubclasses().length
                + MillChange.class.getPermittedSubclasses().length;
        assertThat(classes).hasSize(expected);
    }

    @Test
    void 操作清单存成文字再读回来不走样_并能变成模块的改动记录() {
        Map<String, Object> bands = new LinkedHashMap<>();
        bands.put("productId", 700501L);
        bands.put("dimId", 71032L);
        bands.put("kind", "CUT");
        bands.put("bands", List.of(Map.of("name", "薄壁"), Map.of("name", "厚壁", "lower", 3.5)));
        List<ChangeOp> ops = List.of(
                op(ChangeOpKind.CATEGORY_CREATE, Map.of("code", "IT_T_M1_05_A", "name", "测试大类", "steel", true,
                        "measureType", "TONNAGE", "accepted", false, "targetDepth", 3)),
                op(ChangeOpKind.CATEGORY_UPDATE, Map.of("categoryId", 7005, "status", "DISABLED")),
                op(ChangeOpKind.BAND_PUBLISH, bands),
                op(ChangeOpKind.ALIAS_ADD, Map.of("valueId", 12, "aliasText", "DN15", "enterpriseId", 0,
                        "fromPending", true)));
        json.validate(ops);

        List<ChangeOp> read = json.readOps(json.writeOps(ops));
        assertThat(read).hasSize(4);
        assertThat(read.get(0).kind()).isEqualTo(ChangeOpKind.CATEGORY_CREATE);

        CategoryChange.CreateCategory create = (CategoryChange.CreateCategory) json.toChange(read.get(0), 0, c -> null, DAY);
        assertThat(create.code()).isEqualTo("IT_T_M1_05_A");
        assertThat(create.measureType()).isEqualTo(MeasureType.TONNAGE);
        assertThat(create.steel()).isTrue();
        assertThat(create.sortNo()).isNull();
        CategoryChange.UpdateCategory update = (CategoryChange.UpdateCategory) json.toChange(read.get(1), 1, c -> null, DAY);
        assertThat(update.categoryId()).isEqualTo(7005L);
        assertThat(update.status()).isEqualTo(CategoryStatus.DISABLED);
        DimensionChange.PublishBandScheme publish =
                (DimensionChange.PublishBandScheme) json.toChange(read.get(2), 2, c -> null, DAY);
        assertThat(publish.effectiveDate()).as("变更单的生效日期").isEqualTo(DAY);
        assertThat(publish.bands()).hasSize(2);
        assertThat(publish.bands().get(1).lower()).isEqualByComparingTo(new BigDecimal("3.5"));
        DimensionChange.AddAlias alias = (DimensionChange.AddAlias) json.toChange(read.get(3), 3, c -> null, DAY);
        assertThat(alias.fromPending()).isTrue();
    }

    @Test
    void 新增品名和品名改归可以用编码引用同一张单里新建的大类() {
        ChangeOp move = op(ChangeOpKind.PRODUCT_MOVE, Map.of("productId", 13, "targetCategoryCode", "NEW_ONE"));
        CategoryChange.MoveProduct resolved = (CategoryChange.MoveProduct) json.toChange(move, 0,
                code -> code.equals("NEW_ONE") ? 88L : null, DAY);
        assertThat(resolved.targetCategoryId()).isEqualTo(88L);

        ChangeOp create = op(ChangeOpKind.PRODUCT_CREATE, Map.of("name", "新品名", "categoryCode", "NEW_ONE",
                "templateCode", "PIPE"));
        assertThat(((CategoryChange.CreateProduct) json.toChange(create, 0, code -> 88L, DAY)).categoryId()).isEqualTo(88L);

        assertThatThrownBy(() -> json.toChange(move, 0, code -> null, DAY)).isInstanceOf(BizException.class)
                .hasMessageContaining("不存在");
        assertThatThrownBy(() -> json.toChange(op(ChangeOpKind.PRODUCT_MOVE, Map.of("productId", 13)), 0, c -> 1L, DAY))
                .hasMessageContaining("targetCategoryId");
        assertThatThrownBy(() -> json.toChange(op(ChangeOpKind.PRODUCT_MOVE,
                Map.of("productId", 13, "targetCategoryId", 1, "targetCategoryCode", "X")), 0, c -> 1L, DAY))
                .hasMessageContaining("只能给一个");
    }

    @Test
    void 内容不对的按变更单内容不对拒绝_说明是第几个操作() {
        assertInvalid(List.of(), "至少要有一个操作");
        assertInvalid(null, "至少要有一个操作");
        List<ChangeOp> tooMany = new ArrayList<>();
        for (int i = 0; i <= ChangeJson.MAX_OPS; i++) {
            tooMany.add(op(ChangeOpKind.MILL_CREATE, Map.of("name", "厂" + i)));
        }
        assertInvalid(tooMany, "最多");
        assertInvalid(List.of(op(ChangeOpKind.MILL_CREATE, Map.of("name", "厂")),
                op(ChangeOpKind.CATEGORY_UPDATE, Map.of("name", "少了标识"))), "第 2 个操作", "categoryId");
        assertInvalid(List.of(op(ChangeOpKind.MILL_CREATE, Map.of("name", "厂", "nope", 1))), "第 1 个操作", "字段不对");
        assertInvalid(List.of(op(ChangeOpKind.CATEGORY_UPDATE, Map.of("categoryId", 1, "status", "GONE"))),
                "字段不对");
        assertInvalid(List.of(op(ChangeOpKind.STD_VALUE_STATUS, Map.of("valueId", "abc", "enabled", true))),
                "字段不对");
        // 分段的新版本从变更单的生效日期起，操作里不许另给一个
        assertInvalid(List.of(op(ChangeOpKind.BAND_PUBLISH, Map.of("productId", 1, "dimId", 2, "kind", "CUT",
                "bands", List.of(Map.of("name", "全部")), "effectiveDate", "2026-12-15"))), "不用给 effectiveDate");
    }

    @Test
    void 页面给的标识是文字的也认() {
        DimensionChange.AddAlias alias = (DimensionChange.AddAlias) json.toChange(op(ChangeOpKind.ALIAS_ADD,
                Map.of("valueId", "9007199254740993", "aliasText", "4分管", "enterpriseId", "0", "fromPending", true)),
                0, c -> null, DAY);
        assertThat(alias.valueId()).isEqualTo(9007199254740993L);
        assertThat(alias.enterpriseId()).isZero();
        assertThat(op(ChangeOpKind.ALIAS_ADD, Map.of("valueId", "700501")).longOf("valueId")).isEqualTo(700501L);
        // 枚举按契约的小写写法给也认
        CategoryChange.UpdateCategory update = (CategoryChange.UpdateCategory) json.toChange(
                op(ChangeOpKind.CATEGORY_UPDATE, Map.of("categoryId", "7005", "status", "disabled")), 0, c -> null, DAY);
        assertThat(update.status()).isEqualTo(CategoryStatus.DISABLED);
    }

    @Test
    void 别名只对哪家企业_是不是处理待归一写法_可以不给_别的基本类型的字段不给就拒绝() {
        DimensionChange.AddAlias alias = (DimensionChange.AddAlias) json.toChange(op(ChangeOpKind.ALIAS_ADD,
                Map.of("valueId", "7200172", "aliasText", "4分管")), 0, c -> null, DAY);
        assertThat(alias.enterpriseId()).as("不说只对哪家企业就是对全部企业").isZero();
        assertThat(alias.fromPending()).isFalse();
        DimensionChange.AddDnEntry entry = (DimensionChange.AddDnEntry) json.toChange(op(ChangeOpKind.DN_ENTRY_ADD,
                Map.of("dnCode", "DN50", "kind", "od", "text", "60.3")), 0, c -> null, DAY);
        assertThat(entry.fromPending()).isFalse();
        // 不替页面猜的：启用还是停用、是不是钢材这类开关没给就是内容不对，不当成 false
        assertInvalid(List.of(op(ChangeOpKind.STD_VALUE_STATUS, Map.of("valueId", 1))), "缺少 enabled");
        assertInvalid(List.of(op(ChangeOpKind.CATEGORY_CREATE, Map.of("code", "X", "name", "某类", "measureType",
                "TONNAGE", "accepted", true, "targetDepth", 3))), "缺少 steel");
    }

    private void assertInvalid(List<ChangeOp> ops, String... fragments) {
        assertThatThrownBy(() -> json.validate(ops)).isInstanceOfSatisfying(BizException.class, e -> {
            assertThat(e.errorCode()).isEqualTo(MasterChangeErrorCode.CHANGE_INVALID);
            assertThat(e.getMessage()).contains(fragments);
        });
    }

    @Test
    void 影响评估存成文字再读回来不走样() {
        MasterChangeImpact impact = new MasterChangeImpact(
                List.of(new MasterChangeImpact.Row("壁厚分段", "3 段", "4 段", "分段字典发布新版本")),
                new MasterChangeImpact.History(HistoryTreatment.RECALC_ON_REQUEST, "默认不重算"), "下游", "版本",
                List.of("提醒"),
                new MasterChangeImpact.Permission(
                        List.of(new MasterChangeImpact.AffectedObject("厂家", 2, "家", "迁移")),
                        List.of(new MasterChangeImpact.MillScope(9605001, "甲厂", List.of("焊管"), List.of("PIPE"),
                                List.of("PIPE", "SEAMLESS"), "说明", false)),
                        "小结", List.of(), List.of("PIPE"), 30, LocalDate.of(2026, 12, 30)),
                List.of(new MasterChangeImpact.BackfillPreview(0, "ALIAS_ADD", 700501, "焊管", "DN15 → 21.3", "DN15")));
        assertThat(json.readImpact(json.writeImpact(impact))).isEqualTo(impact);
        assertThat(json.readImpact(null)).isNull();
    }
}
