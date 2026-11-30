package com.sdp.masterdata.dimension.persistence.biz;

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
import com.sdp.masterdata.category.CategoryErrorCode;
import com.sdp.masterdata.dimension.BandScheme;
import com.sdp.masterdata.dimension.DimDef.SpecNorm;
import com.sdp.masterdata.dimension.DimensionChange;
import com.sdp.masterdata.dimension.DimensionChange.AddAlias;
import com.sdp.masterdata.dimension.DimensionChange.AddDnEntry;
import com.sdp.masterdata.dimension.DimensionChange.AddStdValue;
import com.sdp.masterdata.dimension.DimensionChange.AdjustTolerance;
import com.sdp.masterdata.dimension.DimensionChange.BandDraft;
import com.sdp.masterdata.dimension.DimensionChange.DissolveMergeGroup;
import com.sdp.masterdata.dimension.DimensionChange.DropCandidate;
import com.sdp.masterdata.dimension.DimensionChange.PublishBandScheme;
import com.sdp.masterdata.dimension.DimensionChange.RegisterCandidate;
import com.sdp.masterdata.dimension.DimensionChange.RemoveAlias;
import com.sdp.masterdata.dimension.DimensionChange.RemoveDnEntry;
import com.sdp.masterdata.dimension.DimensionChange.SaveMergeGroup;
import com.sdp.masterdata.dimension.DimensionChange.SaveTheoryWeight;
import com.sdp.masterdata.dimension.DimensionChange.SetStdValueStatus;
import com.sdp.masterdata.dimension.DimensionChangeContext;
import com.sdp.masterdata.dimension.DimensionChangeLogEntry;
import com.sdp.masterdata.dimension.DimensionChangeLogEntry.ChangeType;
import com.sdp.masterdata.dimension.DimensionChangeLogEntry.HistoryHandling;
import com.sdp.masterdata.dimension.DimensionChangeLogEntry.ObjectType;
import com.sdp.masterdata.dimension.DimensionChangeService;
import com.sdp.masterdata.dimension.DimensionChangeService.Outcome;
import com.sdp.masterdata.dimension.DimensionErrorCode;
import com.sdp.masterdata.dimension.DimensionEvent;
import com.sdp.masterdata.dimension.DnEntry;
import com.sdp.masterdata.dimension.MergeGroup;
import com.sdp.masterdata.dimension.NormalizedSpec;
import com.sdp.masterdata.dimension.NormalizedSpec.Kind;
import com.sdp.masterdata.dimension.SpecKeys;
import com.sdp.masterdata.dimension.StdAlias;
import com.sdp.masterdata.dimension.StdValue;
import com.sdp.masterdata.dimension.TheoryWeight;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
 * 统计维度、分段与取值表的十三种改动：校验、生效、变更日志、留痕、事件，连真的 TiDB。
 * 表是照迁移脚本建的临时表（it_dim_chg_ 开头），每个用例开始前恢复成迁移脚本里的初始数据；被测的组件用 sdp_biz 账号。
 */
@SdpIntegrationTest
class DimensionChangeServiceIT {

    private static final long REBAR = 700101;
    private static final long HOT_COIL = 700201;
    private static final long WELDED_PIPE = 700501;
    private static final long SEAMLESS_PIPE = 700503;
    private static final long SQUARE_TUBE = 700504;
    private static final long GALVANIZED_SQUARE = 700505;
    private static final long H_BEAM = 700601;
    private static final long I_BEAM = 700602;
    private static final long CARBON_STEEL = 700701;
    private static final long LONG_TAIL = 700199;

    private static final long CONSTRUCTION_SPEC = 71011;
    private static final long THICKNESS = 71021;
    private static final long PIPE_SPEC = 71031;
    private static final long WALL = 71032;
    private static final long SECTION_SPEC = 71041;
    private static final long SECTION_DIM2 = 71042;
    private static final long OTHER_SPEC = 71051;

    private static final LocalDate EFFECTIVE = LocalDate.of(2027, 1, 1);
    private static final List<String> TABLES = List.of("md_dim_def", "md_dim_rollup", "md_dim_band_scheme",
            "md_dim_band", "md_dim_band_member", "md_dim_std_value", "md_dim_std_alias", "md_dim_dn_map",
            "md_dim_merge_group", "md_dim_theory_weight", "md_dim_change_log");

    private static DimensionItDb db;
    private static DimensionChangeService service;
    private static List<String> seed;

    @BeforeAll
    static void createTables() {
        db = new DimensionItDb("chg");
        db.create();
        seed = new ArrayList<>();
        for (String statement : DimensionItDb.statements("V118__md_dim_seed.sql")) {
            String text = statement;
            // 名字长的在前，换表名时不会把长名字的前半截换掉
            for (String table : List.of("md_dim_band_scheme", "md_dim_band_member", "md_dim_band", "md_dim_def",
                    "md_dim_rollup", "md_dim_std_value", "md_dim_dn_map", "md_dim_merge_group",
                    "md_dim_theory_weight")) {
                text = text.replaceAll("\\b" + table + "\\b", db.itName(table));
            }
            seed.add(text);
        }
        service = db.changes;
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    @BeforeEach
    void restore() {
        for (String table : TABLES) {
            db.admin.update("DELETE FROM " + db.itName(table));
        }
        seed.forEach(db.admin::execute);
        db.audit.clear();
        db.events.clear();
        db.tolerance = new BigDecimal("0.5");
        DimensionItDb.login();
    }

    @AfterEach
    void logout() {
        DimensionItDb.logout();
    }

    // ---------------------------------------------------------------- 小工具

    private static void assertRejected(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(expected));
    }

    private static Outcome apply(DimensionChange change) {
        return service.apply(change, DimensionItDb.context("MD-IT-1"));
    }

    private static List<DimensionChangeLogEntry> logs() {
        return db.changeLogs.page(null, 100).items();
    }

    private static DimensionChangeLogEntry lastLog() {
        return logs().get(0);
    }

    private static DimensionEvent lastEvent() {
        List<DimensionEvent> events = db.dimensionEvents();
        return events.get(events.size() - 1);
    }

    private static Map<String, Integer> counts() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        TABLES.forEach(table -> counts.put(table, db.count(table)));
        return counts;
    }

    private static StdValue value(long productId, long dimId, String code) {
        return db.store.findValueByKey(productId, dimId, SpecKeys.key(code)).orElseThrow();
    }

    private static NormalizedSpec normalize(long productId, String raw) {
        return normalize(productId, raw, StdAlias.ALL_ENTERPRISES);
    }

    private static NormalizedSpec normalize(long productId, String raw, long enterpriseId) {
        return db.directory.normalize(productId, raw, enterpriseId).orElseThrow();
    }

    private static BandDraft cut(String name, String lower) {
        return new BandDraft(name, lower == null ? null : new BigDecimal(lower), List.of());
    }

    private static BandDraft group(String name, String... members) {
        return new BandDraft(name, null, List.of(members));
    }

    /** 被拒绝的改动：校验和生效都报同一个错，什么都没写，没有留痕，没有事件。 */
    private static void assertNothingHappens(DimensionChange change, ErrorCode expected) {
        Map<String, Integer> before = counts();
        db.audit.clear();
        db.events.clear();

        assertRejected(() -> service.check(change), expected);
        assertRejected(() -> apply(change), expected);

        assertThat(counts()).isEqualTo(before);
        assertThat(db.audit.rows()).isEmpty();
        assertThat(db.events).isEmpty();
    }

    /** 一次生效的改动留下的东西：变更日志一行、审计“开始”和“成功”各一行、领域事件一个，三样对得上。 */
    private static DimensionChangeLogEntry assertRecorded(Outcome outcome, ChangeType type, ObjectType objectType,
            HistoryHandling history, String auditType) {
        DimensionChangeLogEntry log = db.changeLogs.find(outcome.logId()).orElseThrow();
        assertThat(log).isEqualTo(lastLog());
        assertThat(log.changeType()).isEqualTo(type);
        assertThat(log.objectType()).isEqualTo(objectType);
        assertThat(log.historyHandling()).isEqualTo(history);
        assertThat(log.changeRef()).isEqualTo("MD-IT-1");
        assertThat(log.operatorName()).isEqualTo("集成测试");
        assertThat(log.impact()).isEqualTo("影响评估：没有影响");
        assertThat(log.reviewedAt()).isEqualTo(DimensionItDb.REVIEWED_AT);
        assertThat(log.occurredAt()).isNotNull();
        assertThat(log.content()).isNotBlank();
        assertThat(db.admin.queryForObject("SELECT operator_id FROM " + db.itName("md_dim_change_log")
                + " WHERE log_id = ?", Long.class, outcome.logId())).isEqualTo(DimensionItDb.OPERATOR_ID);

        List<InMemoryAuditLogger.Row> rows = db.audit.rows();
        assertThat(rows.subList(rows.size() - 2, rows.size())).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        AuditEvent audit = db.lastAudit();
        assertThat(audit.action()).isEqualTo(AuditAction.MASTER_DATA_CHANGE);
        assertThat(audit.objectType()).isEqualTo(auditType);
        assertThat(audit.refNo()).isEqualTo("MD-IT-1");
        assertThat(audit.reason()).isEqualTo("集成测试的变更原因");
        assertThat(audit.summary()).isNotBlank();
        if (outcome.objectId() != null) {
            assertThat(audit.objectId()).isEqualTo(Long.toString(outcome.objectId()));
            assertThat(log.objectId()).isEqualTo(Long.toString(outcome.objectId()));
        }

        DimensionEvent event = lastEvent();
        assertThat(event.logId()).isEqualTo(outcome.logId());
        assertThat(event.changeType()).isEqualTo(type);
        assertThat(event.objectType()).isEqualTo(objectType);
        assertThat(event.historyHandling()).isEqualTo(history);
        assertThat(event.fromPending()).isEqualTo(log.fromPending());
        assertThat(event.productId()).isEqualTo(log.productId());
        assertThat(event.dimId()).isEqualTo(log.dimId());
        assertThat(event.targetCode()).isEqualTo(log.targetCode());
        assertThat(event.changeRef()).isEqualTo("MD-IT-1");
        return log;
    }

    // ---------------------------------------------------------------- 标准规格清单、标准取值表

    @Test
    void 标准规格清单新增规格_整理成标准写法_之后的数据能归一_在历史回补的范围内() {
        assertThat(normalize(SQUARE_TUBE, "120*80*3.0").pending()).isTrue();

        Outcome outcome = apply(new AddStdValue(SQUARE_TUBE, PIPE_SPEC, "120×80", null, "120x80", 6));

        StdValue added = db.store.findValue(outcome.objectId()).orElseThrow();
        assertThat(added.code()).isEqualTo("80*120");
        assertThat(added.matchKey()).isEqualTo("80*120");
        assertThat(added.numValue()).isNull();
        assertThat(added.displayName()).isEqualTo("80*120");
        assertThat(added.status()).isEqualTo(StdValue.Status.ENABLED);
        assertThat(added.rowVersion()).isZero();
        assertThat(added.sortNo()).as("排在清单的最后").isEqualTo(value(SQUARE_TUBE, PIPE_SPEC, "150*150").sortNo() + 10);

        DimensionChangeLogEntry log = assertRecorded(outcome, ChangeType.SPEC_ADD, ObjectType.STD_VALUE,
                HistoryHandling.BACKFILL, "DIM_STD_VALUE");
        assertThat(log.fromPending()).isTrue();
        assertThat(log.rawText()).isEqualTo("120x80");
        assertThat(log.targetCode()).isEqualTo("80*120");
        assertThat(log.productId()).isEqualTo(SQUARE_TUBE);
        assertThat(log.dimId()).isEqualTo(PIPE_SPEC);
        assertThat(log.enterpriseId()).isZero();
        assertThat(log.content()).contains("方矩管").contains("80*120").contains("6 家");
        assertThat(db.lastAudit().after().asMap()).containsEntry("标准写法", "80*120").containsEntry("状态", "ENABLED");
        assertThat(db.lastAudit().before().isEmpty()).isTrue();

        NormalizedSpec now = normalize(SQUARE_TUBE, "120*80*3.0");
        assertThat(now.pending()).isFalse();
        assertThat(now.specCode()).isEqualTo("80*120");
        // 清单是按品名的：同一族的另一个品名没有加
        assertThat(normalize(GALVANIZED_SQUARE, "120*80*3.0").pending()).isTrue();
    }

    @Test
    void 标准取值表新增取值_之后的数据落到这个取值_不在回补范围内只能申请重算() {
        assertThat(normalize(HOT_COIL, "6.0*1250*C").dim1().kind()).isEqualTo(Kind.OTHER);

        Outcome outcome = apply(new AddStdValue(HOT_COIL, THICKNESS, "6.00", null, null, null));

        StdValue added = db.store.findValue(outcome.objectId()).orElseThrow();
        assertThat(added.code()).isEqualTo("6");
        assertThat(added.numValue()).isEqualByComparingTo("6");
        assertThat(added.displayName()).isEqualTo("6.0");
        DimensionChangeLogEntry log = assertRecorded(outcome, ChangeType.VALUE_ADD, ObjectType.STD_VALUE,
                HistoryHandling.RECALC, "DIM_STD_VALUE");
        assertThat(log.fromPending()).isFalse();
        assertThat(log.rawText()).isEqualTo("6");
        assertThat(log.targetCode()).isEqualTo("6");

        NormalizedSpec now = normalize(HOT_COIL, "6.0*1250*C");
        assertThat(now.dim1().kind()).isEqualTo(Kind.MATCHED);
        assertThat(now.dim1().label()).isEqualTo("6.0");
    }

    @Test
    void 新增规格和取值_不合规则的各有各的错误码() {
        // 已经有了：启用的、停用的都算
        assertNothingHappens(new AddStdValue(SQUARE_TUBE, PIPE_SPEC, "100*50", null, null, null),
                DimensionErrorCode.VALUE_CONFLICT);
        apply(new SetStdValueStatus(value(HOT_COIL, THICKNESS, "2.75").valueId(), false));
        assertNothingHappens(new AddStdValue(HOT_COIL, THICKNESS, "2.750", null, null, null),
                DimensionErrorCode.VALUE_CONFLICT);
        // 品名、维度
        assertNothingHappens(new AddStdValue(1, PIPE_SPEC, "50*100", null, null, null),
                CategoryErrorCode.PRODUCT_NOT_FOUND);
        assertNothingHappens(new AddStdValue(SQUARE_TUBE, THICKNESS, "2.0", null, null, null),
                DimensionErrorCode.DIM_NOT_FOUND);
        assertNothingHappens(new AddStdValue(LONG_TAIL, OTHER_SPEC, "Φ12", null, null, null),
                DimensionErrorCode.DIM_NOT_FOUND);
        // 型材的第二维度不在取值表里维护
        assertNothingHappens(new AddStdValue(I_BEAM, SECTION_DIM2, "0.97", null, null, null),
                DimensionErrorCode.VALUE_SOURCE_NOT_LISTED);
        // 写法
        assertNothingHappens(new AddStdValue(SQUARE_TUBE, PIPE_SPEC, "DN50", null, null, null),
                DimensionErrorCode.CHANGE_INVALID);
        assertNothingHappens(new AddStdValue(HOT_COIL, THICKNESS, "2.755", null, null, null),
                DimensionErrorCode.CHANGE_INVALID);
        assertNothingHappens(new AddStdValue(HOT_COIL, THICKNESS, "6", null, null, -1),
                DimensionErrorCode.CHANGE_INVALID);
        assertNothingHappens(new AddStdValue(HOT_COIL, THICKNESS, "6", null, " ", null),
                DimensionErrorCode.CHANGE_INVALID);
        // 按公称口径的品名：公称口径要先在对照表里有
        assertNothingHappens(new AddStdValue(WELDED_PIPE, PIPE_SPEC, "DN250", null, null, null),
                DimensionErrorCode.DN_NOT_FOUND);
        // 这种写法已经登记成了别的取值的别名
        apply(new AddAlias(value(SEAMLESS_PIPE, PIPE_SPEC, "Φ108").valueId(), "Φ110", 0, false));
        assertNothingHappens(new AddStdValue(SEAMLESS_PIPE, PIPE_SPEC, "Φ110", null, null, null),
                DimensionErrorCode.ALIAS_CONFLICT);
    }

    @Test
    void 候选取值_登记以后不参与归一_入表以后才算_也可以忽略() {
        Outcome registered = apply(new RegisterCandidate(HOT_COIL, THICKNESS, "6.5"));

        StdValue candidate = db.store.findValue(registered.objectId()).orElseThrow();
        assertThat(candidate.status()).isEqualTo(StdValue.Status.CANDIDATE);
        assertThat(candidate.displayName()).isEqualTo("6.5");
        DimensionChangeLogEntry log = assertRecorded(registered, ChangeType.CANDIDATE_ADD, ObjectType.STD_VALUE,
                HistoryHandling.NONE, "DIM_STD_VALUE");
        assertThat(log.rawText()).isEqualTo("6.5");
        // 候选的还不单独成行
        assertThat(normalize(HOT_COIL, "6.5*1250*C").dim1().kind()).isEqualTo(Kind.OTHER);
        assertThat(db.directory.stdValues(HOT_COIL, "THICKNESS")).extracting(StdValue::code).doesNotContain("6.5");
        assertThat(db.admins.product(HOT_COIL).dim("THICKNESS").orElseThrow().values())
                .extracting(StdValue::code).contains("6.5");

        // 入表：还是原来那一行，转成已启用
        Outcome enabled = apply(new AddStdValue(HOT_COIL, THICKNESS, "6.5", null, null, 5));
        assertThat(enabled.objectId()).isEqualTo(registered.objectId());
        StdValue now = db.store.findValue(registered.objectId()).orElseThrow();
        assertThat(now.status()).isEqualTo(StdValue.Status.ENABLED);
        assertThat(now.rowVersion()).isEqualTo(1);
        assertThat(now.sortNo()).isEqualTo(candidate.sortNo());
        DimensionChangeLogEntry added = assertRecorded(enabled, ChangeType.VALUE_ADD, ObjectType.STD_VALUE,
                HistoryHandling.RECALC, "DIM_STD_VALUE");
        assertThat(added.content()).contains("候选入表").contains("5 家");
        assertThat(db.lastAudit().before().asMap()).containsEntry("状态", "CANDIDATE");
        assertThat(db.lastAudit().summary()).isEqualTo("候选取值入表");
        assertThat(normalize(HOT_COIL, "6.5*1250*C").dim1().kind()).isEqualTo(Kind.MATCHED);

        // 忽略：从表里去掉，以后还可以再登记
        Outcome other = apply(new RegisterCandidate(HOT_COIL, THICKNESS, "8.5"));
        Outcome dropped = apply(new DropCandidate(other.objectId()));
        assertThat(db.store.findValue(other.objectId())).isEmpty();
        DimensionChangeLogEntry drop = assertRecorded(dropped, ChangeType.CANDIDATE_DROP, ObjectType.STD_VALUE,
                HistoryHandling.NONE, "DIM_STD_VALUE");
        assertThat(drop.targetCode()).isNull();
        assertThat(drop.rawText()).isEqualTo("8.5");
        assertThat(db.lastAudit().after().isEmpty()).isTrue();
        apply(new RegisterCandidate(HOT_COIL, THICKNESS, "8.5"));
    }

    @Test
    void 候选取值_只有取值表的维度有_已经在表里的不能再登记_不是候选的不能忽略() {
        // 管材的规格对不上清单的不进候选，进待归一队列（MD-34）
        assertNothingHappens(new RegisterCandidate(WELDED_PIPE, PIPE_SPEC, "DN250"),
                DimensionErrorCode.VALUE_SOURCE_NOT_LISTED);
        assertNothingHappens(new RegisterCandidate(REBAR, CONSTRUCTION_SPEC, "Φ50"),
                DimensionErrorCode.VALUE_SOURCE_NOT_LISTED);
        assertNothingHappens(new RegisterCandidate(HOT_COIL, THICKNESS, "2.75"), DimensionErrorCode.VALUE_CONFLICT);
        assertNothingHappens(new RegisterCandidate(HOT_COIL, THICKNESS, "abc"), DimensionErrorCode.CHANGE_INVALID);
        Outcome candidate = apply(new RegisterCandidate(WELDED_PIPE, WALL, "5.5"));
        assertNothingHappens(new RegisterCandidate(WELDED_PIPE, WALL, "5.50"), DimensionErrorCode.VALUE_CONFLICT);

        assertNothingHappens(new DropCandidate(value(HOT_COIL, THICKNESS, "2.75").valueId()),
                DimensionErrorCode.VALUE_STATUS_INVALID);
        assertNothingHappens(new DropCandidate(1), DimensionErrorCode.VALUE_NOT_FOUND);
        // 候选的不能启停、不能当别名的去向
        assertNothingHappens(new SetStdValueStatus(candidate.objectId(), true),
                DimensionErrorCode.VALUE_STATUS_INVALID);
        assertNothingHappens(new SetStdValueStatus(candidate.objectId(), false),
                DimensionErrorCode.VALUE_STATUS_INVALID);
        assertNothingHappens(new AddAlias(candidate.objectId(), "五点五", 0, false),
                DimensionErrorCode.VALUE_STATUS_INVALID);
    }

    @Test
    void 停用和启用_停用的不参与归一_合并组里的规格要先调整合并组() {
        StdValue dn200 = value(WELDED_PIPE, PIPE_SPEC, "DN200");
        assertThat(normalize(WELDED_PIPE, "DN200*4.0").pending()).isFalse();

        Outcome disabled = apply(new SetStdValueStatus(dn200.valueId(), false));

        assertThat(db.store.findValue(dn200.valueId()).orElseThrow().status()).isEqualTo(StdValue.Status.DISABLED);
        DimensionChangeLogEntry log = assertRecorded(disabled, ChangeType.VALUE_DISABLE, ObjectType.STD_VALUE,
                HistoryHandling.RECALC, "DIM_STD_VALUE");
        assertThat(log.targetCode()).isEqualTo("DN200");
        assertThat(db.lastAudit().before().asMap()).containsEntry("状态", "ENABLED");
        assertThat(db.lastAudit().after().asMap()).containsEntry("状态", "DISABLED");
        assertThat(normalize(WELDED_PIPE, "DN200*4.0").pending()).isTrue();
        assertThat(db.directory.stdValues(WELDED_PIPE, "SPEC")).extracting(StdValue::code).doesNotContain("DN200");
        assertNothingHappens(new SetStdValueStatus(dn200.valueId(), false), DimensionErrorCode.NO_CHANGE);

        Outcome enabled = apply(new SetStdValueStatus(dn200.valueId(), true));
        assertRecorded(enabled, ChangeType.VALUE_ENABLE, ObjectType.STD_VALUE, HistoryHandling.RECALC,
                "DIM_STD_VALUE");
        assertThat(db.store.findValue(dn200.valueId()).orElseThrow().rowVersion()).isEqualTo(2);
        assertThat(normalize(WELDED_PIPE, "DN200*4.0").pending()).isFalse();
        assertNothingHappens(new SetStdValueStatus(dn200.valueId(), true), DimensionErrorCode.NO_CHANGE);
        assertNothingHappens(new SetStdValueStatus(1, true), DimensionErrorCode.VALUE_NOT_FOUND);

        // 需求 10.7：已在合并组里的规格，停用前先调整合并组
        StdValue inGroup = value(SQUARE_TUBE, PIPE_SPEC, "40*80");
        assertNothingHappens(new SetStdValueStatus(inGroup.valueId(), false),
                DimensionErrorCode.VALUE_IN_MERGE_GROUP);
        apply(new DissolveMergeGroup(SpecNorm.SQUARE_TUBE, 7600003));
        apply(new SetStdValueStatus(inGroup.valueId(), false));
        assertThat(normalize(SQUARE_TUBE, "40*80*2.5").pending()).isTrue();
    }

    // ---------------------------------------------------------------- 别名和等价写法（待归一写法的处理）

    @Test
    void 待归一的写法对到已有的标准规格_之后同样的写法自动归一_在历史回补的范围内() {
        assertThat(normalize(SEAMLESS_PIPE, "大口径甲*4.5").pending()).isTrue();
        StdValue target = value(SEAMLESS_PIPE, PIPE_SPEC, "Φ108");

        Outcome outcome = apply(new AddAlias(target.valueId(), " 大口径甲 ", 0, true));

        StdAlias alias = db.store.findAlias(outcome.objectId()).orElseThrow();
        assertThat(alias.aliasText()).isEqualTo("大口径甲");
        assertThat(alias.valueId()).isEqualTo(target.valueId());
        assertThat(alias.enterpriseId()).isZero();
        DimensionChangeLogEntry log = assertRecorded(outcome, ChangeType.ALIAS_ADD, ObjectType.ALIAS,
                HistoryHandling.BACKFILL, "DIM_STD_ALIAS");
        assertThat(log.fromPending()).isTrue();
        assertThat(log.rawText()).isEqualTo("大口径甲");
        assertThat(log.targetCode()).isEqualTo("Φ108");
        assertThat(log.productId()).isEqualTo(SEAMLESS_PIPE);
        assertThat(db.lastAudit().targetEnterpriseId()).isNull();

        NormalizedSpec now = normalize(SEAMLESS_PIPE, "大口径甲*4.5");
        assertThat(now.pending()).isFalse();
        assertThat(now.specCode()).isEqualTo("Φ108");
        assertThat(now.dim2().label()).isEqualTo("4.5");
        assertThat(db.store.countAliasesOfValue(target.valueId())).isEqualTo(1);

        Outcome removed = apply(new RemoveAlias(alias.aliasId()));
        assertThat(db.store.findAlias(alias.aliasId())).isEmpty();
        DimensionChangeLogEntry removal = assertRecorded(removed, ChangeType.ALIAS_REMOVE, ObjectType.ALIAS,
                HistoryHandling.NONE, "DIM_STD_ALIAS");
        assertThat(removal.targetCode()).isNull();
        assertThat(removal.rawText()).isEqualTo("大口径甲");
        assertThat(normalize(SEAMLESS_PIPE, "大口径甲*4.5").pending()).isTrue();
    }

    @Test
    void 确认按公称口径还是按外径处理_可以只对一家企业_先看这家企业自己的再看全部企业的() {
        long enterprise = DimensionItDb.ENTERPRISE_ID;
        // 20 既可能是 DN20，也可能是 DN15 的外径：不自动归一
        assertThat(normalize(WELDED_PIPE, "20*2.5", enterprise).pending()).isTrue();

        Outcome own = apply(new AddAlias(value(WELDED_PIPE, PIPE_SPEC, "DN15").valueId(), "20", enterprise, true));

        DimensionChangeLogEntry log = assertRecorded(own, ChangeType.ALIAS_ADD, ObjectType.ALIAS,
                HistoryHandling.BACKFILL, "DIM_STD_ALIAS");
        assertThat(log.enterpriseId()).isEqualTo(enterprise);
        assertThat(log.targetCode()).isEqualTo("DN15");
        assertThat(log.content()).contains(Long.toString(enterprise));
        // 动的是这一家企业的数据怎么归一：留痕里填被操作的企业
        assertThat(db.lastAudit().targetEnterpriseId()).isEqualTo(enterprise);
        assertThat(normalize(WELDED_PIPE, "20*2.5", enterprise).specCode()).isEqualTo("DN15");
        assertThat(normalize(WELDED_PIPE, "20*2.5", enterprise + 1).pending()).isTrue();
        assertThat(normalize(WELDED_PIPE, "20*2.5").pending()).isTrue();

        // 同一种写法，全部企业的另外登记一条，去向可以不一样
        apply(new AddAlias(value(WELDED_PIPE, PIPE_SPEC, "DN20").valueId(), "20", 0, true));
        assertThat(db.lastAudit().targetEnterpriseId()).isNull();
        assertThat(normalize(WELDED_PIPE, "20*2.5", enterprise).specCode()).isEqualTo("DN15");
        assertThat(normalize(WELDED_PIPE, "20*2.5", enterprise + 1).specCode()).isEqualTo("DN20");
        assertThat(db.store.aliasesByKey(WELDED_PIPE, PIPE_SPEC, "20")).hasSize(2);

        Outcome removed = apply(new RemoveAlias(own.objectId()));
        assertThat(db.lastAudit().targetEnterpriseId()).isEqualTo(enterprise);
        assertThat(db.changeLogs.find(removed.logId()).orElseThrow().enterpriseId()).isEqualTo(enterprise);
        assertThat(normalize(WELDED_PIPE, "20*2.5", enterprise).specCode()).isEqualTo("DN20");
    }

    @Test
    void 标准取值的等价写法_登记以后那个数归到这个取值_不在回补范围内() {
        StdValue target = value(HOT_COIL, THICKNESS, "2.75");

        Outcome outcome = apply(new AddAlias(target.valueId(), "2.8", 0, false));

        DimensionChangeLogEntry log = assertRecorded(outcome, ChangeType.ALIAS_ADD, ObjectType.ALIAS,
                HistoryHandling.RECALC, "DIM_STD_ALIAS");
        assertThat(log.fromPending()).isFalse();
        assertThat(db.lastAudit().summary()).isEqualTo("登记标准取值的等价写法");
        NormalizedSpec now = normalize(HOT_COIL, "2.8*1250*C");
        assertThat(now.dim1().kind()).isEqualTo(Kind.MATCHED);
        assertThat(now.dim1().label()).isEqualTo("2.75");
    }

    @Test
    void 别名_不合规则的各有各的错误码() {
        StdValue dn50 = value(WELDED_PIPE, PIPE_SPEC, "DN50");
        // 它本身就是一个标准写法
        assertNothingHappens(new AddAlias(dn50.valueId(), "dn40", 0, false), DimensionErrorCode.ALIAS_CONFLICT);
        apply(new AddAlias(dn50.valueId(), "五十管", 0, false));
        assertNothingHappens(new AddAlias(dn50.valueId(), " 五十管 ", 0, false), DimensionErrorCode.ALIAS_CONFLICT);
        assertNothingHappens(new AddAlias(value(WELDED_PIPE, PIPE_SPEC, "DN40").valueId(), "五十管", 0, true),
                DimensionErrorCode.ALIAS_CONFLICT);
        assertNothingHappens(new AddAlias(dn50.valueId(), " ", 0, false), DimensionErrorCode.CHANGE_INVALID);
        assertNothingHappens(new AddAlias(dn50.valueId(), "写".repeat(65), 0, false),
                DimensionErrorCode.CHANGE_INVALID);
        assertNothingHappens(new AddAlias(dn50.valueId(), "五零", -1, false), DimensionErrorCode.CHANGE_INVALID);
        assertNothingHappens(new AddAlias(1, "五零", 0, false), DimensionErrorCode.VALUE_NOT_FOUND);
        assertNothingHappens(new RemoveAlias(1), DimensionErrorCode.ALIAS_NOT_FOUND);
        // 只能对到已启用的
        apply(new SetStdValueStatus(dn50.valueId(), false));
        assertNothingHappens(new AddAlias(dn50.valueId(), "五零", 0, false), DimensionErrorCode.VALUE_STATUS_INVALID);
    }

    // ---------------------------------------------------------------- 公称口径与外径对照表、容差

    @Test
    void 对照表新增公称口径和写法_之后的数据按新的对照表归一_在历史回补的范围内() {
        Outcome dn = apply(new AddDnEntry("dn250", DnEntry.Kind.STD_OD, "273.0", false));

        DnEntry std = db.store.findDnEntry(dn.objectId()).orElseThrow();
        assertThat(std.dnCode()).isEqualTo("DN250");
        assertThat(std.kind()).isEqualTo(DnEntry.Kind.STD_OD);
        assertThat(std.matchKey()).isEqualTo("OD:273");
        assertThat(std.numValue()).isEqualByComparingTo("273");
        DimensionChangeLogEntry log = assertRecorded(dn, ChangeType.DN_ENTRY_ADD, ObjectType.DN_MAP,
                HistoryHandling.BACKFILL, "DIM_DN_MAP");
        assertThat(log.targetCode()).isEqualTo("DN250");
        assertThat(log.rawText()).isEqualTo("273");
        assertThat(log.fromPending()).isFalse();
        assertThat(db.lastAudit().summary()).isEqualTo("对照表新增公称口径");
        // 对照表里有了，这个品名的清单里才能加
        apply(new AddStdValue(WELDED_PIPE, PIPE_SPEC, "DN250", null, null, null));
        assertThat(normalize(WELDED_PIPE, "273*4.0").specCode()).isEqualTo("DN250");

        // 登记为某个公称口径的外径写法（MD-40）
        assertThat(normalize(WELDED_PIPE, "61.4*3.5").pending()).isTrue();
        Outcome od = apply(new AddDnEntry("DN50", DnEntry.Kind.OD, "61", true));
        DimensionChangeLogEntry odLog = assertRecorded(od, ChangeType.DN_ENTRY_ADD, ObjectType.DN_MAP,
                HistoryHandling.BACKFILL, "DIM_DN_MAP");
        assertThat(odLog.fromPending()).isTrue();
        assertThat(odLog.targetCode()).isEqualTo("DN50");
        assertThat(odLog.rawText()).isEqualTo("61");
        assertThat(normalize(WELDED_PIPE, "61.4*3.5").specCode()).isEqualTo("DN50");
        // 标准外径不变
        assertThat(normalize(WELDED_PIPE, "61.4*3.5").stdOuterDiameter()).isEqualByComparingTo("60.3");

        assertThat(normalize(WELDED_PIPE, "二寸*3.5").pending()).isTrue();
        Outcome inch = apply(new AddDnEntry("DN50", DnEntry.Kind.INCH, "二寸", true));
        assertThat(db.store.findDnEntry(inch.objectId()).orElseThrow().matchKey()).isEqualTo("IN:二寸");
        assertThat(db.store.findDnEntry(inch.objectId()).orElseThrow().numValue()).isNull();
        assertThat(normalize(WELDED_PIPE, "二寸*3.5").specCode()).isEqualTo("DN50");

        Outcome removed = apply(new RemoveDnEntry(od.objectId()));
        assertThat(db.store.findDnEntry(od.objectId())).isEmpty();
        DimensionChangeLogEntry removal = assertRecorded(removed, ChangeType.DN_ENTRY_REMOVE, ObjectType.DN_MAP,
                HistoryHandling.NONE, "DIM_DN_MAP");
        assertThat(removal.content()).contains("已经入库的不动");
        assertThat(normalize(WELDED_PIPE, "61.4*3.5").pending()).isTrue();
    }

    @Test
    void 对照表_标准外径不能改_一个外径一种叫法只对一个公称口径_外径范围不能重叠() {
        long stdOd = db.store.allDnEntries().stream()
                .filter(e -> e.dnCode().equals("DN50") && e.kind() == DnEntry.Kind.STD_OD).findFirst().orElseThrow()
                .mapId();
        assertNothingHappens(new AddDnEntry("DN50", DnEntry.Kind.STD_OD, "60.5", false),
                DimensionErrorCode.DN_STD_OD_FIXED);
        assertNothingHappens(new RemoveDnEntry(stdOd), DimensionErrorCode.DN_STD_OD_FIXED);
        assertNothingHappens(new RemoveDnEntry(1), DimensionErrorCode.DN_ENTRY_NOT_FOUND);
        // 还没有的公称口径：先给标准外径
        assertNothingHappens(new AddDnEntry("DN250", DnEntry.Kind.OD, "273", false), DimensionErrorCode.DN_NOT_FOUND);
        assertNothingHappens(new AddDnEntry("DN250", DnEntry.Kind.INCH, "10寸", false),
                DimensionErrorCode.DN_NOT_FOUND);
        // 已经在表里的外径、叫法
        assertNothingHappens(new AddDnEntry("DN50", DnEntry.Kind.OD, "60.30", false),
                DimensionErrorCode.DN_ENTRY_CONFLICT);
        assertNothingHappens(new AddDnEntry("DN65", DnEntry.Kind.INCH, "2寸", false),
                DimensionErrorCode.DN_ENTRY_CONFLICT);
        assertNothingHappens(new AddDnEntry("DN65", DnEntry.Kind.INCH, "2 英寸", false),
                DimensionErrorCode.DN_ENTRY_CONFLICT);
        // DN65 有一个外径写法 75.5：DN50 加 75，两个范围在 ±0.5 内分不开
        assertNothingHappens(new AddDnEntry("DN50", DnEntry.Kind.OD, "75", false), DimensionErrorCode.DN_OD_OVERLAP);
        assertNothingHappens(new AddDnEntry("DN250", DnEntry.Kind.STD_OD, "219.5", false),
                DimensionErrorCode.DN_OD_OVERLAP);
        // 写法
        assertNothingHappens(new AddDnEntry("50", DnEntry.Kind.OD, "61", false), DimensionErrorCode.CHANGE_INVALID);
        assertNothingHappens(new AddDnEntry("DN50", null, "61", false), DimensionErrorCode.CHANGE_INVALID);
        assertNothingHappens(new AddDnEntry("DN50", DnEntry.Kind.OD, "2寸", false), DimensionErrorCode.CHANGE_INVALID);
        assertNothingHappens(new AddDnEntry("DN50", DnEntry.Kind.INCH, "61", false),
                DimensionErrorCode.CHANGE_INVALID);
    }

    @Test
    void 调整容差_只记归一规则的变更日志_调小时已经入库的数据不移出_调大后范围重叠的不让调() {
        Map<String, Integer> before = counts();

        Outcome smaller = apply(new AdjustTolerance(new BigDecimal("0.5"), new BigDecimal("0.30")));

        assertThat(smaller.objectId()).isNull();
        DimensionChangeLogEntry log = assertRecorded(smaller, ChangeType.TOLERANCE_ADJUST, ObjectType.TOLERANCE,
                HistoryHandling.KEEP, "DIM_TOLERANCE");
        assertThat(log.objectId()).isEqualTo("ingest.outerDiameterToleranceMm");
        assertThat(log.rawText()).isEqualTo("0.5");
        assertThat(log.targetCode()).isEqualTo("0.3");
        assertThat(log.content()).contains("调小").contains("不移出");
        assertThat(db.lastAudit().objectId()).isEqualTo("ingest.outerDiameterToleranceMm");
        assertThat(db.lastAudit().before().asMap()).containsEntry("外径匹配容差（毫米）", "0.5");
        assertThat(db.lastAudit().after().asMap()).containsEntry("外径匹配容差（毫米）", "0.3");
        // 除了变更日志多一行，这个包的表一行都没动：容差的值在参数中心
        Map<String, Integer> after = counts();
        assertThat(after.get("md_dim_change_log")).isEqualTo(before.get("md_dim_change_log") + 1);
        after.put("md_dim_change_log", before.get("md_dim_change_log"));
        assertThat(after).isEqualTo(before);
        // 调小不在回补批次要取的范围里
        assertThat(db.changeLogs.backfillAfter(0, 10)).isEmpty();

        Outcome larger = apply(new AdjustTolerance(new BigDecimal("0.3"), new BigDecimal("1")));
        DimensionChangeLogEntry up = assertRecorded(larger, ChangeType.TOLERANCE_ADJUST, ObjectType.TOLERANCE,
                HistoryHandling.BACKFILL, "DIM_TOLERANCE");
        assertThat(up.content()).contains("调大");
        assertThat(db.changeLogs.backfillAfter(0, 10)).extracting(DimensionChangeLogEntry::logId)
                .containsExactly(larger.logId());

        // DN15 的 21.3 和 DN20 的 26.8 相差 5.5：容差到 3 就分不开了
        assertNothingHappens(new AdjustTolerance(new BigDecimal("0.5"), new BigDecimal("3")),
                DimensionErrorCode.DN_OD_OVERLAP);
        assertNothingHappens(new AdjustTolerance(new BigDecimal("0.5"), new BigDecimal("0.50")),
                DimensionErrorCode.NO_CHANGE);
        assertNothingHappens(new AdjustTolerance(new BigDecimal("0.5"), new BigDecimal("11")),
                DimensionErrorCode.CHANGE_INVALID);
        assertNothingHappens(new AdjustTolerance(null, new BigDecimal("1")), DimensionErrorCode.CHANGE_INVALID);
    }

    // ---------------------------------------------------------------- 规格合并组

    @Test
    void 新建_调整_解散合并组_组内的规格对上游是一行_不在回补范围内() {
        assertThat(normalize(SQUARE_TUBE, "100*150*3.0").dim1().label()).isEqualTo("100*150");

        Outcome created = apply(new SaveMergeGroup(SpecNorm.SQUARE_TUBE, null, List.of("150×100", "100*100")));

        MergeGroup group = db.store.mergeGroupsOf(SpecNorm.SQUARE_TUBE).stream()
                .filter(g -> g.groupId() == created.objectId()).findFirst().orElseThrow();
        assertThat(group.members()).containsExactly("100*100", "100*150");
        DimensionChangeLogEntry log = assertRecorded(created, ChangeType.MERGE_GROUP_SAVE, ObjectType.MERGE_GROUP,
                HistoryHandling.RECALC, "DIM_MERGE_GROUP");
        assertThat(log.targetCode()).isEqualTo("100*100/100*150");
        assertThat(log.rawText()).isNull();
        assertThat(db.lastAudit().summary()).isEqualTo("新建规格合并组");
        assertThat(db.lastAudit().after().asMap()).containsEntry("成员", "100*100,100*150");
        NormalizedSpec merged = normalize(SQUARE_TUBE, "100*150*3.0");
        assertThat(merged.dim1().label()).isEqualTo("100*100/100*150");
        assertThat(merged.mergeGroup()).isEqualTo("100*100/100*150");
        assertThat(merged.specCode()).isEqualTo("100*150");
        // 三个方矩管品名共用合并组；镀锌带方矩管的清单里没有这两个规格，不受影响
        assertThat(normalize(GALVANIZED_SQUARE, "100*150*3.0").pending()).isTrue();

        Outcome adjusted = apply(new SaveMergeGroup(SpecNorm.SQUARE_TUBE, 7600001L,
                List.of("20*40", "30*30", "50*25")));
        assertThat(adjusted.objectId()).isEqualTo(7600001L);
        DimensionChangeLogEntry adjust = assertRecorded(adjusted, ChangeType.MERGE_GROUP_SAVE,
                ObjectType.MERGE_GROUP, HistoryHandling.RECALC, "DIM_MERGE_GROUP");
        assertThat(adjust.rawText()).isEqualTo("20*40/30*30");
        assertThat(adjust.targetCode()).isEqualTo("20*40/30*30/25*50");
        assertThat(db.lastAudit().summary()).isEqualTo("调整规格合并组");
        assertThat(db.lastAudit().before().asMap()).containsEntry("成员", "20*40,30*30");
        assertThat(normalize(SQUARE_TUBE, "25*50*2.0").mergeGroup()).isEqualTo("20*40/30*30/25*50");
        assertThat(db.count("md_dim_merge_group")).isEqualTo(6 + 2 + 1);

        Outcome dissolved = apply(new DissolveMergeGroup(SpecNorm.SQUARE_TUBE, 7600003));
        DimensionChangeLogEntry dissolve = assertRecorded(dissolved, ChangeType.MERGE_GROUP_DISSOLVE,
                ObjectType.MERGE_GROUP, HistoryHandling.RECALC, "DIM_MERGE_GROUP");
        assertThat(dissolve.rawText()).isEqualTo("40*80/60*60");
        NormalizedSpec single = normalize(SQUARE_TUBE, "80*40*2.5");
        assertThat(single.mergeGroup()).isNull();
        assertThat(single.dim1().label()).isEqualTo("40*80");
        assertThat(db.count("md_dim_merge_group")).isEqualTo(6 + 2 + 1 - 2);
    }

    @Test
    void 合并组_至少两个规格_一个规格只属于一个组_成员要在清单里() {
        assertNothingHappens(new SaveMergeGroup(SpecNorm.SQUARE_TUBE, null, List.of("100*100")),
                DimensionErrorCode.MERGE_GROUP_INVALID);
        assertNothingHappens(new SaveMergeGroup(SpecNorm.SQUARE_TUBE, null, List.of("100*100", "40*80")),
                DimensionErrorCode.MERGE_GROUP_INVALID);
        assertNothingHappens(new SaveMergeGroup(SpecNorm.SQUARE_TUBE, 7600001L, List.of("20*40", "60*60")),
                DimensionErrorCode.MERGE_GROUP_INVALID);
        assertNothingHappens(new SaveMergeGroup(SpecNorm.SQUARE_TUBE, null, List.of("100*100", "45*95")),
                DimensionErrorCode.MERGE_GROUP_INVALID);
        assertNothingHappens(new SaveMergeGroup(SpecNorm.SQUARE_TUBE, null, List.of("100*100", "100×100")),
                DimensionErrorCode.MERGE_GROUP_INVALID);
        assertNothingHappens(new SaveMergeGroup(SpecNorm.NOMINAL_DN, null, List.of("100*100", "100*150")),
                DimensionErrorCode.MERGE_GROUP_INVALID);
        assertNothingHappens(new SaveMergeGroup(SpecNorm.SQUARE_TUBE, null, List.of("100*100", "圆管")),
                DimensionErrorCode.CHANGE_INVALID);
        assertNothingHappens(new SaveMergeGroup(SpecNorm.SQUARE_TUBE, 1L, List.of("100*100", "100*150")),
                DimensionErrorCode.MERGE_GROUP_NOT_FOUND);
        assertNothingHappens(new SaveMergeGroup(SpecNorm.SQUARE_TUBE, 7600001L, List.of("30×30", "40*20")),
                DimensionErrorCode.NO_CHANGE);
        assertNothingHappens(new DissolveMergeGroup(SpecNorm.SQUARE_TUBE, 1),
                DimensionErrorCode.MERGE_GROUP_NOT_FOUND);
        assertNothingHappens(new DissolveMergeGroup(SpecNorm.NOMINAL_DN, 7600001),
                DimensionErrorCode.MERGE_GROUP_NOT_FOUND);
        assertNothingHappens(new DissolveMergeGroup(null, 7600001), DimensionErrorCode.MERGE_GROUP_NOT_FOUND);
        // 成员要是这一族里至少一个品名的已启用的规格：两个品名里都停用了就不能进组
        apply(new SetStdValueStatus(value(SQUARE_TUBE, PIPE_SPEC, "100*100").valueId(), false));
        service.check(new SaveMergeGroup(SpecNorm.SQUARE_TUBE, null, List.of("100*100", "100*150")));
        apply(new SetStdValueStatus(value(700506, PIPE_SPEC, "100*100").valueId(), false));
        assertNothingHappens(new SaveMergeGroup(SpecNorm.SQUARE_TUBE, null, List.of("100*100", "100*150")),
                DimensionErrorCode.MERGE_GROUP_INVALID);
    }

    // ---------------------------------------------------------------- 分段字典

    @Test
    void 分段字典发布新版本_旧版本留着_版本号连续_之后按新的一版归段() {
        BandScheme first = db.store.latestScheme(REBAR, CONSTRUCTION_SPEC).orElseThrow();
        assertThat(normalize(REBAR, "Φ25").dim1().bandName()).isEqualTo("Φ16–25");

        Outcome outcome = apply(new PublishBandScheme(REBAR, CONSTRUCTION_SPEC, BandScheme.Kind.GROUP, EFFECTIVE,
                List.of(group("Φ12–20", "Φ12", "Φ14", "Φ16", "Φ18", "Φ20"),
                        group("Φ22–40", "Φ22", "Φ25", "Φ28", "Φ32", "Φ36", "Φ40"))));

        BandScheme second = db.store.latestScheme(REBAR, CONSTRUCTION_SPEC).orElseThrow();
        assertThat(second.schemeId()).isEqualTo(outcome.objectId()).isNotEqualTo(first.schemeId());
        assertThat(second.versionNo()).isEqualTo(2);
        assertThat(second.effectiveDate()).isEqualTo(EFFECTIVE);
        assertThat(second.active()).isTrue();
        assertThat(second.bands()).extracting(BandScheme.Band::name).containsExactly("Φ12–20", "Φ22–40");
        assertThat(second.bands().get(1).members()).hasSize(6);
        assertThat(db.store.activeSchemesOf(REBAR)).extracting(BandScheme::schemeId)
                .containsExactly(second.schemeId());
        // 旧的一版还在，标成已取代，各段和成员原样留着（历史数据按当时生效的版本展示）
        assertThat(db.admin.queryForObject("SELECT status FROM " + db.itName("md_dim_band_scheme")
                + " WHERE scheme_id = ?", String.class, first.schemeId())).isEqualTo("RETIRED");
        assertThat(db.admin.queryForObject("SELECT COUNT(*) FROM " + db.itName("md_dim_band")
                + " WHERE scheme_id = ?", Integer.class, first.schemeId())).isEqualTo(3);
        assertThat(db.admin.queryForObject("SELECT COUNT(*) FROM " + db.itName("md_dim_band_member")
                + " WHERE scheme_id = ?", Integer.class, first.schemeId())).isEqualTo(11);

        DimensionChangeLogEntry log = assertRecorded(outcome, ChangeType.BAND_PUBLISH, ObjectType.BAND_SCHEME,
                HistoryHandling.RECALC, "DIM_BAND_SCHEME");
        assertThat(log.productId()).isEqualTo(REBAR);
        assertThat(log.dimId()).isEqualTo(CONSTRUCTION_SPEC);
        assertThat(log.content()).contains("第 2 版").contains("2027-01-01").contains("Φ12–20");
        assertThat(db.lastAudit().before().asMap()).containsEntry("版本", "1");
        assertThat(db.lastAudit().after().asMap()).containsEntry("版本", "2").containsEntry("各段", "Φ12–20,Φ22–40");
        assertThat(normalize(REBAR, "Φ25").dim1().bandName()).isEqualTo("Φ22–40");

        // 一样的内容再发一次：没有变化
        assertNothingHappens(new PublishBandScheme(REBAR, CONSTRUCTION_SPEC, BandScheme.Kind.GROUP, EFFECTIVE,
                List.of(group("Φ12–20", "Φ12", "Φ14", "Φ16", "Φ18", "Φ20"),
                        group("Φ22–40", "Φ22", "Φ25", "Φ28", "Φ32", "Φ36", "Φ40"))), DimensionErrorCode.NO_CHANGE);
        // 换一种分法再发：第 3 版
        Outcome third = apply(new PublishBandScheme(REBAR, CONSTRUCTION_SPEC, BandScheme.Kind.CUT, EFFECTIVE,
                List.of(cut("Φ20 以下", null), cut("Φ20 及以上", "20"))));
        assertThat(db.store.latestScheme(REBAR, CONSTRUCTION_SPEC).orElseThrow().versionNo()).isEqualTo(3);
        assertThat(db.changeLogs.find(third.logId()).orElseThrow().content()).contains("第 3 版");
        assertThat(normalize(REBAR, "Φ18").dim1().bandName()).isEqualTo("Φ20 以下");
        assertThat(normalize(REBAR, "Φ20").dim1().bandName()).isEqualTo("Φ20 及以上");
        // 清单以外的规格按分段点也落得到段
        assertThat(normalize(REBAR, "Φ50").dim1().bandName()).isEqualTo("Φ20 及以上");
    }

    @Test
    void 分段_从来没有分过段的品名发第一版_型材的第二维度按品名配置的那一种分() {
        // 初始数据里碳结钢按分段点；这里给它换成另一组分段点
        Outcome carbon = apply(new PublishBandScheme(CARBON_STEEL, OTHER_SPEC, BandScheme.Kind.CUT, EFFECTIVE,
                List.of(cut("Φ60 以下", null), cut("Φ60–150", "60"), cut("Φ150 以上", "150"))));
        BandScheme scheme = db.store.latestScheme(CARBON_STEEL, OTHER_SPEC).orElseThrow();
        assertThat(scheme.versionNo()).isEqualTo(2);
        assertThat(scheme.bands().get(0).upper()).isEqualByComparingTo("60");
        assertThat(scheme.bands().get(1).lower()).isEqualByComparingTo("60");
        assertThat(scheme.bands().get(1).upper()).isEqualByComparingTo("150");
        assertThat(scheme.bands().get(2).upper()).isNull();
        assertThat(db.changeLogs.find(carbon.logId())).isPresent();

        // 公斤段只能按比值分，负差段只能按分段点分
        Outcome kg = apply(new PublishBandScheme(I_BEAM, SECTION_DIM2, BandScheme.Kind.RATIO, EFFECTIVE,
                List.of(cut("理重 96% 以上", "0.96"), cut("理重 96% 以下", null))));
        assertThat(db.store.latestScheme(I_BEAM, SECTION_DIM2).orElseThrow().versionNo()).isEqualTo(2);
        assertThat(db.directory.product(I_BEAM).orElseThrow().dim2Band("20a", new BigDecimal("27.0"), null)
                .orElseThrow().bandName()).isEqualTo("理重 96% 以上");
        assertThat(db.changeLogs.find(kg.logId()).orElseThrow().dimId()).isEqualTo(SECTION_DIM2);
        apply(new PublishBandScheme(H_BEAM, SECTION_DIM2, BandScheme.Kind.CUT, EFFECTIVE,
                List.of(cut("4% 以内", null), cut("4% 以上", "4"))));
        assertThat(db.directory.product(H_BEAM).orElseThrow().dim2Band("HW200×200", new BigDecimal("3.5"), null)
                .orElseThrow().bandName()).isEqualTo("4% 以内");

        // 第一版：先把初始的那一版删掉，当作从来没有分过段
        db.admin.update("DELETE FROM " + db.itName("md_dim_band_scheme") + " WHERE product_id = ? AND dim_id = ?",
                700702L, OTHER_SPEC);
        apply(new PublishBandScheme(700702L, OTHER_SPEC, BandScheme.Kind.CUT, EFFECTIVE,
                List.of(cut("Φ60 以下", null), cut("Φ60 以上", "60"))));
        assertThat(db.store.latestScheme(700702L, OTHER_SPEC).orElseThrow().versionNo()).isEqualTo(1);
        assertThat(db.lastAudit().before().isEmpty()).isTrue();
    }

    @Test
    void 分段_管材板材不分段_不合规则的各有各的错误码() {
        List<BandDraft> twoCuts = List.of(cut("甲", null), cut("乙", "10"));
        // G-01：管材、板材不分段，按实际取值
        assertNothingHappens(new PublishBandScheme(WELDED_PIPE, PIPE_SPEC, BandScheme.Kind.CUT, EFFECTIVE, twoCuts),
                DimensionErrorCode.BAND_NOT_APPLICABLE);
        assertNothingHappens(new PublishBandScheme(WELDED_PIPE, WALL, BandScheme.Kind.CUT, EFFECTIVE, twoCuts),
                DimensionErrorCode.BAND_NOT_APPLICABLE);
        assertNothingHappens(new PublishBandScheme(HOT_COIL, THICKNESS, BandScheme.Kind.CUT, EFFECTIVE, twoCuts),
                DimensionErrorCode.BAND_NOT_APPLICABLE);
        // 只有公斤段按比值分段；公斤段、负差段不能换成别的分法
        assertNothingHappens(new PublishBandScheme(REBAR, CONSTRUCTION_SPEC, BandScheme.Kind.RATIO, EFFECTIVE,
                twoCuts), DimensionErrorCode.BAND_NOT_APPLICABLE);
        assertNothingHappens(new PublishBandScheme(H_BEAM, SECTION_SPEC, BandScheme.Kind.RATIO, EFFECTIVE, twoCuts),
                DimensionErrorCode.BAND_NOT_APPLICABLE);
        assertNothingHappens(new PublishBandScheme(I_BEAM, SECTION_DIM2, BandScheme.Kind.CUT, EFFECTIVE, twoCuts),
                DimensionErrorCode.BAND_NOT_APPLICABLE);
        assertNothingHappens(new PublishBandScheme(H_BEAM, SECTION_DIM2, BandScheme.Kind.RATIO, EFFECTIVE, twoCuts),
                DimensionErrorCode.BAND_NOT_APPLICABLE);
        assertNothingHappens(new PublishBandScheme(I_BEAM, SECTION_DIM2, BandScheme.Kind.GROUP, EFFECTIVE,
                List.of(group("甲", "20a"), group("乙", "25a"))), DimensionErrorCode.BAND_NOT_APPLICABLE);
        // PV-79
        assertNothingHappens(new PublishBandScheme(REBAR, CONSTRUCTION_SPEC, BandScheme.Kind.CUT, EFFECTIVE,
                List.of(cut("甲", "5"), cut("乙", "10"))), DimensionErrorCode.BAND_INVALID);
        assertNothingHappens(new PublishBandScheme(REBAR, CONSTRUCTION_SPEC, BandScheme.Kind.CUT, EFFECTIVE,
                List.of(cut("甲", null))), DimensionErrorCode.BAND_INVALID);
        assertNothingHappens(new PublishBandScheme(REBAR, CONSTRUCTION_SPEC, BandScheme.Kind.GROUP, EFFECTIVE,
                List.of(group("甲", "Φ12"), group("乙", "φ12"))), DimensionErrorCode.BAND_INVALID);
        assertNothingHappens(new PublishBandScheme(REBAR, CONSTRUCTION_SPEC, null, EFFECTIVE, twoCuts),
                DimensionErrorCode.CHANGE_INVALID);
        assertNothingHappens(new PublishBandScheme(REBAR, CONSTRUCTION_SPEC, BandScheme.Kind.CUT, null, twoCuts),
                DimensionErrorCode.CHANGE_INVALID);
        assertNothingHappens(new PublishBandScheme(1, CONSTRUCTION_SPEC, BandScheme.Kind.CUT, EFFECTIVE, twoCuts),
                CategoryErrorCode.PRODUCT_NOT_FOUND);
        assertNothingHappens(new PublishBandScheme(REBAR, PIPE_SPEC, BandScheme.Kind.CUT, EFFECTIVE, twoCuts),
                DimensionErrorCode.DIM_NOT_FOUND);
    }

    // ---------------------------------------------------------------- 理论重量

    @Test
    void 理论重量_没有就新增_有就修改_公斤段的品名改了以后归段会变所以可以申请重算() {
        Outcome created = apply(new SaveTheoryWeight(I_BEAM, " 32a ", new BigDecimal("52.717"), " GB/T 706 "));

        TheoryWeight added = db.store.findWeight(I_BEAM, "32A").orElseThrow();
        assertThat(added.weightId()).isEqualTo(created.objectId());
        assertThat(added.modelCode()).isEqualTo("32a");
        assertThat(added.kgPerMeter()).isEqualByComparingTo("52.717");
        assertThat(added.standard()).isEqualTo("GB/T 706");
        DimensionChangeLogEntry log = assertRecorded(created, ChangeType.THEORY_WEIGHT_SAVE,
                ObjectType.THEORY_WEIGHT, HistoryHandling.RECALC, "DIM_THEORY_WEIGHT");
        assertThat(log.rawText()).isEqualTo("32a");
        assertThat(log.content()).contains("记为 52.717");
        assertThat(db.lastAudit().summary()).isEqualTo("新增理论重量");
        assertThat(db.directory.theoryWeight(I_BEAM, "32a")).hasValueSatisfying(
                w -> assertThat(w).isEqualByComparingTo("52.717"));

        Outcome updated = apply(new SaveTheoryWeight(I_BEAM, "20A", new BigDecimal("28"), null));
        TheoryWeight changed = db.store.findWeight(I_BEAM, "20A").orElseThrow();
        assertThat(changed.weightId()).isEqualTo(updated.objectId());
        assertThat(changed.modelCode()).as("型号的写法照原来的").isEqualTo("20a");
        assertThat(changed.kgPerMeter()).isEqualByComparingTo("28");
        assertThat(changed.rowVersion()).isEqualTo(1);
        assertThat(db.changeLogs.find(updated.logId()).orElseThrow().content()).contains("由 27.929 改为 28");
        assertThat(db.lastAudit().summary()).isEqualTo("修改理论重量");
        assertThat(db.count("md_dim_theory_weight")).isEqualTo(14);

        // 负差段的品名：理论重量只用来换算，不影响归段
        Outcome hBeam = apply(new SaveTheoryWeight(H_BEAM, "HW250×250", new BigDecimal("71.8"), null));
        assertThat(db.changeLogs.find(hBeam.logId()).orElseThrow().historyHandling())
                .isEqualTo(HistoryHandling.NONE);

        assertNothingHappens(new SaveTheoryWeight(I_BEAM, "20a", new BigDecimal("28.000"), null),
                DimensionErrorCode.NO_CHANGE);
        assertNothingHappens(new SaveTheoryWeight(REBAR, "Φ25", new BigDecimal("3.85"), null),
                DimensionErrorCode.THEORY_WEIGHT_NOT_APPLICABLE);
        assertNothingHappens(new SaveTheoryWeight(WELDED_PIPE, "DN50", new BigDecimal("4.88"), null),
                DimensionErrorCode.THEORY_WEIGHT_NOT_APPLICABLE);
        assertNothingHappens(new SaveTheoryWeight(1, "20a", new BigDecimal("28"), null),
                CategoryErrorCode.PRODUCT_NOT_FOUND);
        assertNothingHappens(new SaveTheoryWeight(I_BEAM, "20a", new BigDecimal("0"), null),
                DimensionErrorCode.CHANGE_INVALID);
        assertNothingHappens(new SaveTheoryWeight(I_BEAM, "20a", new BigDecimal("28.1234"), null),
                DimensionErrorCode.CHANGE_INVALID);
        assertNothingHappens(new SaveTheoryWeight(I_BEAM, " ", new BigDecimal("28"), null),
                DimensionErrorCode.CHANGE_INVALID);
    }

    // ---------------------------------------------------------------- 归一规则的每次变更都能被回补批次引用

    @Test
    void 归一规则的每次变更都有变更类型_复核时间和去向的规格_回补批次按标识接着取() {
        Outcome pendingToSpec = apply(new AddAlias(value(SEAMLESS_PIPE, PIPE_SPEC, "Φ108").valueId(), "大口径甲", 0,
                true));
        Outcome newSpec = apply(new AddStdValue(SQUARE_TUBE, PIPE_SPEC, "80*120", null, null, null));
        Outcome newOd = apply(new AddDnEntry("DN50", DnEntry.Kind.OD, "61", false));
        Outcome group = apply(new SaveMergeGroup(SpecNorm.SQUARE_TUBE, null, List.of("100*100", "100*150")));
        Outcome smaller = apply(new AdjustTolerance(new BigDecimal("0.5"), new BigDecimal("0.4")));
        Outcome larger = apply(new AdjustTolerance(new BigDecimal("0.4"), new BigDecimal("0.6")));

        for (Outcome outcome : List.of(pendingToSpec, newSpec, newOd, group, smaller, larger)) {
            DimensionChangeLogEntry log = db.changeLogs.find(outcome.logId()).orElseThrow();
            assertThat(log.changeType()).isNotNull();
            assertThat(log.reviewedAt()).as(log.changeType() + " 的复核时间").isEqualTo(DimensionItDb.REVIEWED_AT);
            assertThat(log.targetCode()).as(log.changeType() + " 的去向").isNotBlank();
            assertThat(log.changeRef()).isEqualTo("MD-IT-1");
        }
        // 回补的适用范围（PRD 08 第 1.7 节）：待归一写法经处理、清单新增规格、对照表新增写法；合并组和调小容差不在里面
        assertThat(db.changeLogs.backfillAfter(0, 10)).extracting(DimensionChangeLogEntry::logId)
                .containsExactly(pendingToSpec.logId(), newSpec.logId(), newOd.logId(), larger.logId());
        assertThat(db.changeLogs.backfillAfter(newSpec.logId(), 10)).extracting(DimensionChangeLogEntry::logId)
                .containsExactly(newOd.logId(), larger.logId());
        assertThat(db.changeLogs.backfillAfter(pendingToSpec.logId(), 2)).extracting(DimensionChangeLogEntry::logId)
                .containsExactly(newSpec.logId(), newOd.logId());
        assertThat(db.changeLogs.backfillAfter(larger.logId(), 10)).isEmpty();
        assertThat(db.changeLogs.find(group.logId()).orElseThrow().historyHandling())
                .isEqualTo(HistoryHandling.RECALC);
        assertThat(db.changeLogs.find(smaller.logId()).orElseThrow().historyHandling())
                .isEqualTo(HistoryHandling.KEEP);
        assertThat(db.changeLogs.find(1)).isEmpty();
        assertThatThrownBy(() -> db.changeLogs.backfillAfter(0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> db.changeLogs.backfillAfter(0, JdbcDimensionChangeLogStore.MAX_BACKFILL_FETCH + 1))
                .isInstanceOf(IllegalArgumentException.class);

        // 还没有接上复核流程时可以不带复核时间
        Outcome noReview = service.apply(new AddDnEntry("DN50", DnEntry.Kind.INCH, "二寸", false),
                new DimensionChangeContext("MD-IT-2", DimensionItDb.OPERATOR_ID, "集成测试", "原因", null, null));
        DimensionChangeLogEntry bare = db.changeLogs.find(noReview.logId()).orElseThrow();
        assertThat(bare.reviewedAt()).isNull();
        assertThat(bare.impact()).isNull();
    }

    @Test
    void 变更日志_从新到旧_能接着往下翻() {
        Outcome a = apply(new AddStdValue(SQUARE_TUBE, PIPE_SPEC, "80*120", null, null, null));
        Outcome b = apply(new RegisterCandidate(HOT_COIL, THICKNESS, "6.5"));
        Outcome c = apply(new SaveTheoryWeight(I_BEAM, "32a", new BigDecimal("52.717"), null));

        var first = db.admins.changeLogs(null, 2);
        assertThat(first.items()).extracting(DimensionChangeLogEntry::logId).containsExactly(c.logId(), b.logId());
        assertThat(first.hasMore()).isTrue();
        var second = db.admins.changeLogs(first.nextCursor(), 2);
        assertThat(second.items()).extracting(DimensionChangeLogEntry::logId).containsExactly(a.logId());
        assertThat(second.hasMore()).isFalse();
    }

    // ---------------------------------------------------------------- 校验不改数据、同时进行的变更、事务、操作主体

    @Test
    void 校验通过的改动_只校验不生效时什么都不写() {
        Map<String, Integer> before = counts();

        service.check(new AddStdValue(SQUARE_TUBE, PIPE_SPEC, "80*120", null, "120x80", 3));
        service.check(new AddAlias(value(SEAMLESS_PIPE, PIPE_SPEC, "Φ108").valueId(), "大口径甲", 0, true));
        service.check(new AddDnEntry("DN50", DnEntry.Kind.OD, "61", true));
        service.check(new SaveMergeGroup(SpecNorm.SQUARE_TUBE, null, List.of("100*100", "100*150")));
        service.check(new AdjustTolerance(new BigDecimal("0.5"), new BigDecimal("0.3")));
        service.check(new PublishBandScheme(REBAR, CONSTRUCTION_SPEC, BandScheme.Kind.CUT, EFFECTIVE,
                List.of(cut("甲", null), cut("乙", "20"))));
        service.check(new SaveTheoryWeight(I_BEAM, "32a", new BigDecimal("52.717"), null));

        assertThat(counts()).isEqualTo(before);
        assertThat(db.audit.rows()).isEmpty();
        assertThat(db.events).isEmpty();
    }

    @Test
    void 校验以后数据被别的变更改过_生效时报状态已变_什么都不写_审计记失败() {
        StdValue stale = value(WELDED_PIPE, PIPE_SPEC, "DN200");
        BandScheme staleScheme = db.store.latestScheme(REBAR, CONSTRUCTION_SPEC).orElseThrow();
        apply(new SetStdValueStatus(stale.valueId(), false));
        apply(new PublishBandScheme(REBAR, CONSTRUCTION_SPEC, BandScheme.Kind.CUT, EFFECTIVE,
                List.of(cut("甲", null), cut("乙", "20"))));
        // 这个变更读到的还是别的变更生效以前的样子
        JdbcDimensionStore staleStore = new JdbcDimensionStore(db.biz, db.names) {
            @Override
            public Optional<StdValue> findValue(long valueId) {
                return valueId == stale.valueId() ? Optional.of(stale) : super.findValue(valueId);
            }

            @Override
            public Optional<BandScheme> latestScheme(long productId, long dimId) {
                return productId == REBAR ? Optional.of(staleScheme) : super.latestScheme(productId, dimId);
            }

            @Override
            public Optional<StdValue> findValueByKey(long productId, long dimId, String matchKey) {
                return matchKey.equals("80*120") ? Optional.empty() : super.findValueByKey(productId, dimId, matchKey);
            }
        };
        DimensionChangeService staleService = new DimensionChangeService(db.categories, staleStore, db.changeLogs,
                () -> db.tolerance, db.bizTransaction, db.ids, db.audit, db.events::add);
        apply(new AddStdValue(SQUARE_TUBE, PIPE_SPEC, "80*120", null, null, null));
        Map<String, Integer> before = counts();
        db.audit.clear();
        db.events.clear();

        assertRejected(() -> staleService.apply(new SetStdValueStatus(stale.valueId(), false),
                DimensionItDb.context("MD-IT-2")), DimensionErrorCode.STATE_CHANGED);
        assertRejected(() -> staleService.apply(new PublishBandScheme(REBAR, CONSTRUCTION_SPEC, BandScheme.Kind.CUT,
                EFFECTIVE, List.of(cut("丙", null), cut("丁", "25"))), DimensionItDb.context("MD-IT-3")),
                DimensionErrorCode.STATE_CHANGED);
        // 两个变更同时新增同一个规格：后到的由唯一键拦下
        assertRejected(() -> staleService.apply(new AddStdValue(SQUARE_TUBE, PIPE_SPEC, "120*80", null, null, null),
                DimensionItDb.context("MD-IT-4")), DimensionErrorCode.VALUE_CONFLICT);

        assertThat(counts()).isEqualTo(before);
        assertThat(db.store.latestScheme(REBAR, CONSTRUCTION_SPEC).orElseThrow().bands())
                .extracting(BandScheme.Band::name).containsExactly("甲", "乙");
        assertThat(db.events).isEmpty();
        assertThat(db.audit.rows()).extracting(InMemoryAuditLogger.Row::outcome).containsExactly(
                AuditOutcome.STARTED, AuditOutcome.FAILURE, AuditOutcome.STARTED, AuditOutcome.FAILURE,
                AuditOutcome.STARTED, AuditOutcome.FAILURE);
        assertThat(db.audit.rows().get(1).errorCode()).isEqualTo(DimensionErrorCode.STATE_CHANGED.code());
        assertThat(db.audit.rows().get(5).errorCode()).isEqualTo(DimensionErrorCode.VALUE_CONFLICT.code());
    }

    @Test
    void 改数据和写变更日志在一个事务里_日志写不进去数据也不改() {
        DimensionChangeService broken = new DimensionChangeService(db.categories, db.store,
                new JdbcDimensionChangeLogStore(db.biz, "it_dim_chg_no_such_table"), () -> db.tolerance,
                db.bizTransaction, db.ids, db.audit, db.events::add);
        Map<String, Integer> before = counts();

        assertThatThrownBy(() -> broken.apply(new PublishBandScheme(REBAR, CONSTRUCTION_SPEC, BandScheme.Kind.CUT,
                EFFECTIVE, List.of(cut("甲", null), cut("乙", "20"))), DimensionItDb.context("MD-IT-2")))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> broken.apply(new SaveMergeGroup(SpecNorm.SQUARE_TUBE, 7600001L,
                List.of("20*40", "30*30", "25*50")), DimensionItDb.context("MD-IT-3")))
                .isInstanceOf(RuntimeException.class);

        assertThat(counts()).isEqualTo(before);
        assertThat(db.store.latestScheme(REBAR, CONSTRUCTION_SPEC).orElseThrow().versionNo()).isEqualTo(1);
        assertThat(db.store.activeSchemesOf(REBAR)).hasSize(1);
        assertThat(db.store.mergeGroupsOf(SpecNorm.SQUARE_TUBE).get(0).members()).containsExactly("20*40", "30*30");
        assertThat(db.events).isEmpty();
        assertThat(db.audit.rows()).extracting(InMemoryAuditLogger.Row::outcome).containsExactly(
                AuditOutcome.STARTED, AuditOutcome.FAILURE, AuditOutcome.STARTED, AuditOutcome.FAILURE);
    }

    @Test
    void 留不了痕就不生效_没有操作主体时拒绝_定时任务要指明自己是谁() {
        DimensionChange change = new AddStdValue(SQUARE_TUBE, PIPE_SPEC, "80*120", null, null, null);
        db.audit.failWrites(true);
        assertThatThrownBy(() -> apply(change)).isInstanceOf(BizException.class);
        assertThat(db.store.findValueByKey(SQUARE_TUBE, PIPE_SPEC, "80*120")).isEmpty();
        db.audit.failWrites(false);

        DimensionItDb.logout();
        assertRejected(() -> apply(change), CommonErrorCode.UNAUTHENTICATED);
        assertThat(db.store.findValueByKey(SQUARE_TUBE, PIPE_SPEC, "80*120")).isEmpty();
        assertThat(logs()).isEmpty();

        // 到生效日期由定时任务执行：操作主体是系统任务，提交人记在变更日志里
        AuditActors.runAs(AuditActor.system("主数据变更生效"), () -> apply(change));

        assertThat(db.store.findValueByKey(SQUARE_TUBE, PIPE_SPEC, "80*120")).isPresent();
        assertThat(db.audit.rows().get(db.audit.rows().size() - 1).actor().name()).isEqualTo("主数据变更生效");
        assertThat(lastLog().operatorName()).isEqualTo("集成测试");
    }

    @Test
    void 变更的依据不全的不收() {
        assertThatThrownBy(() -> new DimensionChangeContext(" ", 1, "某人", "原因", null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DimensionChangeContext("MD-1", 1, null, "原因", null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DimensionChangeContext("MD-1", 1, "某人", "", null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.apply(new DropCandidate(1), null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> service.check(null)).isInstanceOf(NullPointerException.class);
    }
}
