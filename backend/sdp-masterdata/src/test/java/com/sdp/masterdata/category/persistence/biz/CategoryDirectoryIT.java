package com.sdp.masterdata.category.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.masterdata.category.CategoryAdminService.ProductDetail;
import com.sdp.masterdata.category.CategoryDirectory.CategoryFacts;
import com.sdp.masterdata.category.CategoryDirectory.CategoryNode;
import com.sdp.masterdata.category.CategoryDirectory.ProductInfo;
import com.sdp.masterdata.category.CategoryDirectory.UnitMatch;
import com.sdp.masterdata.category.CategoryErrorCode;
import com.sdp.masterdata.category.CompatRule;
import com.sdp.masterdata.category.DimensionTemplate;
import com.sdp.masterdata.category.MeasureType;
import com.sdp.masterdata.category.Product;
import com.sdp.masterdata.category.UnitConversion;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 给别的模块用的只读查询入口，和运营后台页面的查询，连真的 TiDB。
 * 表是照迁移脚本建的临时表（it_cat_dir_ 开头），里面是迁移脚本的初始数据，另外放了一个停用的、一个不受理的大类。
 */
@SdpIntegrationTest
class CategoryDirectoryIT {

    private static CategoryItDb db;

    @BeforeAll
    static void createTables() {
        db = new CategoryItDb("dir");
        db.create();
        db.admin.update("INSERT INTO " + db.names.category() + " (category_id, category_code, name, steel, "
                + "measure_type, accepted, target_depth, sort_no, status, row_version, created_by, created_at, "
                + "updated_by, updated_at) VALUES "
                + "(9540000000001, 'IT_DISABLED', '停用的大类', 1, 'TONNAGE', 1, 4, 5, 'DISABLED', 0, 0, NOW(3), 0, NOW(3)),"
                + "(9540000000002, 'IT_NOT_ACCEPTED', '不受理的大类', 0, 'QUANTITY', 0, 4, 95, 'ENABLED', 0, 0, NOW(3), 0, "
                + "NOW(3))");
        db.admin.update("UPDATE " + db.names.product() + " SET status = 'DISABLED' WHERE product_id = 700801");
        db.admin.update("UPDATE " + db.names.config() + " SET std_depth = 3 WHERE product_id = 700802");
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    @Test
    void 按一组大类编码回答_存在不存在_启用没有_受理与否_是不是钢材() {
        Map<String, CategoryFacts> facts = db.directory.lookup(Arrays.asList("CONSTRUCTION_STEEL", "AUX_MATERIAL",
                "IT_DISABLED", "IT_NOT_ACCEPTED", "IT_NOT_THERE", "construction_steel", "", null,
                "CONSTRUCTION_STEEL"));

        // 不存在的、写法不对的编码不在结果里：调用方按“不存在”看
        assertThat(facts).containsOnlyKeys("CONSTRUCTION_STEEL", "AUX_MATERIAL", "IT_DISABLED", "IT_NOT_ACCEPTED");
        CategoryFacts steel = facts.get("CONSTRUCTION_STEEL");
        assertThat(steel.categoryId()).isEqualTo(7001);
        assertThat(steel.name()).isEqualTo("建筑钢材");
        assertThat(steel.enabled()).isTrue();
        assertThat(steel.accepted()).isTrue();
        assertThat(steel.steel()).isTrue();
        assertThat(steel.measureType()).isEqualTo(MeasureType.TONNAGE);
        assertThat(steel.usable()).isTrue();

        assertThat(facts.get("AUX_MATERIAL").steel()).isFalse();
        assertThat(facts.get("AUX_MATERIAL").measureType()).isEqualTo(MeasureType.QUANTITY);
        assertThat(facts.get("AUX_MATERIAL").usable()).isTrue();
        assertThat(facts.get("IT_DISABLED").enabled()).isFalse();
        assertThat(facts.get("IT_DISABLED").accepted()).isTrue();
        assertThat(facts.get("IT_DISABLED").usable()).isFalse();
        assertThat(facts.get("IT_NOT_ACCEPTED").enabled()).isTrue();
        assertThat(facts.get("IT_NOT_ACCEPTED").accepted()).isFalse();
        assertThat(facts.get("IT_NOT_ACCEPTED").usable()).isFalse();

        assertThat(db.directory.lookup(List.of())).isEmpty();
        assertThat(db.directory.lookup(null)).isEmpty();
    }

    @Test
    void 整棵树_大类按排序号_品名按排序号_归口项在最后_带着模板() {
        List<CategoryNode> nodes = db.directory.tree().categories();

        assertThat(nodes).extracting(n -> n.category().code()).containsExactly("IT_DISABLED", "CONSTRUCTION_STEEL",
                "HOT_ROLLED_COIL", "MEDIUM_PLATE", "COLD_ROLLED_COATED", "PIPE", "SECTION_STEEL", "SPECIAL_STEEL",
                "STAINLESS_STEEL", "AUX_MATERIAL", "IT_NOT_ACCEPTED");
        CategoryNode construction = nodes.get(1);
        assertThat(construction.products()).extracting(p -> p.product().name())
                .containsExactly("螺纹钢", "盘螺", "高线", "其他品名");
        assertThat(construction.products()).extracting(p -> p.template().code())
                .containsExactly("CONSTRUCTION", "CONSTRUCTION", "CONSTRUCTION", "OTHER");
        // 大类用到的模板不算归口项的；当前深度是启用的品名里最浅的，不算归口项
        assertThat(construction.templateCodes()).containsExactly("CONSTRUCTION");
        assertThat(construction.depth()).contains(4);
        CategoryNode section = nodes.get(6);
        assertThat(section.products().get(0).product().dim2Type()).isEqualTo(Product.Dim2Type.NEG_TOLERANCE);
        assertThat(section.products().get(1).product().kgBasis()).isEqualTo(Product.KgBasis.PER_METER);
        // 不锈钢：L2 的那个品名停用了，当前深度看剩下的那个 L3 的
        CategoryNode stainless = nodes.get(8);
        assertThat(stainless.products()).hasSize(3);
        assertThat(stainless.depth()).contains(3);
        // 没有品名的大类：没有当前深度
        assertThat(nodes.get(0).products()).isEmpty();
        assertThat(nodes.get(0).depth()).isEmpty();
        assertThat(nodes.get(0).templateCodes()).isEmpty();
    }

    @Test
    void 一个品名_模板决定它用哪些统计维度_顺序_是否必填() {
        ProductInfo plate = db.directory.product(700201).orElseThrow();

        assertThat(plate.product().name()).isEqualTo("热轧卷板");
        assertThat(plate.category().code()).isEqualTo("HOT_ROLLED_COIL");
        assertThat(plate.template().code()).isEqualTo("PLATE");
        assertThat(plate.template().dims()).extracting(DimensionTemplate.Dim::seq, DimensionTemplate.Dim::dimCode,
                DimensionTemplate.Dim::required).containsExactly(
                org.assertj.core.groups.Tuple.tuple(1, "THICKNESS", true),
                org.assertj.core.groups.Tuple.tuple(2, "WIDTH", true));
        assertThat(db.directory.product(9_540_000_000_009L)).isEmpty();
        assertThat(db.directory.templates()).hasSize(5);
    }

    @Test
    void 上传的数量单位_相同_可换算_对不上拒收_按吨位的不适用() {
        assertThat(db.directory.matchUnit(700901, "个").orElseThrow().kind()).isEqualTo(UnitMatch.Kind.SAME);
        UnitMatch convertible = db.directory.matchUnit(700901, " 枚 ").orElseThrow();
        assertThat(convertible.kind()).isEqualTo(UnitMatch.Kind.CONVERTIBLE);
        assertThat(convertible.factor()).isEqualByComparingTo("1");
        // 脚手架扣件的标准单位是“套”，没有可换算的单位：“个”对不上（MD-22：拒收）
        assertThat(db.directory.matchUnit(700902, "个").orElseThrow().kind()).isEqualTo(UnitMatch.Kind.MISMATCH);
        assertThat(db.directory.matchUnit(700101, "件").orElseThrow().kind())
                .isEqualTo(UnitMatch.Kind.NOT_APPLICABLE);
        assertThat(db.directory.matchUnit(9_540_000_000_009L, "个")).isEmpty();
    }

    @Test
    void 页面的品名详情_带换算关系和兼容性规则_不存在的报品名不存在() {
        ProductDetail sleeve = db.admins.product(700901);

        assertThat(sleeve.info().product().quantityUnit()).isEqualTo("个");
        assertThat(sleeve.conversions()).extracting(UnitConversion::uploadUnit).containsExactly("只", "枚");
        assertThat(db.admins.product(700101).compatRules()).extracting(CompatRule::materialCode)
                .containsExactly("HRB400E", "HRB500E");
        assertThat(db.admins.product(700199).compatRules()).isEmpty();

        assertThatThrownBy(() -> db.admins.product(9_540_000_000_009L)).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CategoryErrorCode.PRODUCT_NOT_FOUND));
    }
}
