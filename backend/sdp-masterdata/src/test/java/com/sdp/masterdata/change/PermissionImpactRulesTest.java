package com.sdp.masterdata.change;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.masterdata.change.MasterChangeAudience.QualifiedMill;
import com.sdp.masterdata.change.MasterChangeImpact.MillScope;
import com.sdp.masterdata.change.PermissionImpactRules.Plan;
import com.sdp.masterdata.change.PermissionImpactRules.ProductAt;
import com.sdp.masterdata.change.PermissionImpactRules.Shape;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 大类变更按权限变更管理（MD-32）：哪些算大类变更、按自产品名迁移以后各厂家的范围、什么算失去范围。
 * 品类树是手摆的：管材（1）下有焊管 11、镀锌管 12、无缝管 13；型钢（2）下有 H 型钢 21。
 */
class PermissionImpactRulesTest {

    private static final Shape SHAPE = new Shape(Map.of(1L, "PIPE", 2L, "SECTION"),
            Map.of(11L, new ProductAt(11, "焊管", "PIPE"), 12L, new ProductAt(12, "镀锌管", "PIPE"),
                    13L, new ProductAt(13, "无缝管", "PIPE"), 21L, new ProductAt(21, "H型钢", "SECTION")));

    private static ChangeOp op(ChangeOpKind kind, Map<String, Object> body) {
        return new ChangeOp(kind, body);
    }

    /** 拆分：新建“无缝管”大类，把无缝管移过去。 */
    private static final List<ChangeOp> SPLIT = List.of(
            op(ChangeOpKind.CATEGORY_CREATE, Map.of("code", "SEAMLESS", "name", "无缝管")),
            op(ChangeOpKind.PRODUCT_MOVE, Map.of("productId", 13, "targetCategoryCode", "SEAMLESS")));

    private static MillScope only(List<MillScope> scopes) {
        assertThat(scopes).hasSize(1);
        return scopes.get(0);
    }

    @Test
    void 新增大类_品名改归_大类启停算大类变更_别的不算() {
        assertThat(PermissionImpactRules.isPermissionChange(SPLIT)).isTrue();
        assertThat(PermissionImpactRules.isPermissionChange(List.of(
                op(ChangeOpKind.CATEGORY_UPDATE, Map.of("categoryId", 1, "status", "DISABLED"))))).isTrue();
        assertThat(PermissionImpactRules.isPermissionChange(List.of(
                op(ChangeOpKind.CATEGORY_UPDATE, Map.of("categoryId", 1, "name", "管材类")),
                op(ChangeOpKind.CATEGORY_ACCEPTANCE, Map.of("acceptedByCode", Map.of("PIPE", true))),
                op(ChangeOpKind.PRODUCT_UPDATE, Map.of("productId", 11, "name", "直缝焊管")),
                op(ChangeOpKind.BAND_PUBLISH, Map.of())))).isFalse();
    }

    @Test
    void 读出调整_去向可以给编码也可以给标识_去向和现在一样的不算() {
        Plan plan = PermissionImpactRules.plan(SHAPE, List.of(
                op(ChangeOpKind.CATEGORY_CREATE, Map.of("code", "SEAMLESS")),
                op(ChangeOpKind.PRODUCT_MOVE, Map.of("productId", 13, "targetCategoryCode", "SEAMLESS")),
                op(ChangeOpKind.PRODUCT_MOVE, Map.of("productId", 21, "targetCategoryId", 1)),
                op(ChangeOpKind.PRODUCT_MOVE, Map.of("productId", 11, "targetCategoryId", 1)),
                op(ChangeOpKind.CATEGORY_UPDATE, Map.of("categoryId", 2, "status", "DISABLED"))));
        assertThat(plan.created()).containsExactly("SEAMLESS");
        assertThat(plan.moves()).containsExactlyInAnyOrderEntriesOf(Map.of(13L, "SEAMLESS", 21L, "PIPE"));
        assertThat(plan.disabled()).containsExactly("SECTION");
        assertThat(plan.affectedCodes(SHAPE)).containsExactly("PIPE", "SEAMLESS", "SECTION");
        assertThat(plan.existingCodes(SHAPE)).containsExactly("PIPE", "SECTION");

        // 状态按契约的小写写法给、标识给成文字的，读出来一样
        Plan lower = PermissionImpactRules.plan(SHAPE, List.of(
                op(ChangeOpKind.CATEGORY_UPDATE, Map.of("categoryId", "2", "status", "disabled")),
                op(ChangeOpKind.CATEGORY_UPDATE, Map.of("categoryId", "1", "status", "enabled"))));
        assertThat(lower.disabled()).containsExactly("SECTION");
        assertThat(lower.enabled()).containsExactly("PIPE");
    }

    @Test
    void 自产品名被移走的_资格跟着品名走_原大类里还有自产品名的保留() {
        Plan plan = PermissionImpactRules.plan(SHAPE, SPLIT);
        MillScope both = only(PermissionImpactRules.migrate(SHAPE, plan,
                List.of(new QualifiedMill(9605001, "甲厂", Map.of("PIPE", Set.of(11L, 13L))))));
        assertThat(both.before()).containsExactly("PIPE");
        assertThat(both.after()).containsExactly("PIPE", "SEAMLESS");
        assertThat(both.ownProducts()).containsExactly("焊管", "无缝管");
        assertThat(both.loss()).isFalse();
        assertThat(both.note()).contains("资格跟着品名走").contains("PIPE 保留");

        MillScope moved = only(PermissionImpactRules.migrate(SHAPE, plan,
                List.of(new QualifiedMill(9605002, "乙厂", Map.of("PIPE", Set.of(13L))))));
        assertThat(moved.after()).as("自产品名全部移走：原大类不保留").containsExactly("SEAMLESS");
        assertThat(moved.loss()).isFalse();
    }

    @Test
    void 自产品名没有被移动的_资格大类不变_只是看不到移走的品名_算范围缩小不算失去() {
        Plan plan = PermissionImpactRules.plan(SHAPE, SPLIT);
        MillScope scope = only(PermissionImpactRules.migrate(SHAPE, plan,
                List.of(new QualifiedMill(9605003, "丙厂", Map.of("PIPE", Set.of(11L), "SECTION", Set.of(21L))))));
        assertThat(scope.before()).containsExactly("PIPE", "SECTION");
        assertThat(scope.after()).containsExactly("PIPE", "SECTION");
        assertThat(scope.loss()).isFalse();
        assertThat(scope.note()).contains("范围缩小");
    }

    @Test
    void 大类停用而厂家的自产品名没有全部移走_失去范围() {
        List<ChangeOp> ops = List.of(
                op(ChangeOpKind.PRODUCT_MOVE, Map.of("productId", 21, "targetCategoryId", 1)),
                op(ChangeOpKind.CATEGORY_UPDATE, Map.of("categoryId", 2, "status", "DISABLED")));
        Plan plan = PermissionImpactRules.plan(SHAPE, ops);
        // 合并：自产品名全部移进管材，型钢停用——有去向，不算失去
        MillScope merged = only(PermissionImpactRules.migrate(SHAPE, plan,
                List.of(new QualifiedMill(9605004, "丁厂", Map.of("SECTION", Set.of(21L))))));
        assertThat(merged.after()).containsExactly("PIPE");
        assertThat(merged.loss()).isFalse();
        // 只停用、不移品名：没有去向
        Plan disableOnly = PermissionImpactRules.plan(SHAPE,
                List.of(op(ChangeOpKind.CATEGORY_UPDATE, Map.of("categoryId", 2, "status", "DISABLED"))));
        MillScope lost = only(PermissionImpactRules.migrate(SHAPE, disableOnly,
                List.of(new QualifiedMill(9605005, "戊厂", Map.of("PIPE", Set.of(11L), "SECTION", Set.of(21L))))));
        assertThat(lost.loss()).isTrue();
        assertThat(lost.after()).containsExactly("PIPE");
        assertThat(lost.note()).contains("SECTION").contains("没有去向");
        // 资格大类里没有登记自产品名，大类停用：也没有去向
        MillScope empty = only(PermissionImpactRules.migrate(SHAPE, plan,
                List.of(new QualifiedMill(9605006, "己厂", Map.of("SECTION", Set.of())))));
        assertThat(empty.loss()).isTrue();
        assertThat(empty.after()).isEmpty();
        assertThat(empty.note()).contains("一个资格大类都没有了");
    }

    @Test
    void 去向大类原来就有资格的厂家_范围扩大_不涉及的厂家不列() {
        Plan plan = PermissionImpactRules.plan(SHAPE,
                List.of(op(ChangeOpKind.PRODUCT_MOVE, Map.of("productId", 21, "targetCategoryId", 1))));
        List<MillScope> scopes = PermissionImpactRules.migrate(SHAPE, plan, List.of(
                new QualifiedMill(9605007, "庚厂", Map.of("PIPE", Set.of(11L))),
                new QualifiedMill(9605008, "辛厂", Map.of("OTHER", Set.of(99L)))));
        MillScope scope = only(scopes);
        assertThat(scope.name()).isEqualTo("庚厂");
        assertThat(scope.after()).containsExactly("PIPE");
        assertThat(scope.note()).contains("范围扩大");
        assertThat(scope.loss()).isFalse();
    }
}
