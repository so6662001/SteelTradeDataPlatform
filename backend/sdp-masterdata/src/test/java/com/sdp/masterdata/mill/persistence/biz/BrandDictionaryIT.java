package com.sdp.masterdata.mill.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.paging.KeysetPage;
import com.sdp.masterdata.material.MaterialStatus;
import com.sdp.masterdata.material.persistence.biz.MaterialItDb;
import com.sdp.masterdata.mill.Brand;
import com.sdp.masterdata.mill.BrandMatch;
import com.sdp.masterdata.mill.BrandNameQueries;
import com.sdp.masterdata.mill.BrandView;
import com.sdp.masterdata.mill.MillChange.LinkBrand;
import com.sdp.masterdata.mill.MillChange.UnlinkBrand;
import com.sdp.masterdata.mill.MillChange.UpdateBrand;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 生产厂家与品牌字典的只读入口：上报的写法在大类里归到哪个品牌、品牌列表、本厂品牌的判断，连真的 TiDB。
 * 表是照迁移脚本建的临时表（it_mat_dic_ 开头），每个用例开始前恢复成初始数据；厂家资格用内存里的清单当替身。
 */
@SdpIntegrationTest
class BrandDictionaryIT {

    private static final long NO_BRAND = 730000;
    private static final long DONGYUE = 730001;
    private static final long JINJIANG = 730002;
    private static final long HUAGU = 730005;
    private static final long LUZHONG_AUX = 730007;
    private static final long LUZHONG_STEEL = 730008;
    /** O 线测试用的企业标识段：一个购买主体的两家成员企业，和一家不相干的企业。 */
    private static final long ENT_A = 9_593_020L;
    private static final long ENT_A2 = 9_593_021L;
    private static final long STRANGER = 9_593_022L;
    private static final String BASIS = "商标注册号 第 7654321 号";
    private static final String STEEL = "CONSTRUCTION_STEEL";
    private static final String COIL = "HOT_ROLLED_COIL";

    private static MaterialItDb db;
    private static List<String> seed;

    @BeforeAll
    static void createTables() {
        db = new MaterialItDb("dic");
        db.create();
        seed = db.seedStatements();
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    @BeforeEach
    void restore() {
        db.restore(seed);
        MaterialItDb.login();
    }

    @AfterEach
    void logout() {
        MaterialItDb.logout();
    }

    private static void link(long brandId, long enterpriseId) {
        db.millChanges.apply(new LinkBrand(brandId, enterpriseId, BASIS), MaterialItDb.context("MC-IT-DIC"));
    }

    // ---------------------------------------------------------------- 归到品牌

    @Test
    void 上报的写法在大类里归到品牌_名称和别名都认_全角半角大小写空格不影响() {
        BrandMatch match = db.brands.resolve(STEEL, "东岳").orElseThrow();
        assertThat(match.brandId()).isEqualTo(DONGYUE);
        assertThat(match.brandName()).isEqualTo("东岳");
        assertThat(match.millId()).isEqualTo(731001L);
        assertThat(match.millName()).isEqualTo("东岳钢铁");
        assertThat(match.noBrand()).isFalse();

        assertThat(db.brands.resolve(STEEL, "东岳钢铁")).map(BrandMatch::brandId).contains(DONGYUE);
        assertThat(db.brands.resolve(COIL, "dy")).map(BrandMatch::brandId).contains(DONGYUE);
        assertThat(db.brands.resolve(COIL, "ＤＹ")).map(BrandMatch::brandId).contains(DONGYUE);
        assertThat(db.brands.resolve("AUX_MATERIAL", " hg lock ")).map(BrandMatch::brandId).contains(730006L);
        assertThat(db.brands.resolve("AUX_MATERIAL", "HG-LOCK")).map(BrandMatch::brandId).contains(730006L);
        assertThat(db.brands.resolve("AUX_MATERIAL", "HG")).map(BrandMatch::brandId).contains(HUAGU);
    }

    @Test
    void 同一个写法在不同的大类里归到不同的品牌_不适用的大类里归不了() {
        assertThat(db.brands.resolve("AUX_MATERIAL", "鲁中")).map(BrandMatch::brandId).contains(LUZHONG_AUX);
        assertThat(db.brands.resolve(STEEL, "鲁中")).map(BrandMatch::brandId).contains(LUZHONG_STEEL);
        assertThat(db.brands.resolve("AUX_MATERIAL", "鲁中").orElseThrow().millName()).isEqualTo("鲁中管件集团");
        assertThat(db.brands.resolve(STEEL, "鲁中").orElseThrow().millName()).isEqualTo("鲁中钢铁");

        // 东岳适用于建筑钢材、热轧板卷、中厚板，不适用于管材
        assertThat(db.brands.resolve("PIPE", "东岳")).isEmpty();
        assertThat(db.brands.resolve("NOT_THERE", "东岳")).isEmpty();
        assertThat(db.brands.resolve(null, "东岳")).isEmpty();
        assertThat(db.brands.resolve(" ", "东岳")).isEmpty();
    }

    @Test
    void 归不了的写法_没登记过的_空的_太长的_只是相近的_停用的品牌() {
        assertThat(db.brands.resolve(STEEL, "不认识的牌子")).isEmpty();
        assertThat(db.brands.resolve(STEEL, null)).isEmpty();
        assertThat(db.brands.resolve(STEEL, "  ")).isEmpty();
        assertThat(db.brands.resolve(STEEL, "牌".repeat(65))).isEmpty();
        // 不做模糊匹配
        assertThat(db.brands.resolve(STEEL, "东岳钢铁集团")).isEmpty();

        db.millChanges.apply(new UpdateBrand(JINJIANG, MaterialStatus.DISABLED,
                db.millStore.findBrand(JINJIANG).orElseThrow().linkNote()), MaterialItDb.context("MC-IT-DIC"));
        assertThat(db.brands.resolve(STEEL, "金江")).isEmpty();
    }

    @Test
    void 没有品牌的货归到标准值无品牌() {
        for (String reported : List.of("无品牌", "无", "/", "空", "杂牌", "散件")) {
            BrandMatch match = db.brands.resolve("AUX_MATERIAL", reported).orElseThrow();
            assertThat(match.brandId()).as(reported).isEqualTo(NO_BRAND);
            assertThat(match.noBrand()).isTrue();
            assertThat(match.millId()).isNull();
            assertThat(match.millName()).isNull();
        }
    }

    @Test
    void 一批写法一起归_键是上报的原样_归不了的不在结果里() {
        List<String> reported = new ArrayList<>(Arrays.asList("东岳", "DY", "jj", "鲁中", "华固", "不认识", " ", null));

        Map<String, BrandMatch> result = db.brands.resolveAll(STEEL, reported);

        // “华固”只适用于配套辅材
        assertThat(result.keySet()).containsExactly("东岳", "DY", "jj", "鲁中");
        assertThat(result.get("DY").brandId()).isEqualTo(DONGYUE);
        assertThat(result.get("jj").brandId()).isEqualTo(JINJIANG);
        assertThat(result.get("鲁中").brandId()).isEqualTo(LUZHONG_STEEL);
        assertThat(db.brands.resolveAll(STEEL, List.of())).isEmpty();
        assertThat(db.brands.resolveAll(null, List.of("东岳"))).isEmpty();

        List<String> tooMany = new ArrayList<>();
        for (int i = 0; i <= 1000; i++) {
            tooMany.add("写法" + i);
        }
        assertThatThrownBy(() -> db.brands.resolveAll(STEEL, tooMany)).isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------------------------------------------------------- 列表

    @Test
    void 取一个品牌_带所属的生产厂家_适用的大类_别名() {
        BrandView view = db.brands.find(DONGYUE).orElseThrow();

        assertThat(view.brand().name()).isEqualTo("东岳");
        assertThat(view.mill().millId()).isEqualTo(731001L);
        assertThat(view.mill().name()).isEqualTo("东岳钢铁");
        assertThat(view.categoryCodes()).containsExactly(STEEL, COIL, "MEDIUM_PLATE");
        // 别名在每个适用的大类里各有一行，这里只给一份
        assertThat(view.aliases()).containsExactly("东岳钢铁", "DY", "东岳牌");
        assertThat(db.brands.find(1L)).isEmpty();
    }

    @Test
    void 品牌列表_按标识翻页_可以只要一个大类的() {
        KeysetPage<BrandView> first = db.brands.page(null, null, 4);
        KeysetPage<BrandView> second = db.brands.page(null, first.nextCursor(), 4);
        KeysetPage<BrandView> third = db.brands.page(null, second.nextCursor(), 4);
        assertThat(first.items()).hasSize(4);
        assertThat(second.items()).hasSize(4);
        assertThat(third.items()).hasSize(1);
        assertThat(third.nextCursor()).isNull();
        List<Long> ids = new ArrayList<>();
        for (KeysetPage<BrandView> page : List.of(first, second, third)) {
            page.items().forEach(view -> ids.add(view.brand().brandId()));
        }
        assertThat(ids).containsExactly(730000L, 730001L, 730002L, 730003L, 730004L, 730005L, 730006L, 730007L,
                730008L);

        KeysetPage<BrandView> aux = db.brands.page("AUX_MATERIAL", null, 3);
        assertThat(aux.items()).extracting(view -> view.brand().brandId()).containsExactly(NO_BRAND, HUAGU, 730006L);
        assertThat(aux.nextCursor()).isNotNull();
        KeysetPage<BrandView> auxRest = db.brands.page("AUX_MATERIAL", aux.nextCursor(), 3);
        assertThat(auxRest.items()).extracting(view -> view.brand().brandId()).containsExactly(LUZHONG_AUX);
        assertThat(auxRest.nextCursor()).isNull();

        assertThat(db.brands.page(STEEL, null, 50).items()).extracting(view -> view.brand().brandId())
                .containsExactly(DONGYUE, JINJIANG, 730003L, LUZHONG_STEEL);
        assertThat(db.brands.page("NOT_THERE", null, 50).items()).isEmpty();
        // 停用的也在列表里
        db.millChanges.apply(new UpdateBrand(JINJIANG, MaterialStatus.DISABLED,
                db.millStore.findBrand(JINJIANG).orElseThrow().linkNote()), MaterialItDb.context("MC-IT-DIC"));
        assertThat(db.brands.page(STEEL, null, 50).items()).hasSize(4);
        assertThat(db.millAdmins.brands(STEEL, null, 50).items()).hasSize(4);
    }

    // ---------------------------------------------------------------- 本厂品牌（MD-31）

    @Test
    void 本厂品牌_要登记在这家企业名下_大类是品牌适用的_也是企业的资格大类() {
        db.qualifications.put(ENT_A, List.of(STEEL, "PIPE"));
        link(DONGYUE, ENT_A);

        assertThat(db.brands.isOwnBrand(ENT_A, DONGYUE, STEEL)).isTrue();
        // 品牌适用于热轧板卷，但企业没有这个大类的资格：不识别
        assertThat(db.brands.isOwnBrand(ENT_A, DONGYUE, COIL)).isFalse();
        // 企业有管材的资格，但品牌不适用于管材
        assertThat(db.brands.isOwnBrand(ENT_A, DONGYUE, "PIPE")).isFalse();
        // 别的企业看，是其他品牌
        db.qualifications.put(STRANGER, List.of(STEEL));
        assertThat(db.brands.isOwnBrand(STRANGER, DONGYUE, STEEL)).isFalse();
        // 没有关联的品牌对谁都不是本厂品牌
        assertThat(db.brands.isOwnBrand(ENT_A, JINJIANG, STEEL)).isFalse();

        assertThat(db.brands.ownBrandIds(List.of(ENT_A), STEEL)).containsExactly(DONGYUE);
        assertThat(db.brands.ownBrandIds(List.of(ENT_A), COIL)).isEmpty();
        assertThat(db.brands.ownBrandIds(List.of(ENT_A), "PIPE")).isEmpty();
        assertThat(db.brands.ownBrandIds(List.of(STRANGER), STEEL)).isEmpty();

        link(LUZHONG_STEEL, ENT_A);
        assertThat(db.brands.ownBrandIds(List.of(ENT_A), STEEL)).containsExactly(DONGYUE, LUZHONG_STEEL);
    }

    @Test
    void 本厂品牌_购买主体的成员企业合在一起看_品牌归属和资格大类都取并集() {
        // 品牌登记在成员企业 A 名下；热轧板卷的资格在另一家成员企业 A2 上
        db.qualifications.put(ENT_A, List.of(STEEL));
        db.qualifications.put(ENT_A2, List.of(COIL));
        link(DONGYUE, ENT_A);

        assertThat(db.brands.isOwnBrand(List.of(ENT_A2, ENT_A), DONGYUE, STEEL)).isTrue();
        assertThat(db.brands.isOwnBrand(List.of(ENT_A2, ENT_A), DONGYUE, COIL)).isTrue();
        assertThat(db.brands.ownBrandIds(Set.of(ENT_A, ENT_A2), COIL)).containsExactly(DONGYUE);
        // 单看 A2：品牌不在它名下
        assertThat(db.brands.isOwnBrand(ENT_A2, DONGYUE, COIL)).isFalse();
        // 单看 A：没有热轧板卷的资格
        assertThat(db.brands.isOwnBrand(ENT_A, DONGYUE, COIL)).isFalse();
        // 不相干的企业混不进来
        assertThat(db.brands.isOwnBrand(List.of(STRANGER, ENT_A2), DONGYUE, STEEL)).isFalse();
    }

    @Test
    void 本厂品牌_资格失效_品牌停用_解除关联以后都不再是() {
        db.qualifications.put(ENT_A, List.of(STEEL));
        link(DONGYUE, ENT_A);
        assertThat(db.brands.isOwnBrand(ENT_A, DONGYUE, STEEL)).isTrue();

        // 资格失效：关联还在，但不再识别
        db.qualifications.put(ENT_A, List.of());
        assertThat(db.millStore.findBrand(DONGYUE).orElseThrow().ownerEnterpriseId()).isEqualTo(ENT_A);
        assertThat(db.brands.isOwnBrand(ENT_A, DONGYUE, STEEL)).isFalse();
        assertThat(db.brands.ownBrandIds(List.of(ENT_A), STEEL)).isEmpty();

        db.qualifications.put(ENT_A, List.of(STEEL));
        assertThat(db.brands.isOwnBrand(ENT_A, DONGYUE, STEEL)).isTrue();
        db.millChanges.apply(new UpdateBrand(DONGYUE, MaterialStatus.DISABLED, null),
                MaterialItDb.context("MC-IT-DIC"));
        assertThat(db.brands.isOwnBrand(ENT_A, DONGYUE, STEEL)).isFalse();
        assertThat(db.brands.ownBrandIds(List.of(ENT_A), STEEL)).isEmpty();

        db.millChanges.apply(new UpdateBrand(DONGYUE, MaterialStatus.ENABLED, null),
                MaterialItDb.context("MC-IT-DIC"));
        assertThat(db.brands.isOwnBrand(ENT_A, DONGYUE, STEEL)).isTrue();
        db.millChanges.apply(new UnlinkBrand(DONGYUE, null), MaterialItDb.context("MC-IT-DIC"));
        assertThat(db.brands.isOwnBrand(ENT_A, DONGYUE, STEEL)).isFalse();
    }

    @Test
    void 本厂品牌_无品牌永远不是_说不清的一律答不是() {
        db.qualifications.put(ENT_A, List.of("AUX_MATERIAL", STEEL));
        // 就算数据被错误地写成“无品牌”登记在某家企业名下，也不算
        db.admin.update("UPDATE " + db.itName("md_brand") + " SET owner_enterprise_id = ? WHERE brand_id = ?",
                ENT_A, NO_BRAND);
        assertThat(db.brands.isOwnBrand(ENT_A, NO_BRAND, "AUX_MATERIAL")).isFalse();
        assertThat(db.brands.ownBrandIds(List.of(ENT_A), "AUX_MATERIAL")).isEmpty();

        link(DONGYUE, ENT_A);
        assertThat(db.brands.isOwnBrand(List.of(), DONGYUE, STEEL)).isFalse();
        assertThat(db.brands.isOwnBrand(null, DONGYUE, STEEL)).isFalse();
        assertThat(db.brands.isOwnBrand(Arrays.asList(null, -1L, 0L), DONGYUE, STEEL)).isFalse();
        assertThat(db.brands.isOwnBrand(ENT_A, DONGYUE, null)).isFalse();
        assertThat(db.brands.isOwnBrand(ENT_A, 1L, STEEL)).isFalse();
        assertThat(db.brands.ownBrandIds(List.of(), STEEL)).isEmpty();
        assertThat(db.brands.ownBrandIds(null, STEEL)).isEmpty();
        assertThat(db.brands.ownBrandIds(List.of(ENT_A), null)).isEmpty();
        assertThat(db.brands.ownBrandIds(Arrays.asList(null, ENT_A), STEEL)).containsExactly(DONGYUE);
    }

    // ---------------------------------------------------------------- 只读品牌一张表的入口

    @Test
    void 只要品牌名称的入口_只读品牌这一张表_按标识取一批_一页一页读_停用的和无品牌也在里面() {
        // 生产厂家、适用的大类、别名三张表的名字指到不存在的表上：用到了哪一张都会报错
        BrandNameQueries names = new BrandNameQueries(new JdbcMillStore(db.biz, new JdbcMillStore.Names(
                "it_cls_no_such_mill", db.itName("md_brand"), "it_cls_no_such_scope", "it_cls_no_such_alias")));
        db.millChanges.apply(new UpdateBrand(JINJIANG, MaterialStatus.DISABLED, null),
                MaterialItDb.context("MC-IT-DIC"));

        Map<Long, Brand> found = names.find(List.of(JINJIANG, DONGYUE, NO_BRAND, 1L, DONGYUE));
        assertThat(found.keySet()).as("不存在的不在结果里").containsExactly(NO_BRAND, DONGYUE, JINJIANG);
        assertThat(found.get(DONGYUE).name()).isEqualTo("东岳");
        assertThat(found.get(DONGYUE).enabled()).isTrue();
        assertThat(found.get(DONGYUE).standardValue()).isFalse();
        assertThat(found.get(JINJIANG).enabled()).as("停用的也返回，由用的地方决定要不要").isFalse();
        assertThat(found.get(NO_BRAND).standardValue()).isTrue();
        assertThat(found.get(NO_BRAND).name()).isEqualTo(Brand.NO_BRAND_NAME);
        assertThat(names.find(List.of())).isEmpty();

        List<Long> expected = db.admin.queryForList("SELECT brand_id FROM " + db.itName("md_brand")
                + " ORDER BY brand_id", Long.class);
        List<Long> paged = new ArrayList<>();
        String cursor = null;
        do {
            KeysetPage<Brand> page = names.page(cursor, 4);
            assertThat(page.items().size()).isLessThanOrEqualTo(4);
            page.items().forEach(brand -> paged.add(brand.brandId()));
            cursor = page.nextCursor();
        } while (cursor != null);
        assertThat(paged).containsExactlyElementsOf(expected).contains(NO_BRAND, JINJIANG);

        List<Long> tooMany = new ArrayList<>();
        for (long id = 1; id <= BrandNameQueries.MAX_BATCH + 1; id++) {
            tooMany.add(id);
        }
        assertThatThrownBy(() -> names.find(tooMany)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> names.page(null, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> names.page(null, BrandNameQueries.MAX_BATCH + 1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
