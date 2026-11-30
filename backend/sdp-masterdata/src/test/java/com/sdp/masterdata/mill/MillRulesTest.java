package com.sdp.masterdata.mill;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.common.error.ErrorCode;
import com.sdp.masterdata.material.MaterialErrorCode;
import com.sdp.masterdata.material.MaterialStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

/**
 * 生产厂家与品牌的规则，一条规则一组用例；每个不允许的改动都要报对应的错误码。
 */
class MillRulesTest {

    private static final long OWNER = 9_593_001L;
    private static final long AFFILIATE = 9_593_002L;
    private static final long STRANGER = 9_593_003L;

    private static void assertCode(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(expected));
    }

    private static Brand brand(Long owner, MaterialStatus status, boolean standardValue) {
        return new Brand(1, standardValue ? null : 10L, standardValue ? Brand.NO_BRAND_NAME : "东岳", standardValue,
                owner, owner == null ? null : "商标注册号 1", null, status, 0);
    }

    // ---------------------------------------------------------------- 写法

    @Test
    void 生产厂家和品牌的名称不能为空() {
        assertThat(MillRules.millName(" 东岳钢铁 ")).isEqualTo("东岳钢铁");
        assertThat(MillRules.brandName("HG-LOCK")).isEqualTo("HG-LOCK");
        assertThat(MillRules.groupName(" ")).isNull();
        assertThat(MillRules.groupName("东岳集团")).isEqualTo("东岳集团");

        assertCode(() -> MillRules.millName(" "), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MillRules.millName("厂".repeat(65)), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MillRules.brandName(null), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MillRules.groupName("团".repeat(65)), MaterialErrorCode.CHANGE_INVALID);
    }

    @Test
    void 无品牌只有一个_别的品牌的名称和别名都不能是无品牌() {
        assertCode(() -> MillRules.brandName("无品牌"), MaterialErrorCode.NO_BRAND_PROTECTED);
        assertCode(() -> MillRules.brandName(" 无 品牌 "), MaterialErrorCode.NO_BRAND_PROTECTED);
        assertCode(() -> MillRules.brandAliases("东岳", false, List.of("DY", "无品牌")),
                MaterialErrorCode.NO_BRAND_PROTECTED);

        // “无品牌”自己的别名照常维护
        assertThat(MillRules.brandAliases(Brand.NO_BRAND_NAME, true, List.of("无", "/", "空", "杂牌", "散件")))
                .containsExactly("无", "/", "空", "杂牌", "散件");
        assertCode(() -> MillRules.brandAliases(Brand.NO_BRAND_NAME, true, List.of("无品牌")),
                MaterialErrorCode.CHANGE_INVALID);
    }

    @Test
    void 品牌的别名_和材质的别名是同一套写法规则() {
        assertThat(MillRules.brandAliases("东岳", false, List.of(" 东岳钢铁 ", "DY"))).containsExactly("东岳钢铁", "DY");

        assertCode(() -> MillRules.brandAliases("东岳", false, List.of("东 岳")), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MillRules.brandAliases("东岳", false, List.of("DY", "dy")), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MillRules.brandAliases("东岳", false, List.of("")), MaterialErrorCode.CHANGE_INVALID);
    }

    @Test
    void 品牌至少一个适用的大类_不能重复_写法是大类编码() {
        assertThat(MillRules.categoryCodes(List.of("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL")))
                .containsExactly("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");

        assertCode(() -> MillRules.categoryCodes(List.of()), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MillRules.categoryCodes(List.of("PIPE", "PIPE")), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MillRules.categoryCodes(List.of("建筑钢材")), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MillRules.categoryCodes(List.of("pipe")), MaterialErrorCode.CHANGE_INVALID);
        List<String> withNull = new ArrayList<>();
        withNull.add(null);
        assertCode(() -> MillRules.categoryCodes(withNull), MaterialErrorCode.CHANGE_INVALID);
        List<String> many = new ArrayList<>();
        for (int i = 0; i <= MillRules.MAX_CATEGORIES; i++) {
            many.add("C" + i);
        }
        assertCode(() -> MillRules.categoryCodes(many), MaterialErrorCode.CHANGE_INVALID);
    }

    @Test
    void 关联企业必须填写归属依据_说明和依据不能太长() {
        assertThat(MillRules.ownerBasis(" 商标注册号 12345 ")).isEqualTo("商标注册号 12345");
        assertThat(MillRules.linkNote(null)).isNull();
        assertThat(MillRules.linkNote("该厂家尚未入驻")).isEqualTo("该厂家尚未入驻");
        assertThat(MillRules.enterpriseId(OWNER)).isEqualTo(OWNER);

        assertCode(() -> MillRules.ownerBasis(null), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MillRules.ownerBasis("  "), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MillRules.ownerBasis("据".repeat(201)), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MillRules.linkNote("注".repeat(101)), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MillRules.enterpriseId(0), MaterialErrorCode.CHANGE_INVALID);
        assertCode(() -> MillRules.enterpriseId(-1), MaterialErrorCode.CHANGE_INVALID);
    }

    // ---------------------------------------------------------------- 本厂品牌

    @Test
    void 本厂品牌_四个条件都满足才是() {
        Brand linked = brand(OWNER, MaterialStatus.ENABLED, false);
        Set<String> brandCategories = Set.of("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");
        Set<String> qualified = Set.of("CONSTRUCTION_STEEL", "PIPE");

        assertThat(MillRules.ownBrand(linked, brandCategories, Set.of(OWNER), qualified, "CONSTRUCTION_STEEL")).isTrue();
        // 购买主体的成员企业里有品牌登记的那一家（归并的关联企业）
        assertThat(MillRules.ownBrand(linked, brandCategories, Set.of(AFFILIATE, OWNER), qualified,
                "CONSTRUCTION_STEEL")).isTrue();
    }

    @Test
    void 本厂品牌_登记在别的企业名下的不是() {
        Brand linked = brand(OWNER, MaterialStatus.ENABLED, false);

        assertThat(MillRules.ownBrand(linked, Set.of("PIPE"), Set.of(STRANGER), Set.of("PIPE"), "PIPE")).isFalse();
        assertThat(MillRules.ownBrand(linked, Set.of("PIPE"), Set.of(), Set.of("PIPE"), "PIPE")).isFalse();
    }

    @Test
    void 本厂品牌_没有关联企业的_停用的_无品牌_都不是() {
        Set<String> all = Set.of("PIPE");

        assertThat(MillRules.ownBrand(brand(null, MaterialStatus.ENABLED, false), all, Set.of(OWNER), all, "PIPE"))
                .isFalse();
        assertThat(MillRules.ownBrand(brand(OWNER, MaterialStatus.DISABLED, false), all, Set.of(OWNER), all, "PIPE"))
                .isFalse();
        // “无品牌”就算被错误地写上了归属企业，也不算
        assertThat(MillRules.ownBrand(brand(OWNER, MaterialStatus.ENABLED, true), all, Set.of(OWNER), all, "PIPE"))
                .isFalse();
    }

    @Test
    void 本厂品牌_只在品牌适用的大类里_只在资格大类里() {
        Brand linked = brand(OWNER, MaterialStatus.ENABLED, false);
        Set<String> brandCategories = Set.of("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL");
        Set<String> qualified = Set.of("CONSTRUCTION_STEEL", "PIPE");

        // 品牌适用、但企业没有这个大类的资格
        assertThat(MillRules.ownBrand(linked, brandCategories, Set.of(OWNER), qualified, "HOT_ROLLED_COIL")).isFalse();
        // 企业有资格、但品牌不适用于这个大类
        assertThat(MillRules.ownBrand(linked, brandCategories, Set.of(OWNER), qualified, "PIPE")).isFalse();
        // 企业一个资格大类都没有
        assertThat(MillRules.ownBrand(linked, brandCategories, Set.of(OWNER), Set.of(), "CONSTRUCTION_STEEL")).isFalse();
        assertThat(MillRules.ownBrand(linked, brandCategories, Set.of(OWNER), qualified, null)).isFalse();
    }

    // ---------------------------------------------------------------- 资格大类的默认回答

    @Test
    void 内存清单_默认谁都没有资格_放进去才有() {
        InMemoryQualifiedCategoryLookup lookup = new InMemoryQualifiedCategoryLookup();
        assertThat(lookup.qualifiedCategoryCodes(OWNER)).isEmpty();

        lookup.put(OWNER, List.of("PIPE", "CONSTRUCTION_STEEL"));
        assertThat(lookup.qualifiedCategoryCodes(OWNER)).containsExactlyInAnyOrder("PIPE", "CONSTRUCTION_STEEL");
        assertThat(lookup.qualifiedCategoryCodes(STRANGER)).isEmpty();

        lookup.put(OWNER, List.of());
        assertThat(lookup.qualifiedCategoryCodes(OWNER)).isEmpty();
        lookup.put(OWNER, List.of("PIPE")).clear();
        assertThat(lookup.qualifiedCategoryCodes(OWNER)).isEmpty();
    }
}
