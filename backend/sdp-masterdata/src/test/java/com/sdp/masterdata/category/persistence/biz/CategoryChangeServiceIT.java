package com.sdp.masterdata.category.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.id.IdGenerator;
import com.sdp.masterdata.category.Category;
import com.sdp.masterdata.category.CategoryChange;
import com.sdp.masterdata.category.CategoryChange.ChangeAcceptance;
import com.sdp.masterdata.category.CategoryChange.CompatSpec;
import com.sdp.masterdata.category.CategoryChange.CreateCategory;
import com.sdp.masterdata.category.CategoryChange.CreateProduct;
import com.sdp.masterdata.category.CategoryChange.MoveProduct;
import com.sdp.masterdata.category.CategoryChange.SaveCompatRules;
import com.sdp.masterdata.category.CategoryChange.UpdateCategory;
import com.sdp.masterdata.category.CategoryChange.UpdateProduct;
import com.sdp.masterdata.category.CategoryChangeLogEntry;
import com.sdp.masterdata.category.CategoryChangeLogEntry.Action;
import com.sdp.masterdata.category.CategoryChangeLogEntry.ObjectType;
import com.sdp.masterdata.category.CategoryChangeService;
import com.sdp.masterdata.category.CategoryChangeService.Outcome;
import com.sdp.masterdata.category.CategoryErrorCode;
import com.sdp.masterdata.category.CategoryEvent;
import com.sdp.masterdata.category.CategoryRules;
import com.sdp.masterdata.category.CategoryStatus;
import com.sdp.masterdata.category.CompatRule;
import com.sdp.masterdata.category.CompatRule.Handling;
import com.sdp.masterdata.category.CompatRule.Verdict;
import com.sdp.masterdata.category.DimensionTemplate;
import com.sdp.masterdata.category.MeasureType;
import com.sdp.masterdata.category.Product;
import com.sdp.masterdata.category.UnitConversion;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 品类树的七种改动：校验、生效、留痕、事件，连真的 TiDB。
 * 表是照迁移脚本建的临时表（it_cat_chg_ 开头），每个用例开始前恢复成迁移脚本里的初始数据；被测的组件用 sdp_biz 账号。
 */
@SdpIntegrationTest
class CategoryChangeServiceIT {

    private static final long CONSTRUCTION_STEEL = 7001;
    private static final long HOT_ROLLED_COIL = 7002;
    private static final long SECTION_STEEL = 7006;
    private static final long AUX = 7009;
    private static final long REBAR = 700101;
    private static final long COILED_REBAR = 700102;
    private static final long REBAR_LONG_TAIL = 700199;
    private static final long H_BEAM = 700601;
    private static final long I_BEAM = 700602;
    private static final long SLEEVE = 700901;
    private static final long FASTENER = 700902;
    private static final long TEMPLATE_OTHER = 7105;
    private static final long TEMPLATE_SECTION = 7104;

    private static CategoryItDb db;
    private static CategoryChangeService service;
    private static List<String> seed;

    @BeforeAll
    static void createTables() {
        db = new CategoryItDb("chg");
        db.create();
        seed = db.seedStatements();
        service = db.changes;
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    @BeforeEach
    void restore() {
        for (String table : List.of("md_category", "md_product", "md_product_config", "md_product_unit_conv",
                "md_product_compat", "md_dimension_template", "md_dimension_template_dim", "md_category_change_log")) {
            db.admin.update("DELETE FROM " + db.itName(table));
        }
        seed.forEach(db.admin::execute);
        db.audit.clear();
        db.events.clear();
        db.unknownMaterials.clear();
        CategoryItDb.login();
    }

    @AfterEach
    void logout() {
        CategoryItDb.logout();
    }

    private static void assertRejected(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(expected));
    }

    private static Outcome apply(CategoryChange change) {
        return service.apply(change, CategoryItDb.context("MC-IT-1"));
    }

    private static List<CategoryChangeLogEntry> logs() {
        return db.changeLogs.page(null, 100).items();
    }

    private static Product product(long id) {
        return db.store.findProduct(id).orElseThrow();
    }

    private static Category category(long id) {
        return db.store.findCategory(id).orElseThrow();
    }

    /** 被拒绝的改动：校验和生效都报同一个错，什么都没写，审计里没有“成功”。 */
    private static void assertNothingHappens(CategoryChange change, ErrorCode expected) {
        int categories = db.count("md_category");
        int products = db.count("md_product");
        int logs = db.count("md_category_change_log");
        db.audit.clear();
        db.events.clear();

        assertRejected(() -> service.check(change), expected);
        assertRejected(() -> apply(change), expected);

        assertThat(db.count("md_category")).isEqualTo(categories);
        assertThat(db.count("md_product")).isEqualTo(products);
        assertThat(db.count("md_category_change_log")).isEqualTo(logs);
        assertThat(db.audit.rows()).isEmpty();
        assertThat(db.events).isEmpty();
    }

    // ---------------------------------------------------------------- 初始数据

    @Test
    void 初始数据_九个大类_每个大类恰好一个其他品名归口_归口项的口径一致() {
        List<Category> categories = db.store.allCategories();
        List<Product> products = db.store.allProducts();

        assertThat(categories).extracting(Category::code).containsExactly("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL",
                "MEDIUM_PLATE", "COLD_ROLLED_COATED", "PIPE", "SECTION_STEEL", "SPECIAL_STEEL", "STAINLESS_STEEL",
                "AUX_MATERIAL");
        assertThat(categories).allSatisfy(c -> {
            assertThat(CategoryRules.isCategoryCode(c.code())).isTrue();
            assertThat(c.enabled()).isTrue();
            assertThat(c.accepted()).isTrue();
            // 钢材只能按吨位（MD-18）
            assertThat(c.steel() && c.measureType() != MeasureType.TONNAGE).isFalse();
            List<Product> longTails = products.stream()
                    .filter(p -> p.categoryId() == c.categoryId() && p.longTail()).toList();
            assertThat(longTails).as(c.name() + " 的归口项").hasSize(1);
            Product longTail = longTails.get(0);
            assertThat(longTail.name()).isEqualTo(CategoryRules.LONG_TAIL_NAME);
            assertThat(longTail.depth()).isEqualTo(CategoryRules.LONG_TAIL_DEPTH);
            assertThat(longTail.templateId()).isEqualTo(TEMPLATE_OTHER);
            assertThat(longTail.quantityUnit()).isNull();
        });
        assertThat(categories.stream().filter(Category::steel)).hasSize(8);
        assertThat(products).hasSize(38);
        // 按数量计量的品名都有标准数量单位，按吨位的都没有（MD-22）；深度都在 2 到 5
        Map<Long, Category> byId = new java.util.HashMap<>();
        categories.forEach(c -> byId.put(c.categoryId(), c));
        assertThat(products.stream().filter(p -> !p.longTail())).allSatisfy(p -> {
            boolean quantity = byId.get(p.categoryId()).measureType() == MeasureType.QUANTITY;
            assertThat(p.quantityUnit() != null).as(p.name()).isEqualTo(quantity);
            assertThat(p.depth()).isBetween(CategoryRules.INITIAL_DEPTH, CategoryRules.MAX_DEPTH);
            // 第二维度只配在型材模板的品名上
            assertThat(p.dim2Type() != null).as(p.name()).isEqualTo(p.templateId() == TEMPLATE_SECTION);
        });
        // 初始的兼容性规则都过得了保存时的规则
        for (Product p : products) {
            List<CompatSpec> specs = db.store.compatRulesOf(p.productId()).stream()
                    .map(r -> new CompatSpec(r.materialCode(), r.verdict(), r.specRange(), r.handling())).toList();
            assertThat(CategoryRules.compatRules(specs)).isEqualTo(specs);
        }
        assertThat(db.count("md_product_compat")).isEqualTo(47);
    }

    @Test
    void 初始数据_五个模板和各自的维度槽位() {
        List<DimensionTemplate> templates = db.store.templates();

        assertThat(templates).extracting(DimensionTemplate::code).containsExactly("CONSTRUCTION", "PLATE", "PIPE",
                "SECTION", "OTHER");
        assertThat(templates).extracting(DimensionTemplate::allowsQuantity).containsExactly(false, false, false,
                false, true);
        assertThat(templates.get(1).dims()).extracting(DimensionTemplate.Dim::dimCode)
                .containsExactly("THICKNESS", "WIDTH");
        assertThat(templates.get(3).dims()).extracting(DimensionTemplate.Dim::dimCode).containsExactly("SPEC", "DIM2");
        assertThat(templates).allSatisfy(t -> assertThat(t.dims()).isNotEmpty()
                .allSatisfy(d -> assertThat(d.required()).isTrue()));
    }

    // ---------------------------------------------------------------- 新增大类

    @Test
    void 新增大类_同时建好归口项_留痕_记日志_发事件() {
        Outcome outcome = apply(new CreateCategory("IT_WIRE_ROPE", " 钢丝  绳 ", false, MeasureType.QUANTITY, true, 3,
                null));

        Category created = category(outcome.categoryId());
        assertThat(created.code()).isEqualTo("IT_WIRE_ROPE");
        assertThat(created.name()).isEqualTo("钢丝 绳");
        assertThat(created.steel()).isFalse();
        assertThat(created.measureType()).isEqualTo(MeasureType.QUANTITY);
        assertThat(created.accepted()).isTrue();
        assertThat(created.targetDepth()).isEqualTo(3);
        assertThat(created.sortNo()).isEqualTo(100);
        assertThat(created.status()).isEqualTo(CategoryStatus.ENABLED);

        List<Product> products = db.store.productsOf(created.categoryId());
        assertThat(products).hasSize(1);
        assertThat(products.get(0).longTail()).isTrue();
        assertThat(products.get(0).name()).isEqualTo("其他品名");
        assertThat(products.get(0).depth()).isEqualTo(1);
        assertThat(products.get(0).templateId()).isEqualTo(TEMPLATE_OTHER);
        assertThat(db.store.findProductByNameKey(JdbcCategoryStore.longTailKey(created.categoryId()))).isPresent();

        assertThat(db.audit.of(AuditAction.MASTER_DATA_CHANGE)).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        assertThat(db.lastAudit().objectType()).isEqualTo("CATEGORY");
        assertThat(db.lastAudit().objectId()).isEqualTo(Long.toString(created.categoryId()));
        assertThat(db.lastAudit().refNo()).isEqualTo("MC-IT-1");
        assertThat(db.lastAudit().reason()).isEqualTo("集成测试的变更原因");
        assertThat(db.lastAudit().after().asMap()).containsEntry("编码", "IT_WIRE_ROPE")
                .containsEntry("计量类型", "QUANTITY").containsEntry("在不在受理范围内", "是");

        CategoryChangeLogEntry log = logs().get(0);
        assertThat(log.objectType()).isEqualTo(ObjectType.CATEGORY);
        assertThat(log.objectId()).isEqualTo(Long.toString(created.categoryId()));
        assertThat(log.action()).isEqualTo(Action.CREATE);
        assertThat(log.content()).contains("钢丝 绳").contains("IT_WIRE_ROPE").contains("按数量");
        assertThat(log.changeRef()).isEqualTo("MC-IT-1");
        assertThat(log.impact()).isEqualTo("影响评估：没有影响");
        assertThat(log.operatorName()).isEqualTo("集成测试");
        assertThat(log.occurredAt()).isNotNull();

        assertThat(db.events).containsExactly(
                new CategoryEvent.CategoryChanged(created.categoryId(), "IT_WIRE_ROPE", Action.CREATE),
                new CategoryEvent.AcceptanceChanged(List.of("IT_WIRE_ROPE"), List.of()));
    }

    @Test
    void 新增大类_不在受理范围内的不发受理范围的事件_排序号可以指定() {
        Outcome outcome = apply(new CreateCategory("IT_CEMENT", "水泥", false, MeasureType.TONNAGE, false, 2, 15));

        assertThat(category(outcome.categoryId()).accepted()).isFalse();
        assertThat(category(outcome.categoryId()).sortNo()).isEqualTo(15);
        assertThat(db.events(CategoryEvent.AcceptanceChanged.class)).isEmpty();
        assertThat(db.events(CategoryEvent.CategoryChanged.class)).hasSize(1);
        assertThat(db.directory.lookup(List.of("IT_CEMENT")).get("IT_CEMENT").usable()).isFalse();
    }

    @Test
    void 新增大类_不允许的_编码或名称重复_钢材按数量_写法不对() {
        assertNothingHappens(new CreateCategory("PIPE", "新的管材", true, MeasureType.TONNAGE, true, 4, null),
                CategoryErrorCode.CATEGORY_CONFLICT);
        assertNothingHappens(new CreateCategory("IT_PIPE", "管材", true, MeasureType.TONNAGE, true, 4, null),
                CategoryErrorCode.CATEGORY_CONFLICT);
        assertNothingHappens(new CreateCategory("IT_STEEL", "按数量的钢材", true, MeasureType.QUANTITY, true, 4, null),
                CategoryErrorCode.MEASURE_RULE_VIOLATED);
        assertNothingHappens(new CreateCategory("it_steel", "小写编码", true, MeasureType.TONNAGE, true, 4, null),
                CategoryErrorCode.CHANGE_INVALID);
        assertNothingHappens(new CreateCategory("IT_STEEL", " ", true, MeasureType.TONNAGE, true, 4, null),
                CategoryErrorCode.CHANGE_INVALID);
        assertNothingHappens(new CreateCategory("IT_STEEL", "深度不对", true, MeasureType.TONNAGE, true, 1, null),
                CategoryErrorCode.CHANGE_INVALID);
        assertNothingHappens(new CreateCategory("IT_STEEL", "排序不对", true, MeasureType.TONNAGE, true, 4, -1),
                CategoryErrorCode.CHANGE_INVALID);
    }

    @Test
    void 校验不改任何东西() {
        service.check(new CreateCategory("IT_WIRE_ROPE", "钢丝绳", false, MeasureType.QUANTITY, true, 3, null));
        service.check(UpdateProduct.rename(REBAR, "螺纹钢筋"));

        assertThat(db.count("md_category")).isEqualTo(9);
        assertThat(product(REBAR).name()).isEqualTo("螺纹钢");
        assertThat(logs()).isEmpty();
        assertThat(db.audit.rows()).isEmpty();
        assertThat(db.events).isEmpty();
    }

    // ---------------------------------------------------------------- 修改大类

    @Test
    void 修改大类_改名_改目标深度_改排序号() {
        apply(new UpdateCategory(HOT_ROLLED_COIL, "热轧板卷带", 5, 25, null));

        Category now = category(HOT_ROLLED_COIL);
        assertThat(now.name()).isEqualTo("热轧板卷带");
        assertThat(now.targetDepth()).isEqualTo(5);
        assertThat(now.sortNo()).isEqualTo(25);
        assertThat(now.code()).isEqualTo("HOT_ROLLED_COIL");
        assertThat(now.rowVersion()).isEqualTo(1);
        assertThat(logs().get(0).action()).isEqualTo(Action.UPDATE);
        assertThat(logs().get(0).content()).contains("“热轧板卷” → “热轧板卷带”").contains("L4 → L5");
        assertThat(db.lastAudit().before().asMap()).containsEntry("名称", "热轧板卷").containsEntry("目标深度", "4");
        assertThat(db.lastAudit().after().asMap()).containsEntry("名称", "热轧板卷带").containsEntry("目标深度", "5");
        assertThat(db.events).containsExactly(
                new CategoryEvent.CategoryChanged(HOT_ROLLED_COIL, "HOT_ROLLED_COIL", Action.UPDATE));
    }

    @Test
    void 修改大类_停用和启用_只有这两个状态来回() {
        apply(new UpdateCategory(AUX, null, null, null, CategoryStatus.DISABLED));

        assertThat(category(AUX).status()).isEqualTo(CategoryStatus.DISABLED);
        assertThat(logs().get(0).action()).isEqualTo(Action.DISABLE);
        // 停用的大类：查询入口说“存在、没有启用”；受理与否的标记不动
        var facts = db.directory.lookup(List.of("AUX_MATERIAL")).get("AUX_MATERIAL");
        assertThat(facts.enabled()).isFalse();
        assertThat(facts.accepted()).isTrue();
        assertThat(facts.usable()).isFalse();
        // 已经停用再停用：没有变化
        assertNothingHappens(new UpdateCategory(AUX, null, null, null, CategoryStatus.DISABLED),
                CategoryErrorCode.NO_CHANGE);

        apply(new UpdateCategory(AUX, null, null, null, CategoryStatus.ENABLED));

        assertThat(category(AUX).status()).isEqualTo(CategoryStatus.ENABLED);
        assertThat(logs().get(0).action()).isEqualTo(Action.ENABLE);
        assertThat(db.events(CategoryEvent.CategoryChanged.class)).extracting(CategoryEvent.CategoryChanged::action)
                .containsExactly(Action.ENABLE);
    }

    @Test
    void 修改大类_不允许的_不存在_没有变化_和别的大类重名() {
        assertNothingHappens(new UpdateCategory(9_540_000_001L, "不存在", null, null, null),
                CategoryErrorCode.CATEGORY_NOT_FOUND);
        assertNothingHappens(new UpdateCategory(HOT_ROLLED_COIL, null, null, null, null), CategoryErrorCode.NO_CHANGE);
        assertNothingHappens(new UpdateCategory(HOT_ROLLED_COIL, "热轧板卷", 4, 20, CategoryStatus.ENABLED),
                CategoryErrorCode.NO_CHANGE);
        assertNothingHappens(new UpdateCategory(HOT_ROLLED_COIL, "管材", null, null, null),
                CategoryErrorCode.CATEGORY_CONFLICT);
        assertNothingHappens(new UpdateCategory(HOT_ROLLED_COIL, null, 6, null, null),
                CategoryErrorCode.CHANGE_INVALID);
    }

    // ---------------------------------------------------------------- 受理范围

    @Test
    void 调整受理范围_移出再纳入_各记一条日志_发一个事件() {
        apply(new ChangeAcceptance(Map.of("AUX_MATERIAL", false, "STAINLESS_STEEL", false, "PIPE", true)));

        assertThat(category(AUX).accepted()).isFalse();
        assertThat(category(7008).accepted()).isFalse();
        assertThat(category(7005).accepted()).isTrue();
        assertThat(category(7005).rowVersion()).isZero();
        assertThat(logs()).extracting(CategoryChangeLogEntry::action).containsExactly(Action.UNACCEPT, Action.UNACCEPT);
        assertThat(db.events).containsExactly(new CategoryEvent.AcceptanceChanged(List.of(),
                List.of("AUX_MATERIAL", "STAINLESS_STEEL")));
        assertThat(db.lastAudit().objectType()).isEqualTo("CATEGORY_SCOPE");
        assertThat(db.lastAudit().after().asMap()).containsEntry("移出受理范围", "AUX_MATERIAL,STAINLESS_STEEL");
        var facts = db.directory.lookup(List.of("AUX_MATERIAL", "PIPE"));
        assertThat(facts.get("AUX_MATERIAL").accepted()).isFalse();
        assertThat(facts.get("AUX_MATERIAL").enabled()).isTrue();
        assertThat(facts.get("PIPE").usable()).isTrue();

        db.events.clear();
        apply(new ChangeAcceptance(Map.of("AUX_MATERIAL", true)));

        assertThat(category(AUX).accepted()).isTrue();
        assertThat(logs().get(0).action()).isEqualTo(Action.ACCEPT);
        assertThat(logs().get(0).content()).isEqualTo("“配套辅材”纳入受理范围");
        // K 线“通知登记意向的企业”听的就是这个事件
        assertThat(db.events).containsExactly(new CategoryEvent.AcceptanceChanged(List.of("AUX_MATERIAL"), List.of()));
    }

    @Test
    void 调整受理范围_不允许的_有不存在的编码_没有变化() {
        assertNothingHappens(new ChangeAcceptance(Map.of("PIPE", false, "IT_NOT_THERE", true)),
                CategoryErrorCode.CATEGORY_NOT_FOUND);
        assertThat(category(7005).accepted()).isTrue();
        assertNothingHappens(new ChangeAcceptance(Map.of("PIPE", true)), CategoryErrorCode.NO_CHANGE);
        assertNothingHappens(new ChangeAcceptance(Map.of()), CategoryErrorCode.NO_CHANGE);
    }

    // ---------------------------------------------------------------- 新增品名

    @Test
    void 新增品名_参照同大类的品名_模板照它的_深度从品名级起_排在归口项前面() {
        Outcome outcome = apply(new CreateProduct(CONSTRUCTION_STEEL, " 精轧螺纹钢 ", REBAR, null, null, null));

        Product created = product(outcome.productId());
        assertThat(created.name()).isEqualTo("精轧螺纹钢");
        assertThat(created.categoryId()).isEqualTo(CONSTRUCTION_STEEL);
        assertThat(created.templateId()).isEqualTo(product(REBAR).templateId());
        assertThat(created.depth()).isEqualTo(2);
        assertThat(created.longTail()).isFalse();
        assertThat(created.quantityUnit()).isNull();
        assertThat(created.dim2Type()).isNull();
        assertThat(created.status()).isEqualTo(CategoryStatus.ENABLED);
        List<Product> siblings = db.store.productsOf(CONSTRUCTION_STEEL);
        assertThat(siblings).extracting(Product::name).containsExactly("螺纹钢", "盘螺", "高线", "精轧螺纹钢", "其他品名");

        assertThat(logs().get(0).objectType()).isEqualTo(ObjectType.PRODUCT);
        assertThat(logs().get(0).action()).isEqualTo(Action.CREATE);
        assertThat(logs().get(0).content()).contains("精轧螺纹钢").contains("建筑钢材").contains("参照“螺纹钢”");
        assertThat(db.lastAudit().objectType()).isEqualTo("CATEGORY_PRODUCT");
        assertThat(db.lastAudit().after().asMap()).containsEntry("模板", "CONSTRUCTION")
                .containsEntry("计量类型", "TONNAGE").containsEntry("标准化深度", "2");
        assertThat(db.events).containsExactly(
                new CategoryEvent.ProductChanged(created.productId(), "CONSTRUCTION_STEEL", Action.CREATE));
    }

    @Test
    void 新增品名_按数量计量的_要有标准数量单位_换算关系一起存_审计里照原样记() {
        Outcome outcome = apply(new CreateProduct(AUX, "地脚螺栓", null, "OTHER", "套",
                List.of(new UnitConversion("箱", new BigDecimal("50")), new UnitConversion("件", BigDecimal.ONE))));

        Product created = product(outcome.productId());
        assertThat(created.quantityUnit()).isEqualTo("套");
        assertThat(created.templateId()).isEqualTo(TEMPLATE_OTHER);
        assertThat(db.store.conversionsOf(created.productId())).extracting(UnitConversion::uploadUnit)
                .containsExactly("件", "箱");
        // 平台自己定的主数据配置，名字里带“数量”也照原样记，不屏蔽
        assertThat(db.lastAudit().after().asMap()).containsEntry("标准数量单位", "套")
                .containsEntry("可换算的上传单位", "件=1套、箱=50套");
        assertThat(db.audit.text()).doesNotContain(AuditValues.MASKED);
        assertThat(db.directory.matchUnit(created.productId(), "箱").orElseThrow().factor())
                .isEqualByComparingTo("50");

        // 参照品名时，没给单位就用参照品名的
        Outcome second = apply(new CreateProduct(AUX, "直螺纹套筒", SLEEVE, null, null, null));
        assertThat(product(second.productId()).quantityUnit()).isEqualTo("个");
    }

    @Test
    void 新增品名_不允许的() {
        // 全平台不重名：别的大类里有也不行
        assertNothingHappens(new CreateProduct(HOT_ROLLED_COIL, "螺纹钢", null, "PLATE", null, null),
                CategoryErrorCode.PRODUCT_NAME_CONFLICT);
        assertNothingHappens(new CreateProduct(HOT_ROLLED_COIL, "其他品名", null, "PLATE", null, null),
                CategoryErrorCode.LONG_TAIL_PROTECTED);
        assertNothingHappens(new CreateProduct(9_540_000_001L, "新品名", null, "PLATE", null, null),
                CategoryErrorCode.CATEGORY_NOT_FOUND);
        // 参照品名和模板编码：都给、都不给
        assertNothingHappens(new CreateProduct(CONSTRUCTION_STEEL, "新品名", REBAR, "CONSTRUCTION", null, null),
                CategoryErrorCode.CHANGE_INVALID);
        assertNothingHappens(new CreateProduct(CONSTRUCTION_STEEL, "新品名", null, null, null, null),
                CategoryErrorCode.CHANGE_INVALID);
        // 参照品名：别的大类的、不存在的、归口项
        assertNothingHappens(new CreateProduct(CONSTRUCTION_STEEL, "新品名", H_BEAM, null, null, null),
                CategoryErrorCode.PRODUCT_NOT_FOUND);
        assertNothingHappens(new CreateProduct(CONSTRUCTION_STEEL, "新品名", 9_540_000_001L, null, null, null),
                CategoryErrorCode.PRODUCT_NOT_FOUND);
        assertNothingHappens(new CreateProduct(CONSTRUCTION_STEEL, "新品名", REBAR_LONG_TAIL, null, null, null),
                CategoryErrorCode.LONG_TAIL_PROTECTED);
        // 模板：不存在的；按数量计量的大类只能用“其他”模板
        assertNothingHappens(new CreateProduct(CONSTRUCTION_STEEL, "新品名", null, "NO_SUCH", null, null),
                CategoryErrorCode.TEMPLATE_NOT_USABLE);
        assertNothingHappens(new CreateProduct(AUX, "新品名", null, "CONSTRUCTION", "个", null),
                CategoryErrorCode.TEMPLATE_NOT_USABLE);
        // 计量：按数量的没有单位；按吨位的带了单位、带了换算
        assertNothingHappens(new CreateProduct(AUX, "新品名", null, "OTHER", null, null),
                CategoryErrorCode.MEASURE_RULE_VIOLATED);
        assertNothingHappens(new CreateProduct(CONSTRUCTION_STEEL, "新品名", null, "CONSTRUCTION", "吨", null),
                CategoryErrorCode.MEASURE_RULE_VIOLATED);
        assertNothingHappens(new CreateProduct(CONSTRUCTION_STEEL, "新品名", null, "CONSTRUCTION", null,
                List.of(new UnitConversion("件", BigDecimal.ONE))), CategoryErrorCode.MEASURE_RULE_VIOLATED);
        assertNothingHappens(new CreateProduct(AUX, "新品名", null, "OTHER", "个",
                List.of(new UnitConversion("个", BigDecimal.ONE))), CategoryErrorCode.MEASURE_RULE_VIOLATED);
    }

    @Test
    void 新增品名_大类停用了不行_停用的品名也占着名字() {
        apply(new UpdateCategory(AUX, null, null, null, CategoryStatus.DISABLED));
        assertNothingHappens(new CreateProduct(AUX, "新品名", null, "OTHER", "个", null),
                CategoryErrorCode.CATEGORY_DISABLED);

        apply(UpdateProduct.status(COILED_REBAR, CategoryStatus.DISABLED));
        assertNothingHappens(new CreateProduct(CONSTRUCTION_STEEL, "盘螺", REBAR, null, null, null),
                CategoryErrorCode.PRODUCT_NAME_CONFLICT);
    }

    // ---------------------------------------------------------------- 修改品名

    @Test
    void 修改品名_改名() {
        apply(UpdateProduct.rename(REBAR, "螺纹钢筋"));

        assertThat(product(REBAR).name()).isEqualTo("螺纹钢筋");
        assertThat(product(REBAR).rowVersion()).isEqualTo(1);
        assertThat(db.store.findProductByNameKey("螺纹钢筋")).isPresent();
        assertThat(db.store.findProductByNameKey("螺纹钢")).isEmpty();
        assertThat(logs().get(0).action()).isEqualTo(Action.UPDATE);
        assertThat(logs().get(0).objectName()).isEqualTo("螺纹钢筋");
        assertThat(logs().get(0).content()).isEqualTo("建筑钢材 › 螺纹钢：名称：“螺纹钢” → “螺纹钢筋”");
        assertThat(db.events).containsExactly(new CategoryEvent.ProductChanged(REBAR, "CONSTRUCTION_STEEL",
                Action.UPDATE));

        assertNothingHappens(UpdateProduct.rename(REBAR, "盘螺"), CategoryErrorCode.PRODUCT_NAME_CONFLICT);
        assertNothingHappens(UpdateProduct.rename(REBAR, "螺纹钢筋"), CategoryErrorCode.NO_CHANGE);
        assertNothingHappens(UpdateProduct.rename(REBAR, "其他品名"), CategoryErrorCode.LONG_TAIL_PROTECTED);
        assertNothingHappens(UpdateProduct.rename(9_540_000_001L, "不存在"), CategoryErrorCode.PRODUCT_NOT_FOUND);
    }

    @Test
    void 修改品名_标准化深度一次升一级_不能降_不能跳_最高到单规格() {
        // 初始数据里不锈钢冷轧卷板是 L2
        long stainless = 700801;
        assertThat(product(stainless).depth()).isEqualTo(2);

        apply(UpdateProduct.depth(stainless, 3));

        assertThat(product(stainless).depth()).isEqualTo(3);
        assertThat(logs().get(0).content()).contains("标准化深度：L2 → L3");
        assertThat(db.lastAudit().before().asMap()).containsEntry("标准化深度", "2");
        assertThat(db.lastAudit().after().asMap()).containsEntry("标准化深度", "3");

        assertNothingHappens(UpdateProduct.depth(stainless, 2), CategoryErrorCode.DEPTH_STEP_INVALID);
        assertNothingHappens(UpdateProduct.depth(stainless, 1), CategoryErrorCode.DEPTH_STEP_INVALID);
        assertNothingHappens(UpdateProduct.depth(stainless, 5), CategoryErrorCode.DEPTH_STEP_INVALID);
        // 和现在一样：不算提升，也没有别的变化
        assertNothingHappens(UpdateProduct.depth(stainless, 3), CategoryErrorCode.NO_CHANGE);

        apply(UpdateProduct.depth(stainless, 4));
        apply(UpdateProduct.depth(stainless, 5));
        assertThat(product(stainless).depth()).isEqualTo(5);
        assertNothingHappens(UpdateProduct.depth(stainless, 6), CategoryErrorCode.DEPTH_STEP_INVALID);
    }

    @Test
    void 修改品名_型材的第二维度_公斤段和负差段二选一_只有型材模板能配() {
        assertThat(product(H_BEAM).dim2Type()).isEqualTo(Product.Dim2Type.NEG_TOLERANCE);

        apply(UpdateProduct.dim2(H_BEAM, Product.Dim2Type.KG, null));

        assertThat(product(H_BEAM).dim2Type()).isEqualTo(Product.Dim2Type.KG);
        assertThat(product(H_BEAM).kgBasis()).isEqualTo(Product.KgBasis.PER_METER);
        assertThat(logs().get(0).content()).contains("第二维度：负差段 → 公斤段（每米重量）").contains("历史数据不按新类型重算");

        apply(UpdateProduct.dim2(H_BEAM, Product.Dim2Type.KG, Product.KgBasis.PER_PIECE));
        assertThat(product(H_BEAM).kgBasis()).isEqualTo(Product.KgBasis.PER_PIECE);

        apply(UpdateProduct.dim2(H_BEAM, Product.Dim2Type.NEG_TOLERANCE, null));
        assertThat(product(H_BEAM).dim2Type()).isEqualTo(Product.Dim2Type.NEG_TOLERANCE);
        assertThat(product(H_BEAM).kgBasis()).isNull();

        assertNothingHappens(UpdateProduct.dim2(REBAR, Product.Dim2Type.KG, null),
                CategoryErrorCode.DIM2_NOT_APPLICABLE);
        assertNothingHappens(UpdateProduct.dim2(H_BEAM, Product.Dim2Type.NEG_TOLERANCE, Product.KgBasis.PER_METER),
                CategoryErrorCode.CHANGE_INVALID);
        assertNothingHappens(UpdateProduct.dim2(H_BEAM, Product.Dim2Type.NEG_TOLERANCE, null),
                CategoryErrorCode.NO_CHANGE);
    }

    @Test
    void 修改品名_改模板_从型材改走时第二维度跟着清掉() {
        apply(UpdateProduct.template(I_BEAM, "OTHER"));

        Product now = product(I_BEAM);
        assertThat(now.templateId()).isEqualTo(TEMPLATE_OTHER);
        assertThat(now.dim2Type()).isNull();
        assertThat(now.kgBasis()).isNull();
        assertThat(logs().get(0).content()).contains("模板：型材 → 其他品类").contains("第二维度：公斤段（每米重量） → 没有配置");

        assertNothingHappens(UpdateProduct.template(I_BEAM, "NO_SUCH"), CategoryErrorCode.TEMPLATE_NOT_USABLE);
        assertNothingHappens(UpdateProduct.template(SLEEVE, "PIPE"), CategoryErrorCode.TEMPLATE_NOT_USABLE);
        assertNothingHappens(UpdateProduct.template(I_BEAM, "OTHER"), CategoryErrorCode.NO_CHANGE);
    }

    @Test
    void 修改品名_标准数量单位和换算关系_整个换掉_按吨位的品名不能有() {
        apply(UpdateProduct.quantity(SLEEVE, "只", List.of(new UnitConversion("个", BigDecimal.ONE),
                new UnitConversion("箱", new BigDecimal("200")))));

        assertThat(product(SLEEVE).quantityUnit()).isEqualTo("只");
        assertThat(db.store.conversionsOf(SLEEVE)).containsExactly(new UnitConversion("个", new BigDecimal("1.000000")),
                new UnitConversion("箱", new BigDecimal("200.000000")));
        assertThat(logs().get(0).content()).contains("标准数量单位：个 → 只").contains("个=1只、箱=200只");

        // 只换换算关系：品名这一行别的列没变，版本号也要加
        int version = product(FASTENER).rowVersion();
        apply(UpdateProduct.quantity(FASTENER, "套", List.of(new UnitConversion("副", BigDecimal.ONE))));
        assertThat(product(FASTENER).rowVersion()).isEqualTo(version + 1);
        assertThat(db.store.conversionsOf(FASTENER)).extracting(UnitConversion::uploadUnit).containsExactly("副");

        assertNothingHappens(UpdateProduct.quantity(REBAR, "件", null), CategoryErrorCode.MEASURE_RULE_VIOLATED);
        assertNothingHappens(UpdateProduct.quantity(SLEEVE, null, null), CategoryErrorCode.MEASURE_RULE_VIOLATED);
        assertNothingHappens(UpdateProduct.quantity(SLEEVE, "只", List.of(new UnitConversion("只", BigDecimal.ONE))),
                CategoryErrorCode.MEASURE_RULE_VIOLATED);
        assertNothingHappens(UpdateProduct.quantity(FASTENER, "套", List.of(new UnitConversion("副", BigDecimal.ONE))),
                CategoryErrorCode.NO_CHANGE);
    }

    @Test
    void 修改品名_停用和启用_停用的品名不算进大类的当前深度() {
        apply(UpdateProduct.status(REBAR, CategoryStatus.DISABLED));

        assertThat(product(REBAR).status()).isEqualTo(CategoryStatus.DISABLED);
        assertThat(logs().get(0).action()).isEqualTo(Action.DISABLE);
        assertNothingHappens(UpdateProduct.status(REBAR, CategoryStatus.DISABLED), CategoryErrorCode.NO_CHANGE);

        apply(UpdateProduct.status(REBAR, CategoryStatus.ENABLED));
        assertThat(product(REBAR).status()).isEqualTo(CategoryStatus.ENABLED);
        assertThat(logs().get(0).action()).isEqualTo(Action.ENABLE);
    }

    @Test
    void 归口项不能改名_停用_提升深度_改模板_移动_配规则_当参照() {
        assertNothingHappens(UpdateProduct.rename(REBAR_LONG_TAIL, "别的名字"), CategoryErrorCode.LONG_TAIL_PROTECTED);
        assertNothingHappens(UpdateProduct.status(REBAR_LONG_TAIL, CategoryStatus.DISABLED),
                CategoryErrorCode.LONG_TAIL_PROTECTED);
        assertNothingHappens(UpdateProduct.depth(REBAR_LONG_TAIL, 2), CategoryErrorCode.LONG_TAIL_PROTECTED);
        assertNothingHappens(UpdateProduct.template(REBAR_LONG_TAIL, "CONSTRUCTION"),
                CategoryErrorCode.LONG_TAIL_PROTECTED);
        assertNothingHappens(new MoveProduct(REBAR_LONG_TAIL, HOT_ROLLED_COIL), CategoryErrorCode.LONG_TAIL_PROTECTED);
        assertNothingHappens(new SaveCompatRules(REBAR_LONG_TAIL,
                List.of(new CompatSpec("HRB400E", Verdict.LEGAL, null, Handling.NONE))),
                CategoryErrorCode.LONG_TAIL_PROTECTED);
        // 访问层也拦着：归口项那一行改不到
        Product longTail = product(REBAR_LONG_TAIL);
        Boolean updated = db.bizTransaction.execute(
                tx -> db.store.updateProduct(longTail, longTail.rowVersion(), 1L));
        assertThat(updated).isFalse();
        assertThat(product(REBAR_LONG_TAIL)).isEqualTo(longTail);
    }

    // ---------------------------------------------------------------- 品名移到别的大类

    @Test
    void 品名移到别的大类_排在目标大类归口项的前面() {
        apply(new MoveProduct(700103, HOT_ROLLED_COIL));

        Product moved = product(700103);
        assertThat(moved.categoryId()).isEqualTo(HOT_ROLLED_COIL);
        assertThat(moved.name()).isEqualTo("高线");
        assertThat(db.store.productsOf(HOT_ROLLED_COIL)).extracting(Product::name)
                .containsExactly("热轧卷板", "热轧带钢", "高线", "其他品名");
        assertThat(db.store.productsOf(CONSTRUCTION_STEEL)).extracting(Product::name)
                .containsExactly("螺纹钢", "盘螺", "其他品名");
        assertThat(logs().get(0).action()).isEqualTo(Action.MOVE);
        assertThat(logs().get(0).content()).isEqualTo("“高线”从建筑钢材移到热轧板卷");
        assertThat(db.lastAudit().before().asMap()).containsEntry("所属大类", "CONSTRUCTION_STEEL");
        assertThat(db.lastAudit().after().asMap()).containsEntry("所属大类", "HOT_ROLLED_COIL");
        assertThat(db.events).containsExactly(
                new CategoryEvent.ProductMoved(700103, "CONSTRUCTION_STEEL", "HOT_ROLLED_COIL"));
    }

    @Test
    void 品名移到别的大类_不允许的_同一个大类_计量类型不同_目标停用_不存在() {
        assertNothingHappens(new MoveProduct(REBAR, CONSTRUCTION_STEEL), CategoryErrorCode.PRODUCT_MOVE_NOT_ALLOWED);
        // 计量类型不能改（MD-18）：按吨位的品名不能移到按数量的大类，反过来也不行
        assertNothingHappens(new MoveProduct(REBAR, AUX), CategoryErrorCode.PRODUCT_MOVE_NOT_ALLOWED);
        assertNothingHappens(new MoveProduct(SLEEVE, CONSTRUCTION_STEEL), CategoryErrorCode.PRODUCT_MOVE_NOT_ALLOWED);
        assertNothingHappens(new MoveProduct(REBAR, 9_540_000_001L), CategoryErrorCode.CATEGORY_NOT_FOUND);
        assertNothingHappens(new MoveProduct(9_540_000_001L, HOT_ROLLED_COIL), CategoryErrorCode.PRODUCT_NOT_FOUND);

        apply(new UpdateCategory(SECTION_STEEL, null, null, null, CategoryStatus.DISABLED));
        assertNothingHappens(new MoveProduct(REBAR, SECTION_STEEL), CategoryErrorCode.PRODUCT_MOVE_NOT_ALLOWED);
    }

    // ---------------------------------------------------------------- 兼容性规则

    @Test
    void 兼容性规则_整个换掉_判定入口给出合法_不合法_没有规则() {
        apply(new SaveCompatRules(REBAR, List.of(
                new CompatSpec("HRB400E", Verdict.LEGAL, "Φ6 至 Φ50", Handling.NONE),
                new CompatSpec("HRB400E", Verdict.ILLEGAL, null, Handling.TO_MAPPING_QUEUE),
                new CompatSpec("Q235B", Verdict.ILLEGAL, null, Handling.FAIL_ROW))));

        assertThat(db.store.compatRulesOf(REBAR)).extracting(CompatRule::materialCode, CompatRule::verdict,
                CompatRule::handling).containsExactly(
                org.assertj.core.groups.Tuple.tuple("HRB400E", Verdict.LEGAL, Handling.NONE),
                org.assertj.core.groups.Tuple.tuple("HRB400E", Verdict.ILLEGAL, Handling.TO_MAPPING_QUEUE),
                org.assertj.core.groups.Tuple.tuple("Q235B", Verdict.ILLEGAL, Handling.FAIL_ROW));
        assertThat(product(REBAR).rowVersion()).isEqualTo(1);
        assertThat(logs().get(0).action()).isEqualTo(Action.COMPAT);
        assertThat(logs().get(0).content()).contains("由 2 条改为 3 条").contains("合法组合 1 条").contains("不合法组合 2 条");
        assertThat(db.lastAudit().before().asMap()).containsEntry("合法的牌号", "HRB400E,HRB500E");
        assertThat(db.lastAudit().after().asMap()).containsEntry("合法的牌号", "HRB400E")
                .containsEntry("不合法的牌号", "HRB400E,Q235B");
        assertThat(db.events).containsExactly(new CategoryEvent.ProductChanged(REBAR, "CONSTRUCTION_STEEL",
                Action.COMPAT));

        // 合法组合：超出规格范围时进待映射队列（MD-13 的第二种处理）
        var legal = db.directory.checkCompat(REBAR, " HRB400E ").orElseThrow();
        assertThat(legal.result()).isEqualTo(com.sdp.masterdata.category.CategoryDirectory.CompatCheck.Result.LEGAL);
        assertThat(legal.handling()).isEqualTo(Handling.TO_MAPPING_QUEUE);
        assertThat(legal.specRange()).isEqualTo("Φ6 至 Φ50");
        // 不合法组合：该行校验失败（MD-13 的第一种处理）
        var illegal = db.directory.checkCompat(REBAR, "Q235B").orElseThrow();
        assertThat(illegal.result()).isEqualTo(com.sdp.masterdata.category.CategoryDirectory.CompatCheck.Result.ILLEGAL);
        assertThat(illegal.handling()).isEqualTo(Handling.FAIL_ROW);
        // 没有规则说到的牌号
        assertThat(db.directory.checkCompat(REBAR, "HRB500E").orElseThrow().result())
                .isEqualTo(com.sdp.masterdata.category.CategoryDirectory.CompatCheck.Result.NO_RULE);
        assertThat(db.directory.checkCompat(9_540_000_001L, "HRB400E")).isEmpty();

        // 清空
        apply(new SaveCompatRules(REBAR, List.of()));
        assertThat(db.store.compatRulesOf(REBAR)).isEmpty();
    }

    @Test
    void 兼容性规则_不允许的_牌号不在材质字典里_判定和处理方式对不上_重复_没有变化() {
        db.unknownMaterials.add("NO_SUCH_GRADE");
        assertNothingHappens(new SaveCompatRules(REBAR, List.of(
                new CompatSpec("HRB400E", Verdict.LEGAL, null, Handling.NONE),
                new CompatSpec("NO_SUCH_GRADE", Verdict.LEGAL, null, Handling.NONE))),
                CategoryErrorCode.COMPAT_RULE_INVALID);
        assertNothingHappens(new SaveCompatRules(REBAR, List.of(
                new CompatSpec("HRB400E", Verdict.LEGAL, null, Handling.FAIL_ROW))),
                CategoryErrorCode.COMPAT_RULE_INVALID);
        assertNothingHappens(new SaveCompatRules(REBAR, List.of(
                new CompatSpec("HRB400E", Verdict.LEGAL, null, Handling.NONE),
                new CompatSpec("HRB400E", Verdict.LEGAL, null, Handling.NONE))),
                CategoryErrorCode.COMPAT_RULE_INVALID);
        assertNothingHappens(new SaveCompatRules(REBAR, List.of(
                new CompatSpec("HRB500E", Verdict.LEGAL, null, Handling.NONE),
                new CompatSpec("HRB400E", Verdict.LEGAL, null, Handling.NONE))), CategoryErrorCode.NO_CHANGE);
        assertNothingHappens(new SaveCompatRules(9_540_000_001L, List.of()), CategoryErrorCode.PRODUCT_NOT_FOUND);

        // 同一个牌号既有合法组合又有不合法组合时，原样再存一遍也算没有变化
        List<CompatSpec> both = List.of(new CompatSpec("HRB400E", Verdict.ILLEGAL, null, Handling.TO_MAPPING_QUEUE),
                new CompatSpec("HRB400E", Verdict.LEGAL, "Φ6 至 Φ50", Handling.NONE));
        apply(new SaveCompatRules(REBAR, both));
        assertNothingHappens(new SaveCompatRules(REBAR, both), CategoryErrorCode.NO_CHANGE);
    }

    // ---------------------------------------------------------------- 同时进行的变更、事务、操作主体

    @Test
    void 校验以后数据被别的变更改过_生效时报状态已变_什么都不写_审计记失败() {
        Product stale = product(REBAR);
        apply(UpdateProduct.status(REBAR, CategoryStatus.DISABLED));
        // 这个变更读到的还是停用以前的样子
        JdbcCategoryStore staleStore = new JdbcCategoryStore(db.biz, db.names) {
            @Override
            public Optional<Product> findProduct(long productId) {
                return productId == REBAR ? Optional.of(stale) : super.findProduct(productId);
            }
        };
        CategoryChangeService staleService = new CategoryChangeService(staleStore, db.changeLogs, codes -> java.util.Set.of(),
                db.bizTransaction, db.ids, db.audit, db.events::add);
        db.audit.clear();
        db.events.clear();
        int logsBefore = logs().size();

        assertRejected(() -> staleService.apply(UpdateProduct.rename(REBAR, "螺纹钢筋"),
                CategoryItDb.context("MC-IT-2")), CategoryErrorCode.STATE_CHANGED);
        assertRejected(() -> staleService.apply(new SaveCompatRules(REBAR, List.of()),
                CategoryItDb.context("MC-IT-3")), CategoryErrorCode.STATE_CHANGED);
        assertRejected(() -> staleService.apply(new MoveProduct(REBAR, HOT_ROLLED_COIL),
                CategoryItDb.context("MC-IT-4")), CategoryErrorCode.STATE_CHANGED);

        Product now = product(REBAR);
        assertThat(now.name()).isEqualTo("螺纹钢");
        assertThat(now.status()).isEqualTo(CategoryStatus.DISABLED);
        assertThat(now.categoryId()).isEqualTo(CONSTRUCTION_STEEL);
        assertThat(db.store.compatRulesOf(REBAR)).hasSize(2);
        assertThat(logs()).hasSize(logsBefore);
        assertThat(db.events).isEmpty();
        assertThat(db.audit.rows()).extracting(InMemoryAuditLogger.Row::outcome).containsExactly(
                AuditOutcome.STARTED, AuditOutcome.FAILURE, AuditOutcome.STARTED, AuditOutcome.FAILURE,
                AuditOutcome.STARTED, AuditOutcome.FAILURE);
        assertThat(db.audit.rows().get(1).errorCode()).isEqualTo(CategoryErrorCode.STATE_CHANGED.code());
    }

    @Test
    void 大类也一样_带着版本号改_后到的改不到() {
        Category stale = category(HOT_ROLLED_COIL);
        apply(new UpdateCategory(HOT_ROLLED_COIL, null, 5, null, null));
        JdbcCategoryStore staleStore = new JdbcCategoryStore(db.biz, db.names) {
            @Override
            public Optional<Category> findCategory(long categoryId) {
                return categoryId == HOT_ROLLED_COIL ? Optional.of(stale) : super.findCategory(categoryId);
            }

            @Override
            public List<Category> findCategoriesByCodes(java.util.Collection<String> codes) {
                return super.findCategoriesByCodes(codes).stream()
                        .map(c -> c.categoryId() == HOT_ROLLED_COIL ? stale : c).toList();
            }
        };
        CategoryChangeService staleService = new CategoryChangeService(staleStore, db.changeLogs, codes -> java.util.Set.of(),
                db.bizTransaction, db.ids, db.audit, db.events::add);
        db.events.clear();

        assertRejected(() -> staleService.apply(new UpdateCategory(HOT_ROLLED_COIL, "改名", null, null, null),
                CategoryItDb.context("MC-IT-2")), CategoryErrorCode.STATE_CHANGED);
        assertRejected(() -> staleService.apply(new ChangeAcceptance(Map.of("HOT_ROLLED_COIL", false, "PIPE", false)),
                CategoryItDb.context("MC-IT-3")), CategoryErrorCode.STATE_CHANGED);

        assertThat(category(HOT_ROLLED_COIL).name()).isEqualTo("热轧板卷");
        assertThat(category(HOT_ROLLED_COIL).accepted()).isTrue();
        // 同一张变更单里排在后面的“管材”也没有改：整个事务回滚
        assertThat(category(7005).accepted()).isTrue();
        assertThat(db.events).isEmpty();
    }

    @Test
    void 两个变更抢同一个名字_由唯一键兜底_后到的报重名() {
        // 这个变更校验时还没有“精轧螺纹钢”，生效时已经被别的变更占了
        JdbcCategoryStore blindStore = new JdbcCategoryStore(db.biz, db.names) {
            @Override
            public Optional<Product> findProductByNameKey(String nameKey) {
                return Optional.empty();
            }

            @Override
            public Optional<Category> findCategoryByName(String name) {
                return Optional.empty();
            }
        };
        CategoryChangeService blindService = new CategoryChangeService(blindStore, db.changeLogs, codes -> java.util.Set.of(),
                db.bizTransaction, db.ids, db.audit, db.events::add);
        apply(new CreateProduct(CONSTRUCTION_STEEL, "精轧螺纹钢", REBAR, null, null, null));
        db.events.clear();
        int products = db.count("md_product");
        int categories = db.count("md_category");

        assertRejected(() -> blindService.apply(new CreateProduct(HOT_ROLLED_COIL, "精轧螺纹钢", null, "PLATE", null,
                null), CategoryItDb.context("MC-IT-2")), CategoryErrorCode.PRODUCT_NAME_CONFLICT);
        assertRejected(() -> blindService.apply(UpdateProduct.rename(COILED_REBAR, "精轧螺纹钢"),
                CategoryItDb.context("MC-IT-3")), CategoryErrorCode.PRODUCT_NAME_CONFLICT);
        assertRejected(() -> blindService.apply(new CreateCategory("IT_PIPE", "管材", true, MeasureType.TONNAGE, true, 4,
                null), CategoryItDb.context("MC-IT-4")), CategoryErrorCode.CATEGORY_CONFLICT);
        assertRejected(() -> blindService.apply(new UpdateCategory(HOT_ROLLED_COIL, "管材", null, null, null),
                CategoryItDb.context("MC-IT-5")), CategoryErrorCode.CATEGORY_CONFLICT);

        assertThat(db.count("md_product")).isEqualTo(products);
        assertThat(db.count("md_category")).isEqualTo(categories);
        assertThat(db.count("md_product_config")).isEqualTo(products);
        assertThat(product(COILED_REBAR).name()).isEqualTo("盘螺");
        assertThat(db.events).isEmpty();
    }

    @Test
    void 生效到一半出错_整个事务回滚() {
        // 两条换算关系拿到同一个标识：第二条写不进去
        long[] next = {9_540_100_000_000L};
        IdGenerator repeating = () -> next[0] < 9_540_100_000_001L ? next[0]++ : next[0];
        CategoryChangeService broken = new CategoryChangeService(db.store, db.changeLogs, codes -> java.util.Set.of(),
                db.bizTransaction, repeating, db.audit, db.events::add);
        int products = db.count("md_product");
        db.audit.clear();

        assertThatThrownBy(() -> broken.apply(new CreateProduct(AUX, "地脚螺栓", null, "OTHER", "套",
                List.of(new UnitConversion("箱", BigDecimal.TEN), new UnitConversion("件", BigDecimal.ONE))),
                CategoryItDb.context("MC-IT-2"))).isInstanceOf(BizException.class);

        assertThat(db.count("md_product")).isEqualTo(products);
        assertThat(db.count("md_product_config")).isEqualTo(products);
        assertThat(db.count("md_product_unit_conv")).isEqualTo(3);
        assertThat(db.store.findProductByNameKey("地脚螺栓")).isEmpty();
        assertThat(logs()).isEmpty();
        assertThat(db.events).isEmpty();
        assertThat(db.audit.rows()).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.FAILURE);
    }

    @Test
    void 留不了痕就不生效_没有操作主体时拒绝_定时任务要指明自己是谁() {
        db.audit.failWrites(true);
        assertThatThrownBy(() -> apply(UpdateProduct.rename(REBAR, "螺纹钢筋"))).isInstanceOf(BizException.class);
        assertThat(product(REBAR).name()).isEqualTo("螺纹钢");
        db.audit.failWrites(false);

        CategoryItDb.logout();
        assertRejected(() -> apply(UpdateProduct.rename(REBAR, "螺纹钢筋")), CommonErrorCode.UNAUTHENTICATED);
        assertThat(product(REBAR).name()).isEqualTo("螺纹钢");

        // 到生效日期由定时任务执行：操作主体是系统任务，提交人记在变更日志里
        AuditActors.runAs(AuditActor.system("主数据变更生效"), () -> apply(UpdateProduct.rename(REBAR, "螺纹钢筋")));

        assertThat(product(REBAR).name()).isEqualTo("螺纹钢筋");
        assertThat(db.audit.rows().get(db.audit.rows().size() - 1).actor().name()).isEqualTo("主数据变更生效");
        assertThat(logs().get(0).operatorName()).isEqualTo("集成测试");
    }

    // ---------------------------------------------------------------- 变更日志

    @Test
    void 变更日志_从新到旧_能接着往下翻() {
        apply(UpdateProduct.rename(REBAR, "螺纹钢筋"));
        apply(new UpdateCategory(HOT_ROLLED_COIL, null, 5, null, null));
        apply(new ChangeAcceptance(Map.of("AUX_MATERIAL", false, "PIPE", false)));

        var first = db.admins.changeLogs(null, 3);
        assertThat(first.items()).hasSize(3);
        assertThat(first.items()).extracting(CategoryChangeLogEntry::action)
                .containsExactly(Action.UNACCEPT, Action.UNACCEPT, Action.UPDATE);
        assertThat(first.nextCursor()).isNotNull();

        var second = db.admins.changeLogs(first.nextCursor(), 3);
        assertThat(second.items()).hasSize(1);
        assertThat(second.items().get(0).objectId()).isEqualTo(Long.toString(REBAR));
        assertThat(second.nextCursor()).isNull();
        assertThat(first.items()).extracting(CategoryChangeLogEntry::logId).isSortedAccordingTo(
                java.util.Comparator.reverseOrder());
    }
}
