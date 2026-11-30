package com.sdp.masterdata.material.persistence.biz;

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
import com.sdp.common.paging.KeysetPage;
import com.sdp.masterdata.material.MaterialChange;
import com.sdp.masterdata.material.MaterialChange.CreateGrade;
import com.sdp.masterdata.material.MaterialChange.SaveGradeAliases;
import com.sdp.masterdata.material.MaterialChange.UpdateGrade;
import com.sdp.masterdata.material.MaterialChangeLogEntry;
import com.sdp.masterdata.material.MaterialChangeLogEntry.Action;
import com.sdp.masterdata.material.MaterialChangeLogEntry.ObjectType;
import com.sdp.masterdata.material.MaterialChangeService;
import com.sdp.masterdata.material.MaterialChangeService.Outcome;
import com.sdp.masterdata.material.MaterialErrorCode;
import com.sdp.masterdata.material.MaterialEvent;
import com.sdp.masterdata.material.MaterialGrade;
import com.sdp.masterdata.material.MaterialGradeView;
import com.sdp.masterdata.material.MaterialStatus;
import com.sdp.masterdata.material.persistence.biz.JdbcMaterialStore.Word;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.util.ArrayList;
import java.util.Collection;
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
 * 材质牌号与别名：归到标准牌号、三种改动的校验和生效、留痕、事件，连真的 TiDB。
 * 表是照迁移脚本建的临时表（it_mat_grd_ 开头），每个用例开始前恢复成迁移脚本里的初始数据；被测的组件用 sdp_biz 账号。
 */
@SdpIntegrationTest
class MaterialChangeServiceIT {

    private static final long HRB400E = 720001;
    private static final long Q235B = 720005;
    private static final long Q355B = 720006;
    private static final long STEEL_45 = 720015;
    private static final long KTH330 = 720023;

    private static MaterialItDb db;
    private static MaterialChangeService service;
    private static List<String> seed;

    @BeforeAll
    static void createTables() {
        db = new MaterialItDb("grd");
        db.create();
        seed = db.seedStatements();
        service = db.materialChanges;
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

    private static Outcome apply(MaterialChange change) {
        return service.apply(change, MaterialItDb.context("MC-IT-1"));
    }

    private static List<MaterialChangeLogEntry> logs() {
        return db.changeLogs.page(null, 100).items();
    }

    private static MaterialGrade grade(long id) {
        return db.materialStore.findGrade(id).orElseThrow();
    }

    private static List<String> aliases(long gradeId) {
        return db.materials.withAliases(List.of(grade(gradeId))).get(0).aliases();
    }

    private static CreateGrade create(String code, String... aliases) {
        return new CreateGrade(code, null, null, null, null, null, null, List.of(aliases));
    }

    /** 改完以后各项和现在一样、只换状态。 */
    private static UpdateGrade withStatus(long gradeId, MaterialStatus status) {
        MaterialGrade g = grade(gradeId);
        return new UpdateGrade(gradeId, g.steelFamily(), g.standard(), g.gbGrade(), g.astmGrade(), g.jisGrade(),
                g.enGrade(), status);
    }

    /** 被拒绝的改动：校验和生效都报同一个错，什么都没写，审计里没有行，没有事件。 */
    private static void assertNothingHappens(MaterialChange change, ErrorCode expected) {
        int grades = db.count("md_material_grade");
        int words = db.count("md_material_alias");
        int logs = db.count("md_material_change_log");
        db.audit.clear();
        db.events.clear();

        assertRejected(() -> service.check(change), expected);
        assertRejected(() -> apply(change), expected);

        assertThat(db.count("md_material_grade")).isEqualTo(grades);
        assertThat(db.count("md_material_alias")).isEqualTo(words);
        assertThat(db.count("md_material_change_log")).isEqualTo(logs);
        assertThat(db.audit.rows()).isEmpty();
        assertThat(db.events).isEmpty();
    }

    // ---------------------------------------------------------------- 初始数据和归一

    @Test
    void 初始数据_23个牌号102个词_每个词都归得到自己的牌号() {
        assertThat(db.count("md_material_grade")).isEqualTo(23);
        assertThat(db.count("md_material_alias")).isEqualTo(102);

        List<MaterialGradeView> all = db.materials.page(null, 100).items();
        assertThat(all).hasSize(23).allSatisfy(view -> assertThat(view.grade().enabled()).isTrue());
        for (MaterialGradeView view : all) {
            assertThat(db.materials.resolve(view.grade().code())).map(MaterialGrade::gradeId)
                    .contains(view.grade().gradeId());
            for (String alias : view.aliases()) {
                assertThat(db.materials.resolve(alias)).as(alias).map(MaterialGrade::gradeId)
                        .contains(view.grade().gradeId());
            }
        }
        // 原型的牌号表里没有的那一个：只有名字
        MaterialGrade kth = grade(KTH330);
        assertThat(kth.code()).isEqualTo("KTH330-08");
        assertThat(kth.steelFamily()).isNull();
        assertThat(aliases(KTH330)).isEmpty();
        // 原型里“—”的对照存成空
        assertThat(grade(720003).enGrade()).isNull();
        assertThat(grade(HRB400E).astmGrade()).isEqualTo("A615 Gr.60");
        assertThat(aliases(HRB400E)).containsExactly("三级螺纹", "抗震螺纹", "HRB400", "Ⅲ级抗震", "400E");
    }

    @Test
    void 上报的写法归到标准牌号_标准牌号和别名都认_全角半角大小写空格不影响() {
        assertThat(db.materials.resolve("HRB400E")).map(MaterialGrade::code).contains("HRB400E");
        assertThat(db.materials.resolve("hrb400e")).map(MaterialGrade::code).contains("HRB400E");
        assertThat(db.materials.resolve("ＨＲＢ４００Ｅ")).map(MaterialGrade::code).contains("HRB400E");
        assertThat(db.materials.resolve(" HRB 400E ")).map(MaterialGrade::code).contains("HRB400E");
        assertThat(db.materials.resolve("三级螺纹")).map(MaterialGrade::code).contains("HRB400E");
        assertThat(db.materials.resolve("16mn")).map(MaterialGrade::code).contains("Q355B");
        assertThat(db.materials.resolve("45号钢")).map(MaterialGrade::code).contains("45#");
        // 标点是区别：20# 的别名“20”和“1020”各归各的，“20＃”（全角井号）归到 20#
        assertThat(db.materials.resolve("20＃")).map(MaterialGrade::code).contains("20#");
        assertThat(db.materials.resolve("DX51D+Z")).map(MaterialGrade::code).contains("DX51D+Z");
        assertThat(db.materials.resolve("DX51D")).map(MaterialGrade::code).contains("DX51D+Z");
    }

    @Test
    void 归不了的写法_没登记过的_空的_太长的_只是相近的() {
        assertThat(db.materials.resolve("Q999")).isEmpty();
        assertThat(db.materials.resolve(null)).isEmpty();
        assertThat(db.materials.resolve("  ")).isEmpty();
        assertThat(db.materials.resolve("Q".repeat(65))).isEmpty();
        // 不做模糊匹配
        assertThat(db.materials.resolve("HRB400E抗震")).isEmpty();
        assertThat(db.materials.resolve("HRB-400E")).isEmpty();
    }

    @Test
    void 一批写法一起归_键是上报的原样_归不了的不在结果里() {
        List<String> reported = new ArrayList<>(List.of("q235", "Q235B", "普碳", "不认识", " ", "SUS304"));
        reported.add(null);

        Map<String, MaterialGrade> result = db.materials.resolveAll(reported);

        assertThat(result.keySet()).containsExactly("q235", "Q235B", "普碳", "SUS304");
        assertThat(result.get("q235").gradeId()).isEqualTo(Q235B);
        assertThat(result.get("普碳").gradeId()).isEqualTo(Q235B);
        assertThat(result.get("SUS304").code()).isEqualTo("304");
        assertThat(db.materials.resolveAll(List.of())).isEmpty();

        List<String> tooMany = new ArrayList<>();
        for (int i = 0; i <= 1000; i++) {
            tooMany.add("写法" + i);
        }
        assertThatThrownBy(() -> db.materials.resolveAll(tooMany)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 按标准牌号取_原样比较_不看别名() {
        assertThat(db.materials.findByCode("Q235B")).map(MaterialGrade::gradeId).contains(Q235B);
        assertThat(db.materials.findByCode("q235b")).isEmpty();
        assertThat(db.materials.findByCode("Q235")).isEmpty();
        assertThat(db.materials.findByCode(null)).isEmpty();
    }

    @Test
    void 兼容性规则核对牌号_不存在的_停用的_只是别名的_都算不存在() {
        assertThat(db.materials.unknown(List.of("HRB400E", "Q235B", "KTH330-08", "20#"))).isEmpty();
        assertThat(db.materials.unknown(List.of())).isEmpty();
        assertThat(db.materials.unknown(List.of("HRB400E", "Q999", "Q235", "q235b")))
                .containsExactly("Q235", "Q999", "q235b");

        apply(withStatus(Q235B, MaterialStatus.DISABLED));
        assertThat(db.materials.unknown(List.of("HRB400E", "Q235B"))).containsExactly("Q235B");
    }

    @Test
    void 牌号列表_按标识翻页_带各自的别名() {
        KeysetPage<MaterialGradeView> first = db.materials.page(null, 10);
        assertThat(first.items()).hasSize(10);
        assertThat(first.items().get(0).grade().gradeId()).isEqualTo(HRB400E);
        assertThat(first.nextCursor()).isNotNull();

        KeysetPage<MaterialGradeView> second = db.materials.page(first.nextCursor(), 10);
        KeysetPage<MaterialGradeView> third = db.materials.page(second.nextCursor(), 10);
        assertThat(second.items()).hasSize(10);
        assertThat(third.items()).hasSize(3);
        assertThat(third.nextCursor()).isNull();

        List<Long> ids = new ArrayList<>();
        for (KeysetPage<MaterialGradeView> page : List.of(first, second, third)) {
            page.items().forEach(view -> ids.add(view.grade().gradeId()));
        }
        assertThat(ids).doesNotHaveDuplicates().isSorted().hasSize(23);
        assertThat(first.items().get(4).aliases()).containsExactly("Q235", "普碳", "A3", "235B");
    }

    // ---------------------------------------------------------------- 新增牌号

    @Test
    void 新增牌号_牌号和词都写进去_留痕_记日志_发事件() {
        Outcome outcome = apply(new CreateGrade(" Q420B ", "低合金高强度结构钢", "GB/T 1591", "Q420B", null, null,
                "S420N", List.of("Q420", " 420B ")));

        MaterialGrade created = grade(outcome.gradeId());
        assertThat(created.code()).isEqualTo("Q420B");
        assertThat(created.steelFamily()).isEqualTo("低合金高强度结构钢");
        assertThat(created.standard()).isEqualTo("GB/T 1591");
        assertThat(created.astmGrade()).isNull();
        assertThat(created.enabled()).isTrue();
        assertThat(created.rowVersion()).isZero();
        assertThat(aliases(created.gradeId())).containsExactly("Q420", "420B");
        assertThat(db.materials.resolve("q420")).map(MaterialGrade::gradeId).contains(created.gradeId());
        assertThat(db.materials.resolve("Ｑ４２０Ｂ")).map(MaterialGrade::gradeId).contains(created.gradeId());
        assertThat(db.materials.unknown(List.of("Q420B"))).isEmpty();

        AuditEvent audit = db.lastAudit();
        assertThat(audit.action()).isEqualTo(AuditAction.MASTER_DATA_CHANGE);
        assertThat(audit.objectType()).isEqualTo("MATERIAL_GRADE");
        assertThat(audit.objectId()).isEqualTo(Long.toString(created.gradeId()));
        assertThat(audit.refNo()).isEqualTo("MC-IT-1");
        assertThat(audit.reason()).isEqualTo("集成测试的变更原因");
        assertThat(audit.before().isEmpty()).isTrue();
        assertThat(audit.after().asMap()).containsEntry("标准牌号", "Q420B").containsEntry("别名", "Q420、420B")
                .containsEntry("状态", "ENABLED");
        assertThat(db.audit.rows()).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);

        MaterialChangeLogEntry log = logs().get(0);
        assertThat(log.objectType()).isEqualTo(ObjectType.GRADE);
        assertThat(log.objectId()).isEqualTo(Long.toString(created.gradeId()));
        assertThat(log.objectName()).isEqualTo("Q420B");
        assertThat(log.action()).isEqualTo(Action.CREATE);
        assertThat(log.content()).contains("Q420B").contains("Q420、420B");
        assertThat(log.changeRef()).isEqualTo("MC-IT-1");
        assertThat(log.operatorName()).isEqualTo("集成测试");
        assertThat(log.impact()).isEqualTo("影响评估：没有影响");
        assertThat(log.occurredAt()).isNotNull();

        assertThat(db.events(MaterialEvent.GradeChanged.class))
                .containsExactly(new MaterialEvent.GradeChanged(created.gradeId(), "Q420B", Action.CREATE));
    }

    @Test
    void 新增牌号_和已有的标准牌号或别名是同一个写法的拒绝() {
        assertNothingHappens(create("Q235B"), MaterialErrorCode.GRADE_CONFLICT);
        assertNothingHappens(create("q235b"), MaterialErrorCode.GRADE_CONFLICT);
        assertNothingHappens(create("Ｑ２３５Ｂ"), MaterialErrorCode.GRADE_CONFLICT);
        // 新牌号的写法已经是别的牌号的别名
        assertNothingHappens(create("Q235"), MaterialErrorCode.GRADE_CONFLICT);
        assertNothingHappens(create("16MN"), MaterialErrorCode.GRADE_CONFLICT);
    }

    @Test
    void 新增牌号_别名已经归在别的牌号下的拒绝_一个写法只能归到一个牌号() {
        assertNothingHappens(create("Q420B", "低合金"), MaterialErrorCode.GRADE_ALIAS_CONFLICT);
        assertNothingHappens(create("Q420B", "Q420", "q355b"), MaterialErrorCode.GRADE_ALIAS_CONFLICT);
        assertThatThrownBy(() -> service.check(create("Q420B", "16Mn"))).hasMessageContaining("16Mn")
                .hasMessageContaining("Q355B");
    }

    @Test
    void 新增牌号_写法不对的拒绝() {
        assertNothingHappens(create(" "), MaterialErrorCode.CHANGE_INVALID);
        assertNothingHappens(create("Q".repeat(65)), MaterialErrorCode.CHANGE_INVALID);
        assertNothingHappens(create("Q420B", "q420b"), MaterialErrorCode.CHANGE_INVALID);
        assertNothingHappens(create("Q420B", "Q420", "q 420"), MaterialErrorCode.CHANGE_INVALID);
        assertNothingHappens(new CreateGrade("Q420B", "钢".repeat(65), null, null, null, null, null, List.of()),
                MaterialErrorCode.CHANGE_INVALID);
    }

    // ---------------------------------------------------------------- 修改、启用、停用

    @Test
    void 修改牌号_钢种和对照能改_标准牌号不变_版本号加一() {
        apply(new UpdateGrade(KTH330, "可锻铸铁", "GB/T 9440", "KTH330-08", null, "FCMB 31-08", null,
                MaterialStatus.ENABLED));

        MaterialGrade after = grade(KTH330);
        assertThat(after.code()).isEqualTo("KTH330-08");
        assertThat(after.steelFamily()).isEqualTo("可锻铸铁");
        assertThat(after.standard()).isEqualTo("GB/T 9440");
        assertThat(after.jisGrade()).isEqualTo("FCMB 31-08");
        assertThat(after.rowVersion()).isEqualTo(1);
        assertThat(logs().get(0).action()).isEqualTo(Action.UPDATE);
        assertThat(logs().get(0).content()).contains("钢种从“空”改成“可锻铸铁”");
        // 审计组件把没有值的一项记成“（空）”
        assertThat(db.lastAudit().before().asMap()).containsEntry("钢种", "（空）");
        assertThat(db.lastAudit().after().asMap()).containsEntry("钢种", "可锻铸铁");
        assertThat(db.events(MaterialEvent.GradeChanged.class))
                .containsExactly(new MaterialEvent.GradeChanged(KTH330, "KTH330-08", Action.UPDATE));

        // 给 null 就是改成空
        apply(new UpdateGrade(KTH330, null, null, "KTH330-08", null, null, null, MaterialStatus.ENABLED));
        assertThat(grade(KTH330).steelFamily()).isNull();
        assertThat(grade(KTH330).jisGrade()).isNull();
    }

    @Test
    void 修改牌号_没有变化的_牌号不存在的_没写状态的_拒绝() {
        assertNothingHappens(withStatus(Q235B, MaterialStatus.ENABLED), MaterialErrorCode.NO_CHANGE);
        assertNothingHappens(new UpdateGrade(1L, null, null, null, null, null, null, MaterialStatus.ENABLED),
                MaterialErrorCode.GRADE_NOT_FOUND);
        assertNothingHappens(withStatus(Q235B, null), MaterialErrorCode.CHANGE_INVALID);
    }

    @Test
    void 停用牌号_上报的写法归不到它_它的词仍然占着_再启用就恢复() {
        apply(withStatus(Q235B, MaterialStatus.DISABLED));

        assertThat(grade(Q235B).enabled()).isFalse();
        assertThat(db.materials.resolve("Q235B")).isEmpty();
        assertThat(db.materials.resolve("普碳")).isEmpty();
        assertThat(db.materials.resolveAll(List.of("普碳", "HRB400E")).keySet()).containsExactly("HRB400E");
        assertThat(db.materials.findByCode("Q235B")).map(MaterialGrade::enabled).contains(false);
        assertThat(logs().get(0).action()).isEqualTo(Action.DISABLE);
        assertThat(db.lastAudit().summary()).isEqualTo("停用材质牌号");
        // 停用的牌号的词不放出来
        assertNothingHappens(create("Q235B"), MaterialErrorCode.GRADE_CONFLICT);
        assertNothingHappens(create("Q420B", "普碳"), MaterialErrorCode.GRADE_ALIAS_CONFLICT);

        apply(withStatus(Q235B, MaterialStatus.ENABLED));

        assertThat(db.materials.resolve("普碳")).map(MaterialGrade::gradeId).contains(Q235B);
        assertThat(logs().get(0).action()).isEqualTo(Action.ENABLE);
    }

    // ---------------------------------------------------------------- 别名

    @Test
    void 保存别名_给的是完整的一组_加的加去的去() {
        apply(new SaveGradeAliases(Q235B, List.of("Q235", "普碳", "Q235-B", "SS400")));

        assertThat(aliases(Q235B)).containsExactly("Q235", "普碳", "Q235-B", "SS400");
        assertThat(db.materials.resolve("ss400")).map(MaterialGrade::gradeId).contains(Q235B);
        assertThat(db.materials.resolve("A3")).isEmpty();
        assertThat(db.materials.resolve("235B")).isEmpty();
        assertThat(grade(Q235B).rowVersion()).isEqualTo(1);
        MaterialChangeLogEntry log = logs().get(0);
        assertThat(log.action()).isEqualTo(Action.ALIAS);
        assertThat(log.content()).contains("加了 Q235-B、SS400").contains("去掉了 A3、235B");
        assertThat(db.lastAudit().before().asMap()).containsEntry("别名", "Q235、普碳、A3、235B");
        assertThat(db.lastAudit().after().asMap()).containsEntry("别名", "Q235、普碳、Q235-B、SS400");
        assertThat(db.events(MaterialEvent.GradeChanged.class))
                .containsExactly(new MaterialEvent.GradeChanged(Q235B, "Q235B", Action.ALIAS));

        // 去掉的别名放出来了，别的牌号可以用
        apply(new SaveGradeAliases(KTH330, List.of("A3")));
        assertThat(db.materials.resolve("a3")).map(MaterialGrade::gradeId).contains(KTH330);

        // 全部去掉
        apply(new SaveGradeAliases(KTH330, List.of()));
        assertThat(aliases(KTH330)).isEmpty();
        assertThat(db.materials.resolve("KTH330-08")).map(MaterialGrade::gradeId).contains(KTH330);
    }

    @Test
    void 保存别名_只改大小写也算换了一个别名() {
        apply(new SaveGradeAliases(Q235B, List.of("q235", "普碳", "A3", "235B")));

        assertThat(aliases(Q235B)).containsExactlyInAnyOrder("q235", "普碳", "A3", "235B");
        assertThat(db.materials.resolve("Q235")).map(MaterialGrade::gradeId).contains(Q235B);
        assertThat(db.count("md_material_alias")).isEqualTo(102);
    }

    @Test
    void 保存别名_和别的牌号的写法相同的_和自己的标准牌号相同的_没有变化的_拒绝() {
        assertNothingHappens(new SaveGradeAliases(Q235B, List.of("Q235", "普碳", "A3", "235B", "16Mn")),
                MaterialErrorCode.GRADE_ALIAS_CONFLICT);
        assertNothingHappens(new SaveGradeAliases(Q235B, List.of("Q355B")), MaterialErrorCode.GRADE_ALIAS_CONFLICT);
        assertNothingHappens(new SaveGradeAliases(Q235B, List.of("q235b")), MaterialErrorCode.CHANGE_INVALID);
        assertNothingHappens(new SaveGradeAliases(Q235B, List.of("Q235", "普碳", "A3", "235B")),
                MaterialErrorCode.NO_CHANGE);
        assertNothingHappens(new SaveGradeAliases(KTH330, List.of()), MaterialErrorCode.NO_CHANGE);
        assertNothingHappens(new SaveGradeAliases(1L, List.of("X")), MaterialErrorCode.GRADE_NOT_FOUND);
    }

    // ---------------------------------------------------------------- 同时进行的变更、回滚、留痕

    @Test
    void 校验以后被别人改过_生效时改不到行_什么都不写() {
        // 读出牌号以后、动手之前，另一个变更先落了地（版本号变了）
        JdbcMaterialStore racing = new JdbcMaterialStore(db.biz, db.materialNames) {
            @Override
            public Optional<MaterialGrade> findGrade(long gradeId) {
                Optional<MaterialGrade> read = super.findGrade(gradeId);
                db.admin.update("UPDATE " + db.itName("md_material_grade")
                        + " SET row_version = row_version + 1 WHERE grade_id = ?", gradeId);
                return read;
            }
        };
        MaterialChangeService late = new MaterialChangeService(racing, db.changeLogs, db.bizTransaction, db.ids,
                db.audit, db.events::add);

        assertRejected(() -> late.apply(new SaveGradeAliases(Q355B, List.of("Q345B")), MaterialItDb.context("MC-IT-2")),
                MaterialErrorCode.STATE_CHANGED);
        assertRejected(() -> late.apply(new UpdateGrade(Q355B, "改了", null, null, null, null, null,
                MaterialStatus.ENABLED), MaterialItDb.context("MC-IT-3")), MaterialErrorCode.STATE_CHANGED);

        assertThat(aliases(Q355B)).containsExactly("Q345B", "16Mn", "低合金", "355B");
        assertThat(grade(Q355B).steelFamily()).isEqualTo("低合金高强度结构钢");
        assertThat(logs()).isEmpty();
        assertThat(db.events).isEmpty();
        assertThat(db.audit.rows()).extracting(InMemoryAuditLogger.Row::outcome).containsExactly(
                AuditOutcome.STARTED, AuditOutcome.FAILURE, AuditOutcome.STARTED, AuditOutcome.FAILURE);
    }

    @Test
    void 两个变更抢同一个词_唯一键拦下后到的_整个事务回滚() {
        // 校验时看不到别人刚占的词（两个变更同时校验都通过了），生效时由唯一键兜底
        JdbcMaterialStore blind = new JdbcMaterialStore(db.biz, db.materialNames) {
            @Override
            public List<Word> findWords(Collection<String> norms) {
                return List.of();
            }
        };
        MaterialChangeService late = new MaterialChangeService(blind, db.changeLogs, db.bizTransaction, db.ids,
                db.audit, db.events::add);
        int grades = db.count("md_material_grade");
        int words = db.count("md_material_alias");

        assertRejected(() -> late.apply(create("Q420B", "Q420", "16Mn"), MaterialItDb.context("MC-IT-2")),
                MaterialErrorCode.STATE_CHANGED);
        assertRejected(() -> late.apply(new SaveGradeAliases(KTH330, List.of("普碳")), MaterialItDb.context("MC-IT-3")),
                MaterialErrorCode.STATE_CHANGED);

        // 牌号、已经写进去的词、版本号都回滚了
        assertThat(db.count("md_material_grade")).isEqualTo(grades);
        assertThat(db.count("md_material_alias")).isEqualTo(words);
        assertThat(db.materials.findByCode("Q420B")).isEmpty();
        assertThat(grade(KTH330).rowVersion()).isZero();
        assertThat(logs()).isEmpty();
        assertThat(db.events).isEmpty();
        assertThat(db.audit.rows()).extracting(InMemoryAuditLogger.Row::outcome).containsExactly(
                AuditOutcome.STARTED, AuditOutcome.FAILURE, AuditOutcome.STARTED, AuditOutcome.FAILURE);
    }

    @Test
    void 留不了痕就不生效_没有操作主体时拒绝_定时任务要指明自己是谁() {
        db.audit.failWrites(true);
        assertThatThrownBy(() -> apply(new SaveGradeAliases(STEEL_45, List.of("45钢")))).isInstanceOf(BizException.class);
        assertThat(aliases(STEEL_45)).contains("45 号钢").doesNotContain("45钢");
        db.audit.failWrites(false);

        MaterialItDb.logout();
        assertRejected(() -> apply(new SaveGradeAliases(STEEL_45, List.of("45钢"))), CommonErrorCode.UNAUTHENTICATED);
        assertThat(aliases(STEEL_45)).doesNotContain("45钢");

        // 到生效日期由定时任务执行：操作主体是系统任务，提交人记在变更日志里
        AuditActors.runAs(AuditActor.system("主数据变更生效"), () -> apply(new SaveGradeAliases(STEEL_45,
                List.of("45钢"))));

        assertThat(aliases(STEEL_45)).containsExactly("45钢");
        assertThat(db.audit.rows().get(db.audit.rows().size() - 1).actor().name()).isEqualTo("主数据变更生效");
        assertThat(logs().get(0).operatorName()).isEqualTo("集成测试");
    }

    // ---------------------------------------------------------------- 变更日志

    @Test
    void 变更日志_从新到旧_能接着往下翻() {
        apply(create("Q420B"));
        apply(new SaveGradeAliases(Q235B, List.of("Q235")));
        apply(withStatus(KTH330, MaterialStatus.DISABLED));
        apply(withStatus(KTH330, MaterialStatus.ENABLED));

        KeysetPage<MaterialChangeLogEntry> first = db.changeLogs.page(null, 3);
        assertThat(first.items()).extracting(MaterialChangeLogEntry::action)
                .containsExactly(Action.ENABLE, Action.DISABLE, Action.ALIAS);
        assertThat(first.nextCursor()).isNotNull();

        KeysetPage<MaterialChangeLogEntry> second = db.changeLogs.page(first.nextCursor(), 3);
        assertThat(second.items()).extracting(MaterialChangeLogEntry::action).containsExactly(Action.CREATE);
        assertThat(second.nextCursor()).isNull();
    }
}
