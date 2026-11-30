package com.sdp.masterdata.mill.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;
import com.sdp.masterdata.material.MaterialChangeLogEntry;
import com.sdp.masterdata.material.MaterialChangeLogEntry.Action;
import com.sdp.masterdata.material.MaterialChangeLogEntry.ObjectType;
import com.sdp.masterdata.material.MaterialErrorCode;
import com.sdp.masterdata.material.MaterialStatus;
import com.sdp.masterdata.material.persistence.biz.MaterialItDb;
import com.sdp.masterdata.mill.Brand;
import com.sdp.masterdata.mill.BrandMatch;
import com.sdp.masterdata.mill.BrandView;
import com.sdp.masterdata.mill.Mill;
import com.sdp.masterdata.mill.MillChange;
import com.sdp.masterdata.mill.MillChange.CreateBrand;
import com.sdp.masterdata.mill.MillChange.CreateMill;
import com.sdp.masterdata.mill.MillChange.LinkBrand;
import com.sdp.masterdata.mill.MillChange.SaveBrandMatching;
import com.sdp.masterdata.mill.MillChange.UnlinkBrand;
import com.sdp.masterdata.mill.MillChange.UpdateBrand;
import com.sdp.masterdata.mill.MillChange.UpdateMill;
import com.sdp.masterdata.mill.MillChangeService;
import com.sdp.masterdata.mill.MillChangeService.Outcome;
import com.sdp.masterdata.mill.MillEvent;
import com.sdp.masterdata.mill.persistence.biz.JdbcMillStore.BrandWord;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 生产厂家与品牌：七种改动的校验和生效、留痕、事件，连真的 TiDB。
 * 表是照迁移脚本建的临时表（it_mat_mil_ 开头），每个用例开始前恢复成迁移脚本里的“无品牌”加测试环境种子里的
 * 7 个生产厂家、8 个品牌；被测的组件用 sdp_biz 账号。品类树和厂家资格用替身。
 */
@SdpIntegrationTest
class MillChangeServiceIT {

    private static final long NO_BRAND = 730000;
    private static final long DONGYUE = 730001;
    private static final long JINJIANG = 730002;
    private static final long HAICHUAN = 730004;
    private static final long LUZHONG_AUX = 730007;
    private static final long LUZHONG_STEEL = 730008;
    private static final long MILL_DONGYUE = 731001;
    private static final long MILL_HAICHUAN = 731004;
    private static final long MILL_HUAGU = 731005;
    /** O 线测试用的企业标识段。 */
    private static final long ENT_A = 9_593_010L;
    private static final long ENT_B = 9_593_011L;
    private static final String BASIS = "商标注册号 第 1234567 号";

    private static MaterialItDb db;
    private static MillChangeService service;
    private static List<String> seed;

    @BeforeAll
    static void createTables() {
        db = new MaterialItDb("mil");
        db.create();
        seed = db.seedStatements();
        service = db.millChanges;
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

    private static void assertRejected(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(expected));
    }

    private static Outcome apply(MillChange change) {
        return service.apply(change, MaterialItDb.context("MC-IT-1"));
    }

    private static List<MaterialChangeLogEntry> logs() {
        return db.changeLogs.page(null, 100).items();
    }

    private static Brand brand(long id) {
        return db.millStore.findBrand(id).orElseThrow();
    }

    private static Mill mill(long id) {
        return db.millStore.findMill(id).orElseThrow();
    }

    private static BrandView view(long brandId) {
        return db.brands.find(brandId).orElseThrow();
    }

    private static Optional<Long> resolve(String categoryCode, String reported) {
        return db.brands.resolve(categoryCode, reported).map(BrandMatch::brandId);
    }

    private static int[] counts() {
        return new int[] {db.count("md_mill"), db.count("md_brand"), db.count("md_brand_category"),
                db.count("md_brand_alias"), db.count("md_material_change_log")};
    }

    /** 被拒绝的改动：校验和生效都报同一个错，什么都没写，审计里没有行，没有事件。 */
    private static void assertNothingHappens(MillChange change, ErrorCode expected) {
        int[] before = counts();
        db.audit.clear();
        db.events.clear();

        assertRejected(() -> service.check(change), expected);
        assertRejected(() -> apply(change), expected);

        assertThat(counts()).containsExactly(before);
        assertThat(db.audit.rows()).isEmpty();
        assertThat(db.events).isEmpty();
    }

    // ---------------------------------------------------------------- 初始数据

    @Test
    void 初始数据_无品牌加种子里的生产厂家和品牌_每个词在它的大类里归得到自己的品牌() {
        assertThat(counts()).containsExactly(7, 9, 13, 43, 0);

        List<BrandView> all = db.brands.page(null, null, 100).items();
        assertThat(all).hasSize(9);
        for (BrandView view : all) {
            assertThat(view.categoryCodes()).as(view.brand().name()).isNotEmpty();
            for (String code : view.categoryCodes()) {
                assertThat(resolve(code, view.brand().name())).contains(view.brand().brandId());
                for (String alias : view.aliases()) {
                    assertThat(resolve(code, alias)).as(code + "/" + alias).contains(view.brand().brandId());
                }
            }
            assertThat(view.brand().linked()).isFalse();
        }
        assertThat(view(NO_BRAND).brand().standardValue()).isTrue();
        assertThat(view(NO_BRAND).mill()).isNull();
        assertThat(view(NO_BRAND).aliases()).containsExactly("无", "/", "空", "杂牌", "散件");
        assertThat(all.stream().filter(v -> v.brand().standardValue())).hasSize(1);
    }

    // ---------------------------------------------------------------- 生产厂家

    @Test
    void 新增生产厂家_写进去_留痕_记日志_发事件() {
        Outcome outcome = apply(new CreateMill(" 北辰钢铁 ", "北辰集团"));

        assertThat(outcome.brandId()).isNull();
        Mill created = mill(outcome.millId());
        assertThat(created.name()).isEqualTo("北辰钢铁");
        assertThat(created.groupName()).isEqualTo("北辰集团");
        assertThat(created.rowVersion()).isZero();

        AuditEvent audit = db.lastAudit();
        assertThat(audit.action()).isEqualTo(AuditAction.MASTER_DATA_CHANGE);
        assertThat(audit.objectType()).isEqualTo("MILL");
        assertThat(audit.objectId()).isEqualTo(Long.toString(created.millId()));
        assertThat(audit.summary()).isEqualTo("新增生产厂家");
        assertThat(audit.refNo()).isEqualTo("MC-IT-1");
        assertThat(audit.targetEnterpriseId()).isNull();
        assertThat(audit.after().asMap()).containsEntry("名称", "北辰钢铁").containsEntry("所属集团", "北辰集团");
        assertThat(db.audit.rows()).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);

        MaterialChangeLogEntry log = logs().get(0);
        assertThat(log.objectType()).isEqualTo(ObjectType.MILL);
        assertThat(log.objectId()).isEqualTo(Long.toString(created.millId()));
        assertThat(log.objectName()).isEqualTo("北辰钢铁");
        assertThat(log.action()).isEqualTo(Action.CREATE);
        assertThat(log.changeRef()).isEqualTo("MC-IT-1");
        assertThat(db.events(MillEvent.MillChanged.class))
                .containsExactly(new MillEvent.MillChanged(created.millId(), Action.CREATE));
    }

    @Test
    void 新增生产厂家_归一以后同名的_名称不对的_拒绝() {
        assertNothingHappens(new CreateMill("东岳钢铁", null), MaterialErrorCode.MILL_CONFLICT);
        assertNothingHappens(new CreateMill("东岳 钢铁", null), MaterialErrorCode.MILL_CONFLICT);
        assertNothingHappens(new CreateMill("  ", null), MaterialErrorCode.CHANGE_INVALID);
        assertNothingHappens(new CreateMill("厂".repeat(65), null), MaterialErrorCode.CHANGE_INVALID);
    }

    @Test
    void 修改生产厂家_名称和所属集团能改_品牌的词不受影响() {
        apply(new UpdateMill(MILL_DONGYUE, "东岳钢铁股份", "东岳集团"));

        Mill after = mill(MILL_DONGYUE);
        assertThat(after.name()).isEqualTo("东岳钢铁股份");
        assertThat(after.groupName()).isEqualTo("东岳集团");
        assertThat(after.rowVersion()).isEqualTo(1);
        assertThat(logs().get(0).action()).isEqualTo(Action.UPDATE);
        assertThat(logs().get(0).content()).contains("名称从“东岳钢铁”改成“东岳钢铁股份”").contains("所属集团从“空”改成“东岳集团”");
        assertThat(db.events(MillEvent.MillChanged.class))
                .containsExactly(new MillEvent.MillChanged(MILL_DONGYUE, Action.UPDATE));
        // 匹配用的词登记在品牌的别名里：旧的厂名照样归得到
        assertThat(resolve("CONSTRUCTION_STEEL", "东岳钢铁")).contains(DONGYUE);
        assertThat(view(DONGYUE).mill().name()).isEqualTo("东岳钢铁股份");

        // 只改了自己名称里的空格：归一以后还是自己，不算和别人撞
        apply(new UpdateMill(MILL_DONGYUE, "东岳钢铁 股份", "东岳集团"));
        assertThat(mill(MILL_DONGYUE).name()).isEqualTo("东岳钢铁 股份");
    }

    @Test
    void 修改生产厂家_改成别人的名称_没有变化_不存在_拒绝() {
        assertNothingHappens(new UpdateMill(MILL_DONGYUE, "金江钢铁", null), MaterialErrorCode.MILL_CONFLICT);
        assertNothingHappens(new UpdateMill(MILL_DONGYUE, "东岳钢铁", null), MaterialErrorCode.NO_CHANGE);
        assertNothingHappens(new UpdateMill(1L, "不存在的厂", null), MaterialErrorCode.MILL_NOT_FOUND);
        assertNothingHappens(new UpdateMill(MILL_DONGYUE, " ", null), MaterialErrorCode.CHANGE_INVALID);
    }

    // ---------------------------------------------------------------- 新增品牌

    @Test
    void 新增品牌_登记所属的生产厂家和适用的大类_每个大类里各有一份词_留痕_发事件() {
        int[] before = counts();

        Outcome outcome = apply(new CreateBrand(MILL_HAICHUAN, " 海川精工 ", List.of("SPECIAL_STEEL", "PIPE"),
                List.of("HC", "海川精工牌"), "该厂家尚未入驻"));

        assertThat(outcome.millId()).isEqualTo(MILL_HAICHUAN);
        BrandView created = view(outcome.brandId());
        assertThat(created.brand().name()).isEqualTo("海川精工");
        assertThat(created.brand().millId()).isEqualTo(MILL_HAICHUAN);
        assertThat(created.mill().name()).isEqualTo("海川特钢");
        assertThat(created.brand().enabled()).isTrue();
        assertThat(created.brand().standardValue()).isFalse();
        assertThat(created.brand().linked()).isFalse();
        assertThat(created.brand().linkNote()).isEqualTo("该厂家尚未入驻");
        assertThat(created.brand().rowVersion()).isZero();
        assertThat(created.categoryCodes()).containsExactly("SPECIAL_STEEL", "PIPE");
        assertThat(created.aliases()).containsExactly("HC", "海川精工牌");
        // 2 个大类 ×（名称 + 2 个别名）
        assertThat(counts()).containsExactly(before[0], before[1] + 1, before[2] + 2, before[3] + 6, before[4] + 1);

        // 只在适用的大类里匹配
        assertThat(resolve("PIPE", "hc")).contains(outcome.brandId());
        assertThat(resolve("SPECIAL_STEEL", "海川精工")).contains(outcome.brandId());
        assertThat(resolve("CONSTRUCTION_STEEL", "HC")).isEmpty();

        AuditEvent audit = db.lastAudit();
        assertThat(audit.objectType()).isEqualTo("MILL_BRAND");
        assertThat(audit.objectId()).isEqualTo(Long.toString(outcome.brandId()));
        assertThat(audit.summary()).isEqualTo("新增品牌");
        assertThat(audit.targetEnterpriseId()).isNull();
        assertThat(audit.after().asMap()).containsEntry("品牌", "海川精工").containsEntry("所属的生产厂家", "海川特钢")
                .containsEntry("适用的大类", "SPECIAL_STEEL,PIPE").containsEntry("别名", "HC、海川精工牌");
        MaterialChangeLogEntry log = logs().get(0);
        assertThat(log.objectType()).isEqualTo(ObjectType.BRAND);
        assertThat(log.action()).isEqualTo(Action.CREATE);
        assertThat(log.content()).contains("海川特钢").contains("海川精工").contains("优特钢、管材");
        assertThat(db.events(MillEvent.BrandChanged.class)).containsExactly(
                new MillEvent.BrandChanged(outcome.brandId(), List.of("SPECIAL_STEEL", "PIPE"), Action.CREATE));
    }

    @Test
    void 新增品牌_不同大类里可以有同名的品牌_各归各的() {
        Outcome outcome = apply(new CreateBrand(MILL_HAICHUAN, "东岳", List.of("SPECIAL_STEEL"), List.of(), null));

        assertThat(resolve("SPECIAL_STEEL", "东岳")).contains(outcome.brandId());
        assertThat(resolve("CONSTRUCTION_STEEL", "东岳")).contains(DONGYUE);
        // 种子里的两个“鲁中”也是这样
        assertThat(resolve("AUX_MATERIAL", "鲁中")).contains(LUZHONG_AUX);
        assertThat(resolve("CONSTRUCTION_STEEL", "鲁中")).contains(LUZHONG_STEEL);
    }

    @Test
    void 新增品牌_同一个大类里名称或别名和别的品牌撞了的拒绝() {
        assertNothingHappens(new CreateBrand(MILL_HAICHUAN, "东岳", List.of("SPECIAL_STEEL", "HOT_ROLLED_COIL"),
                List.of(), null), MaterialErrorCode.BRAND_WORD_CONFLICT);
        // 别名和别的品牌的别名相同（归一以后）
        assertNothingHappens(new CreateBrand(MILL_HAICHUAN, "新牌", List.of("CONSTRUCTION_STEEL"), List.of("dy"), null),
                MaterialErrorCode.BRAND_WORD_CONFLICT);
        // 名称和别的品牌的别名相同
        assertNothingHappens(new CreateBrand(MILL_HAICHUAN, "东岳钢铁", List.of("MEDIUM_PLATE"), List.of(), null),
                MaterialErrorCode.BRAND_WORD_CONFLICT);
        // “无品牌”的别名也占着
        assertNothingHappens(new CreateBrand(MILL_HUAGU, "新牌", List.of("AUX_MATERIAL"), List.of("杂牌"), null),
                MaterialErrorCode.BRAND_WORD_CONFLICT);
    }

    @Test
    void 新增品牌_生产厂家不存在_大类不存在_没有大类_叫无品牌的_拒绝() {
        assertNothingHappens(new CreateBrand(1L, "新牌", List.of("PIPE"), List.of(), null),
                MaterialErrorCode.MILL_NOT_FOUND);
        assertNothingHappens(new CreateBrand(MILL_HAICHUAN, "新牌", List.of("PIPE", "NOT_THERE"), List.of(), null),
                MaterialErrorCode.BRAND_CATEGORY_INVALID);
        assertNothingHappens(new CreateBrand(MILL_HAICHUAN, "新牌", List.of(), List.of(), null),
                MaterialErrorCode.CHANGE_INVALID);
        assertNothingHappens(new CreateBrand(MILL_HAICHUAN, "新牌", List.of("pipe"), List.of(), null),
                MaterialErrorCode.CHANGE_INVALID);
        assertNothingHappens(new CreateBrand(MILL_HAICHUAN, " ", List.of("PIPE"), List.of(), null),
                MaterialErrorCode.CHANGE_INVALID);
        assertNothingHappens(new CreateBrand(MILL_HAICHUAN, "无品牌", List.of("PIPE"), List.of(), null),
                MaterialErrorCode.NO_BRAND_PROTECTED);
        assertNothingHappens(new CreateBrand(MILL_HAICHUAN, "新牌", List.of("PIPE"), List.of("无品牌"), null),
                MaterialErrorCode.NO_BRAND_PROTECTED);
    }

    // ---------------------------------------------------------------- 适用的大类和别名

    @Test
    void 保存适用的大类和别名_给的是完整的一组_加了大类就在那个大类里也能匹配() {
        apply(new SaveBrandMatching(HAICHUAN, List.of("SPECIAL_STEEL", "PIPE"), List.of("海川特钢", "HC")));

        BrandView after = view(HAICHUAN);
        assertThat(after.categoryCodes()).containsExactly("SPECIAL_STEEL", "PIPE");
        assertThat(after.aliases()).containsExactly("海川特钢", "HC");
        assertThat(after.brand().rowVersion()).isEqualTo(1);
        assertThat(resolve("PIPE", "海川")).contains(HAICHUAN);
        assertThat(resolve("PIPE", "hc")).contains(HAICHUAN);
        assertThat(logs().get(0).action()).isEqualTo(Action.ALIAS);
        assertThat(logs().get(0).content()).contains("适用的大类加了 管材").contains("别名加了 HC");
        assertThat(db.lastAudit().summary()).isEqualTo("保存品牌适用的大类和别名");
        assertThat(db.lastAudit().before().asMap()).containsEntry("适用的大类", "SPECIAL_STEEL");
        assertThat(db.lastAudit().after().asMap()).containsEntry("适用的大类", "SPECIAL_STEEL,PIPE");
        assertThat(db.events(MillEvent.BrandChanged.class)).containsExactly(
                new MillEvent.BrandChanged(HAICHUAN, List.of("SPECIAL_STEEL", "PIPE"), Action.ALIAS));
    }

    @Test
    void 保存适用的大类和别名_去掉的大类里不再匹配_事件里带着被去掉的大类() {
        int words = db.count("md_brand_alias");

        apply(new SaveBrandMatching(DONGYUE, List.of("CONSTRUCTION_STEEL"), List.of("东岳钢铁", "DY")));

        assertThat(view(DONGYUE).categoryCodes()).containsExactly("CONSTRUCTION_STEEL");
        assertThat(view(DONGYUE).aliases()).containsExactly("东岳钢铁", "DY");
        assertThat(resolve("CONSTRUCTION_STEEL", "东岳")).contains(DONGYUE);
        assertThat(resolve("HOT_ROLLED_COIL", "东岳")).isEmpty();
        assertThat(resolve("CONSTRUCTION_STEEL", "东岳牌")).isEmpty();
        // 原来 3 个大类 × 4 个词，现在 1 个大类 × 3 个词
        assertThat(db.count("md_brand_alias")).isEqualTo(words - 12 + 3);
        assertThat(logs().get(0).content()).contains("适用的大类去掉了 热轧板卷、中厚板").contains("别名去掉了 东岳牌");
        assertThat(db.events(MillEvent.BrandChanged.class)).containsExactly(new MillEvent.BrandChanged(DONGYUE,
                List.of("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL", "MEDIUM_PLATE"), Action.ALIAS));
        // 空出来的词别的品牌可以用了
        apply(new CreateBrand(MILL_HAICHUAN, "东岳", List.of("HOT_ROLLED_COIL"), List.of(), null));
    }

    @Test
    void 保存适用的大类和别名_扩到的大类里词已经被占_没有变化_大类不存在_品牌不存在_拒绝() {
        assertNothingHappens(new SaveBrandMatching(LUZHONG_AUX, List.of("AUX_MATERIAL", "CONSTRUCTION_STEEL"),
                List.of("鲁中管件", "LZ")), MaterialErrorCode.BRAND_WORD_CONFLICT);
        assertNothingHappens(new SaveBrandMatching(JINJIANG, List.of("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL"),
                List.of("金江钢铁", "JJ", "东岳牌")), MaterialErrorCode.BRAND_WORD_CONFLICT);
        assertNothingHappens(new SaveBrandMatching(HAICHUAN, List.of("SPECIAL_STEEL"), List.of("海川特钢")),
                MaterialErrorCode.NO_CHANGE);
        assertNothingHappens(new SaveBrandMatching(HAICHUAN, List.of("SPECIAL_STEEL", "NOT_THERE"),
                List.of("海川特钢")), MaterialErrorCode.BRAND_CATEGORY_INVALID);
        assertNothingHappens(new SaveBrandMatching(HAICHUAN, List.of(), List.of("海川特钢")),
                MaterialErrorCode.CHANGE_INVALID);
        assertNothingHappens(new SaveBrandMatching(HAICHUAN, List.of("SPECIAL_STEEL"), List.of("海川")),
                MaterialErrorCode.CHANGE_INVALID);
        assertNothingHappens(new SaveBrandMatching(1L, List.of("PIPE"), List.of()),
                MaterialErrorCode.BRAND_NOT_FOUND);
    }

    @Test
    void 无品牌_别名和适用的大类可以维护_不能停用_不能写说明_不能关联企业() {
        apply(new SaveBrandMatching(NO_BRAND, List.of("AUX_MATERIAL", "CONSTRUCTION_STEEL"),
                List.of("无", "/", "空", "杂牌", "散件", "无牌")));

        Optional<BrandMatch> match = db.brands.resolve("CONSTRUCTION_STEEL", "无牌");
        assertThat(match).isPresent();
        assertThat(match.get().brandId()).isEqualTo(NO_BRAND);
        assertThat(match.get().noBrand()).isTrue();
        assertThat(match.get().millId()).isNull();
        assertThat(match.get().millName()).isNull();

        db.qualifications.put(ENT_A, List.of("AUX_MATERIAL"));
        assertNothingHappens(new UpdateBrand(NO_BRAND, MaterialStatus.DISABLED, null),
                MaterialErrorCode.NO_BRAND_PROTECTED);
        assertNothingHappens(new UpdateBrand(NO_BRAND, MaterialStatus.ENABLED, "说明"),
                MaterialErrorCode.NO_BRAND_PROTECTED);
        assertNothingHappens(new LinkBrand(NO_BRAND, ENT_A, BASIS), MaterialErrorCode.NO_BRAND_PROTECTED);
        assertNothingHappens(new UpdateBrand(NO_BRAND, MaterialStatus.ENABLED, null), MaterialErrorCode.NO_CHANGE);
        assertThat(brand(NO_BRAND).enabled()).isTrue();
        assertThat(brand(NO_BRAND).linked()).isFalse();
    }

    // ---------------------------------------------------------------- 修改、启用、停用

    @Test
    void 停用品牌_上报的写法归不到它_它的词仍然占着_再启用就恢复() {
        String note = brand(JINJIANG).linkNote();

        apply(new UpdateBrand(JINJIANG, MaterialStatus.DISABLED, note));

        assertThat(brand(JINJIANG).enabled()).isFalse();
        assertThat(brand(JINJIANG).rowVersion()).isEqualTo(1);
        assertThat(resolve("CONSTRUCTION_STEEL", "金江")).isEmpty();
        assertThat(resolve("HOT_ROLLED_COIL", "JJ")).isEmpty();
        assertThat(db.brands.find(JINJIANG)).isPresent();
        assertThat(logs().get(0).action()).isEqualTo(Action.DISABLE);
        assertThat(db.lastAudit().summary()).isEqualTo("停用品牌");
        assertThat(db.events(MillEvent.BrandChanged.class)).containsExactly(new MillEvent.BrandChanged(JINJIANG,
                List.of("CONSTRUCTION_STEEL", "HOT_ROLLED_COIL"), Action.DISABLE));
        assertNothingHappens(new CreateBrand(MILL_HAICHUAN, "金江", List.of("CONSTRUCTION_STEEL"), List.of(), null),
                MaterialErrorCode.BRAND_WORD_CONFLICT);

        apply(new UpdateBrand(JINJIANG, MaterialStatus.ENABLED, note));

        assertThat(resolve("CONSTRUCTION_STEEL", "金江")).contains(JINJIANG);
        assertThat(logs().get(0).action()).isEqualTo(Action.ENABLE);
    }

    @Test
    void 修改品牌_没有关联的说明能改_没有变化_没写状态_不存在_拒绝() {
        apply(new UpdateBrand(HAICHUAN, MaterialStatus.ENABLED, "厂家资格审核中"));

        assertThat(brand(HAICHUAN).linkNote()).isEqualTo("厂家资格审核中");
        assertThat(logs().get(0).action()).isEqualTo(Action.UPDATE);
        assertThat(logs().get(0).content()).contains("没有关联的说明从“该厂家尚未入驻”改成“厂家资格审核中”");
        assertThat(db.lastAudit().targetEnterpriseId()).isNull();

        assertNothingHappens(new UpdateBrand(HAICHUAN, MaterialStatus.ENABLED, "厂家资格审核中"),
                MaterialErrorCode.NO_CHANGE);
        assertNothingHappens(new UpdateBrand(HAICHUAN, null, null), MaterialErrorCode.CHANGE_INVALID);
        assertNothingHappens(new UpdateBrand(HAICHUAN, MaterialStatus.ENABLED, "说".repeat(101)),
                MaterialErrorCode.CHANGE_INVALID);
        assertNothingHappens(new UpdateBrand(1L, MaterialStatus.ENABLED, null), MaterialErrorCode.BRAND_NOT_FOUND);
    }

    // ---------------------------------------------------------------- 品牌和企业的关联

    @Test
    void 关联企业_只能关联到有厂家资格的企业_要有归属依据_留痕里带上那家企业() {
        // 厂家资格接进来以前谁都没有资格：关联不上
        assertNothingHappens(new LinkBrand(DONGYUE, ENT_A, BASIS), MaterialErrorCode.BRAND_OWNER_NOT_QUALIFIED);

        db.qualifications.put(ENT_A, List.of("CONSTRUCTION_STEEL"));
        Outcome outcome = apply(new LinkBrand(DONGYUE, ENT_A, " " + BASIS + " "));

        assertThat(outcome.brandId()).isEqualTo(DONGYUE);
        Brand linked = brand(DONGYUE);
        assertThat(linked.ownerEnterpriseId()).isEqualTo(ENT_A);
        assertThat(linked.ownerBasis()).isEqualTo(BASIS);
        assertThat(linked.linkNote()).as("关联以后“没有关联的说明”清掉").isNull();
        assertThat(linked.rowVersion()).isEqualTo(1);

        AuditEvent audit = db.lastAudit();
        assertThat(audit.action()).isEqualTo(AuditAction.MASTER_DATA_CHANGE);
        assertThat(audit.objectType()).isEqualTo("MILL_BRAND");
        assertThat(audit.summary()).isEqualTo("品牌关联到企业");
        assertThat(audit.targetEnterpriseId()).isEqualTo(ENT_A);
        assertThat(audit.after().asMap()).containsEntry("归属企业", Long.toString(ENT_A)).containsEntry("归属依据", BASIS);
        assertThat(logs().get(0).action()).isEqualTo(Action.LINK);
        assertThat(logs().get(0).content()).contains("关联到企业 " + ENT_A).contains(BASIS);
        assertThat(db.events(MillEvent.BrandOwnerChanged.class))
                .containsExactly(new MillEvent.BrandOwnerChanged(DONGYUE, null, ENT_A));

        assertNothingHappens(new LinkBrand(DONGYUE, ENT_A, BASIS), MaterialErrorCode.NO_CHANGE);
        // 已经关联的品牌不写“没有关联的说明”
        assertNothingHappens(new UpdateBrand(DONGYUE, MaterialStatus.ENABLED, "说明"),
                MaterialErrorCode.CHANGE_INVALID);
    }

    @Test
    void 改关联到另一家企业_事件里有原来的和现在的企业() {
        db.qualifications.put(ENT_A, List.of("CONSTRUCTION_STEEL"));
        // 资格大类和品牌适用的大类没有交集也能关联：只是不会让它变成本厂品牌
        db.qualifications.put(ENT_B, List.of("PIPE"));
        apply(new LinkBrand(DONGYUE, ENT_A, BASIS));
        db.events.clear();

        apply(new LinkBrand(DONGYUE, ENT_B, "授权文件 2026-001"));

        assertThat(brand(DONGYUE).ownerEnterpriseId()).isEqualTo(ENT_B);
        assertThat(brand(DONGYUE).ownerBasis()).isEqualTo("授权文件 2026-001");
        assertThat(db.lastAudit().summary()).isEqualTo("品牌改关联到另一家企业");
        assertThat(db.lastAudit().targetEnterpriseId()).isEqualTo(ENT_B);
        assertThat(db.lastAudit().before().asMap()).containsEntry("归属企业", Long.toString(ENT_A));
        assertThat(logs().get(0).content()).contains("归属从企业 " + ENT_A + " 改成企业 " + ENT_B);
        assertThat(db.events(MillEvent.BrandOwnerChanged.class))
                .containsExactly(new MillEvent.BrandOwnerChanged(DONGYUE, ENT_A, ENT_B));
        assertThat(db.brands.isOwnBrand(ENT_B, DONGYUE, "CONSTRUCTION_STEEL")).isFalse();
        assertThat(db.brands.isOwnBrand(ENT_A, DONGYUE, "CONSTRUCTION_STEEL")).isFalse();
    }

    @Test
    void 关联企业_没有归属依据_企业标识不对_品牌已停用_品牌不存在_拒绝() {
        db.qualifications.put(ENT_A, List.of("CONSTRUCTION_STEEL"));

        assertNothingHappens(new LinkBrand(DONGYUE, ENT_A, " "), MaterialErrorCode.CHANGE_INVALID);
        assertNothingHappens(new LinkBrand(DONGYUE, ENT_A, null), MaterialErrorCode.CHANGE_INVALID);
        assertNothingHappens(new LinkBrand(DONGYUE, ENT_A, "据".repeat(201)), MaterialErrorCode.CHANGE_INVALID);
        assertNothingHappens(new LinkBrand(DONGYUE, 0L, BASIS), MaterialErrorCode.CHANGE_INVALID);
        assertNothingHappens(new LinkBrand(1L, ENT_A, BASIS), MaterialErrorCode.BRAND_NOT_FOUND);

        apply(new UpdateBrand(JINJIANG, MaterialStatus.DISABLED, brand(JINJIANG).linkNote()));
        assertNothingHappens(new LinkBrand(JINJIANG, ENT_A, BASIS), MaterialErrorCode.BRAND_DISABLED);
    }

    @Test
    void 解除关联_归属和依据清掉_可以写说明_留痕里带上原来那家企业() {
        db.qualifications.put(ENT_A, List.of("CONSTRUCTION_STEEL"));
        apply(new LinkBrand(DONGYUE, ENT_A, BASIS));
        db.events.clear();

        apply(new UnlinkBrand(DONGYUE, "厂家资格已失效"));

        Brand after = brand(DONGYUE);
        assertThat(after.linked()).isFalse();
        assertThat(after.ownerBasis()).isNull();
        assertThat(after.linkNote()).isEqualTo("厂家资格已失效");
        assertThat(after.rowVersion()).isEqualTo(2);
        assertThat(db.lastAudit().summary()).isEqualTo("品牌解除和企业的关联");
        assertThat(db.lastAudit().targetEnterpriseId()).isEqualTo(ENT_A);
        assertThat(logs().get(0).action()).isEqualTo(Action.UNLINK);
        assertThat(db.events(MillEvent.BrandOwnerChanged.class))
                .containsExactly(new MillEvent.BrandOwnerChanged(DONGYUE, ENT_A, null));

        assertNothingHappens(new UnlinkBrand(DONGYUE, null), MaterialErrorCode.NO_CHANGE);
        assertNothingHappens(new UnlinkBrand(1L, null), MaterialErrorCode.BRAND_NOT_FOUND);
    }

    @Test
    void 停用已经关联的品牌_留痕里带上归属的企业_它不再是本厂品牌() {
        db.qualifications.put(ENT_A, List.of("CONSTRUCTION_STEEL"));
        apply(new LinkBrand(DONGYUE, ENT_A, BASIS));
        assertThat(db.brands.isOwnBrand(ENT_A, DONGYUE, "CONSTRUCTION_STEEL")).isTrue();

        apply(new UpdateBrand(DONGYUE, MaterialStatus.DISABLED, null));

        assertThat(db.lastAudit().targetEnterpriseId()).isEqualTo(ENT_A);
        assertThat(brand(DONGYUE).ownerEnterpriseId()).as("停用不解除关联").isEqualTo(ENT_A);
        assertThat(db.brands.isOwnBrand(ENT_A, DONGYUE, "CONSTRUCTION_STEEL")).isFalse();
        assertThat(db.brands.ownBrandIds(List.of(ENT_A), "CONSTRUCTION_STEEL")).isEmpty();
    }

    // ---------------------------------------------------------------- 同时进行的变更、回滚、留痕

    @Test
    void 校验以后被别人改过_生效时改不到行_什么都不写() {
        db.qualifications.put(ENT_A, List.of("CONSTRUCTION_STEEL"));
        // 读出来以后、动手之前，另一个变更先落了地（版本号变了）
        JdbcMillStore racing = new JdbcMillStore(db.biz, db.millNames) {
            @Override
            public Optional<Brand> findBrand(long brandId) {
                Optional<Brand> read = super.findBrand(brandId);
                db.admin.update("UPDATE " + db.itName("md_brand") + " SET row_version = row_version + 1 "
                        + "WHERE brand_id = ?", brandId);
                return read;
            }

            @Override
            public Optional<Mill> findMill(long millId) {
                Optional<Mill> read = super.findMill(millId);
                db.admin.update("UPDATE " + db.itName("md_mill") + " SET row_version = row_version + 1 "
                        + "WHERE mill_id = ?", millId);
                return read;
            }
        };
        MillChangeService late = new MillChangeService(racing, db.changeLogs, db.categories, db.qualifications,
                db.bizTransaction, db.ids, db.audit, db.events::add);
        int[] before = counts();

        assertRejected(() -> late.apply(new LinkBrand(DONGYUE, ENT_A, BASIS), MaterialItDb.context("MC-IT-2")),
                MaterialErrorCode.STATE_CHANGED);
        assertRejected(() -> late.apply(new SaveBrandMatching(HAICHUAN, List.of("SPECIAL_STEEL", "PIPE"),
                List.of("海川特钢")), MaterialItDb.context("MC-IT-3")), MaterialErrorCode.STATE_CHANGED);
        assertRejected(() -> late.apply(new UpdateMill(MILL_DONGYUE, "东岳钢铁股份", null),
                MaterialItDb.context("MC-IT-4")), MaterialErrorCode.STATE_CHANGED);

        assertThat(counts()).containsExactly(before);
        assertThat(brand(DONGYUE).linked()).isFalse();
        assertThat(view(HAICHUAN).categoryCodes()).containsExactly("SPECIAL_STEEL");
        assertThat(mill(MILL_DONGYUE).name()).isEqualTo("东岳钢铁");
        assertThat(db.events).isEmpty();
        assertThat(db.audit.rows()).extracting(InMemoryAuditLogger.Row::outcome).containsExactly(
                AuditOutcome.STARTED, AuditOutcome.FAILURE, AuditOutcome.STARTED, AuditOutcome.FAILURE,
                AuditOutcome.STARTED, AuditOutcome.FAILURE);
    }

    @Test
    void 两个变更抢同一个词或同一个厂名_唯一键拦下后到的_整个事务回滚() {
        // 校验时看不到别人刚占的词、刚建的生产厂家（两个变更同时校验都通过了），生效时由唯一键兜底
        JdbcMillStore blind = new JdbcMillStore(db.biz, db.millNames) {
            @Override
            public List<BrandWord> findWords(String categoryCode, Collection<String> norms) {
                return List.of();
            }

            @Override
            public Optional<Mill> findMillByNorm(String nameNorm) {
                return Optional.empty();
            }
        };
        MillChangeService late = new MillChangeService(blind, db.changeLogs, db.categories, db.qualifications,
                db.bizTransaction, db.ids, db.audit, db.events::add);
        int[] before = counts();

        assertRejected(() -> late.apply(new CreateBrand(MILL_HAICHUAN, "东岳", List.of("PIPE", "CONSTRUCTION_STEEL"),
                List.of("海川东岳"), null), MaterialItDb.context("MC-IT-2")), MaterialErrorCode.STATE_CHANGED);
        assertRejected(() -> late.apply(new SaveBrandMatching(HAICHUAN, List.of("SPECIAL_STEEL", "CONSTRUCTION_STEEL"),
                List.of("海川特钢", "DY")), MaterialItDb.context("MC-IT-3")), MaterialErrorCode.STATE_CHANGED);
        assertRejected(() -> late.apply(new CreateMill("金江 钢铁", null), MaterialItDb.context("MC-IT-4")),
                MaterialErrorCode.STATE_CHANGED);

        // 品牌、适用的大类、已经写进去的词、版本号都回滚了
        assertThat(counts()).containsExactly(before);
        assertThat(resolve("PIPE", "东岳")).isEmpty();
        assertThat(view(HAICHUAN).categoryCodes()).containsExactly("SPECIAL_STEEL");
        assertThat(brand(HAICHUAN).rowVersion()).isZero();
        assertThat(db.events).isEmpty();
        assertThat(db.audit.rows()).extracting(InMemoryAuditLogger.Row::outcome).containsExactly(
                AuditOutcome.STARTED, AuditOutcome.FAILURE, AuditOutcome.STARTED, AuditOutcome.FAILURE,
                AuditOutcome.STARTED, AuditOutcome.FAILURE);
    }

    @Test
    void 留不了痕就不生效_没有操作主体时拒绝_定时任务要指明自己是谁() {
        db.qualifications.put(ENT_A, List.of("CONSTRUCTION_STEEL"));
        db.audit.failWrites(true);
        assertThatThrownBy(() -> apply(new LinkBrand(DONGYUE, ENT_A, BASIS))).isInstanceOf(BizException.class);
        assertThat(brand(DONGYUE).linked()).isFalse();
        db.audit.failWrites(false);

        MaterialItDb.logout();
        assertRejected(() -> apply(new LinkBrand(DONGYUE, ENT_A, BASIS)), CommonErrorCode.UNAUTHENTICATED);
        assertThat(brand(DONGYUE).linked()).isFalse();

        // 到生效日期由定时任务执行：操作主体是系统任务，提交人记在变更日志里
        AuditActors.runAs(AuditActor.system("主数据变更生效"), () -> apply(new LinkBrand(DONGYUE, ENT_A, BASIS)));

        assertThat(brand(DONGYUE).ownerEnterpriseId()).isEqualTo(ENT_A);
        assertThat(db.audit.rows().get(db.audit.rows().size() - 1).actor().name()).isEqualTo("主数据变更生效");
        assertThat(logs().get(0).operatorName()).isEqualTo("集成测试");
    }
}
