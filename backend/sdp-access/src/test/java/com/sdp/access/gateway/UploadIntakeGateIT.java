package com.sdp.access.gateway;

import static com.sdp.access.AccessTestKit.admin;
import static com.sdp.access.AccessTestKit.call;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.access.AccessTestKit.TestClock;
import com.sdp.access.AccessTestKit.TestIds;
import com.sdp.access.gateway.PriceFieldGate.BatchHint;
import com.sdp.access.gateway.PriceFieldGate.DataType;
import com.sdp.access.gateway.PriceFieldGate.RowHint;
import com.sdp.access.gateway.UploadIntakeGate.Outcome;
import com.sdp.access.price.PriceDefaults;
import com.sdp.access.price.PriceItDb;
import com.sdp.access.price.PricePurgeDispatcher;
import com.sdp.access.price.PricePurgePublisher;
import com.sdp.access.price.PriceScope;
import com.sdp.access.price.PriceScopeCatalog;
import com.sdp.access.price.PriceUploadEligibility;
import com.sdp.access.price.PriceUploadReader;
import com.sdp.access.price.PriceUploadService;
import com.sdp.access.price.PriceUploadStatus;
import com.sdp.access.rule.UploadRuleActivator;
import com.sdp.access.rule.UploadRuleCondition;
import com.sdp.access.rule.UploadRuleDataType;
import com.sdp.access.rule.UploadRuleDim;
import com.sdp.access.rule.UploadRuleEnterpriseTraits;
import com.sdp.access.rule.UploadRuleMode;
import com.sdp.access.rule.UploadRuleOp;
import com.sdp.access.rule.UploadRuleQueryService;
import com.sdp.access.rule.UploadRuleService;
import com.sdp.access.rule.UploadRuleTrialSource;
import com.sdp.access.rule.persistence.biz.JdbcUploadRuleStore;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * 上传链路里两步的先后在真的 TiDB 上核对：上传条件规则的过滤（T-M2-04）在前，字段丢弃（T-M2-05）在后——
 * 先按规则决定这一行收不收，再对收下的行丢弃没开的价格字段和禁止字段。
 *
 * <p>规则是用规则的服务真的保存出来的版本，价格上传是用价格上传的服务真的开启出来的设置；
 * 两张表都是照迁移脚本建的临时表（it_prc_ord_ 开头），读写用业务后台服务的真实账号。
 * 企业标识在 9660000 到 9664999 里。
 */
@SdpIntegrationTest
@Timeout(value = 3, unit = TimeUnit.MINUTES)
class UploadIntakeGateIT {

    /** 东八区 2026-12-01 10:00。 */
    private static final Instant START = Instant.parse("2026-12-01T02:00:00Z");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 10, 0);
    private static final long E1 = 9_660_301L;
    private static final long E2 = 9_660_302L;

    private static final UploadRuleCondition ONLY_PIPE = new UploadRuleCondition(UploadRuleMode.INCLUDE,
            UploadRuleDim.CATEGORY, UploadRuleOp.IN, List.of("PIPE"), List.of("管材"));
    private static final UploadRuleCondition NO_WH09 = new UploadRuleCondition(UploadRuleMode.EXCLUDE,
            UploadRuleDim.WAREHOUSE, UploadRuleOp.IN, List.of("WH09"));

    /** 被规则过滤的那几行里的内容：返回的任何地方都不许出现。 */
    private static final String FILTERED_DOC = "DOC-FILTERED-COIL";
    private static final String FILTERED_CUSTOMER = "被过滤行的客户名称";
    private static final BigDecimal FILTERED_PRICE = new BigDecimal("8765.43");
    /** 留下的行里被丢弃的值：也不许出现。 */
    private static final String DROPPED_CUSTOMER = "留下行的客户名称";

    private static PriceItDb db;

    private final TestClock clock = new TestClock(START);
    private final InMemoryAuditLogger audit = new InMemoryAuditLogger();
    private final List<String> steps = new ArrayList<>();
    /** 第二步（字段丢弃）实际收到的行。 */
    private final List<PriceFieldGate.Row> handedToFieldDrop = new ArrayList<>();

    private UploadRuleService rules;
    private PriceUploadService prices;
    private UploadIntakeGate gate;
    private PriceFieldGate fieldGate;

    @BeforeAll
    static void createTables() {
        db = PriceItDb.create("it_prc_ord_");
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    @BeforeEach
    void setUp() {
        db.truncate();
        JdbcUploadRuleStore ruleStore = db.ruleStore();
        TestIds ids = new TestIds();
        rules = new UploadRuleService(ruleStore, new UploadRuleActivator(ruleStore, db.appTransaction(), audit, clock),
                db.appTransaction(), audit, ids, () -> 7, (dim, values) -> Optional.empty(),
                UploadRuleTrialSource.NONE, UploadRuleEnterpriseTraits.NONE, List.of(), clock);
        prices = new PriceUploadService(db.uploadStore(), db.purgeStore(), PriceUploadEligibility.ALL,
                PriceScopeCatalog.ACCEPT_ALL,
                new PricePurgeDispatcher(db.purgeStore(), PricePurgePublisher.NOT_CONNECTED, clock),
                new InMemoryNotificationPublisher(), db.appTransaction(), audit, ids, clock, false);

        // 两个入口各包一层，只为了记下谁先谁后、第二步拿到的是哪些行；做事的还是真的
        UploadRuleGatewayReader ruleReader = new UploadRuleGatewayReader(new UploadRuleQueryService(ruleStore, clock)) {
            @Override
            public <T> Filtered<T> filter(long enterpriseId, String dataType, boolean dailySummary,
                    LocalDateTime receivedAt, List<T> items, Function<T, Row> rowOf) {
                steps.add("规则过滤 " + dataType + (dailySummary ? " 日汇总" : "") + " " + items.size() + " 行");
                return super.filter(enterpriseId, dataType, dailySummary, receivedAt, items, rowOf);
            }
        };
        fieldGate = new PriceFieldGate(new PriceUploadReader(db.uploadStore())) {
            @Override
            public PriceFieldGate.Outcome apply(long enterpriseId, DataType type, List<PriceFieldGate.Row> rows) {
                steps.add("字段丢弃 " + type + " " + rows.size() + " 行");
                handedToFieldDrop.addAll(rows);
                return super.apply(enterpriseId, type, rows);
            }
        };
        gate = new UploadIntakeGate(ruleReader, fieldGate);
    }

    // ------------------------------------------------------------------ 小工具

    /** 改草稿、试算、立即生效；做完把时钟往后拨一分钟。 */
    private void saveRule(long enterpriseId, UploadRuleDataType type, UploadRuleCondition... conditions) {
        call(admin(enterpriseId), () -> rules.putDraft(type, List.of(conditions)));
        call(admin(enterpriseId), () -> rules.trial(type));
        call(admin(enterpriseId), () -> rules.save(type, UploadRuleService.Timing.NOW, null, null));
        clock.advance(Duration.ofMinutes(1));
    }

    private void openPrice(long enterpriseId, PriceScope scope) {
        call(admin(enterpriseId), () -> prices.open(true, PriceUploadStatus.ON_SHARE, scope, PriceDefaults.INITIAL));
        clock.advance(Duration.ofMinutes(1));
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), clock.getZone());
    }

    private static UploadRuleGatewayReader.Row facts(String categoryCode, String warehouseCode, String measureType) {
        return new UploadRuleGatewayReader.Row(LocalDate.of(2026, 12, 1), categoryCode,
                categoryCode == null ? null : "700501", null, categoryCode == null ? null : "730001", warehouseCode,
                null, null, null, measureType, null, null, new BigDecimal("10"), null, Map.of());
    }

    private static Map<String, Object> line(String docNo, String warehouseCode) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("docNo", docNo);
        row.put("lineNo", 1);
        row.put("warehouseCode", warehouseCode);
        row.put("weight", new BigDecimal("10"));
        return row;
    }

    private static Map<String, Object> priced(Map<String, Object> row, BigDecimal unitPrice) {
        row.put("unitPrice", unitPrice);
        row.put("amount", unitPrice.multiply(BigDecimal.TEN));
        return row;
    }

    /**
     * 五行行级销售：
     * 0 管材、WH01、带价格、带客户名称；1 热卷、WH01、带价格、带客户名称；2 管材、WH02、带价格；
     * 3 管材、WH01、不带价格；4 辅料（按数量，非钢材）、WH01、带价格。
     */
    private static List<UploadIntakeGate.Row> fiveLines() {
        Map<String, Object> pipe = priced(line("DOC-PIPE-1", "WH01"), new BigDecimal("4000.5"));
        pipe.put("customerName", DROPPED_CUSTOMER);
        Map<String, Object> coil = priced(line(FILTERED_DOC, "WH01"), FILTERED_PRICE);
        coil.put("customerName", FILTERED_CUSTOMER);
        Map<String, Object> pipeWh02 = priced(line("DOC-PIPE-2", "WH02"), new BigDecimal("4100.5"));
        Map<String, Object> pipeNoPrice = line("DOC-PIPE-3", "WH01");
        Map<String, Object> aux = priced(line("DOC-AUX-1", "WH01"), new BigDecimal("12.5"));
        return List.of(new UploadIntakeGate.Row(pipe, facts("PIPE", "WH01", "TONNAGE")),
                new UploadIntakeGate.Row(coil, facts("HOT_ROLLED_COIL", "WH01", "TONNAGE")),
                new UploadIntakeGate.Row(pipeWh02, facts("PIPE", "WH02", "TONNAGE")),
                new UploadIntakeGate.Row(pipeNoPrice, facts("PIPE", "WH01", "TONNAGE")),
                new UploadIntakeGate.Row(aux, facts("AUX_MATERIAL", "WH01", "QUANTITY")));
    }

    private static List<String> docs(Outcome outcome) {
        return outcome.rows().stream().map(row -> String.valueOf(row.get("docNo"))).toList();
    }

    private static List<String> codes(List<RowHint> hints) {
        return hints.stream().map(RowHint::code).toList();
    }

    // ------------------------------------------------------------------ 先后

    @Test
    void 先按规则过滤再丢弃字段_被过滤的行不进字段丢弃_不计进提示_内容哪里都不出现() {
        saveRule(E1, UploadRuleDataType.SALES, ONLY_PIPE);

        Outcome outcome = gate.apply(E1, DataType.SALES_LINE, now(), fiveLines());

        assertThat(steps).as("规则过滤在前，字段丢弃在后；第二步只拿到留下的三行")
                .containsExactly("规则过滤 SALES 5 行", "字段丢弃 SALES_LINE 3 行");
        assertThat(handedToFieldDrop).extracting(row -> row.fields().get("docNo"))
                .containsExactly("DOC-PIPE-1", "DOC-PIPE-2", "DOC-PIPE-3");
        assertThat(outcome.received()).isEqualTo(5);
        assertThat(outcome.filtered()).as("热卷和辅料不在“只上传管材”里").isEqualTo(2);
        assertThat(outcome.ruleVersionNo()).isEqualTo(1);
        assertThat(outcome.sourceIndexes()).containsExactly(0, 2, 3);
        assertThat(docs(outcome)).containsExactly("DOC-PIPE-1", "DOC-PIPE-2", "DOC-PIPE-3");

        // 价格上传没有开：留下的行里带价格的两行丢弃价格。被过滤的两行也带价格，但不计进来——反过来做的话这里会是 4
        assertThat(outcome.priceEnabled()).isFalse();
        assertThat(outcome.priceDroppedRows()).isEqualTo(2);
        assertThat(outcome.priceKeptRows()).isZero();
        // 留下的行里只有第一行带客户名称。被过滤的热卷那一行也带，但不计进来——反过来做的话这里会是 2
        assertThat(outcome.fieldDroppedRows()).isEqualTo(1);
        assertThat(outcome.hints()).containsExactly(new BatchHint("PRICE_DROPPED", 2, "价格字段未接收（开关关闭）"),
                new BatchHint("FIELD_DROPPED", 1, "收到禁止字段或未定义字段，已丢弃不落盘"));
        assertThat(outcome.rowHints()).hasSize(3);
        assertThat(codes(outcome.rowHints().get(0))).containsExactly("PRICE_DROPPED", "FIELD_DROPPED");
        assertThat(codes(outcome.rowHints().get(1))).containsExactly("PRICE_DROPPED");
        assertThat(outcome.rowHints().get(2)).isEmpty();
        outcome.rows().forEach(row -> assertThat(row).doesNotContainKeys("unitPrice", "amount", "customerName")
                .containsKeys("docNo", "weight"));

        assertThat(outcome.toString()).as("被过滤的行只计数，内容不返回；被丢弃的值也不返回")
                .doesNotContain(FILTERED_DOC).doesNotContain(FILTERED_CUSTOMER)
                .doesNotContain(FILTERED_PRICE.toPlainString()).doesNotContain(DROPPED_CUSTOMER)
                .doesNotContain("4000.5").doesNotContain("DOC-AUX-1");
    }

    @Test
    void 价格开着而且限定了范围_留下的行里范围内的收价格_范围外的丢_被过滤的行不参与() {
        saveRule(E1, UploadRuleDataType.SALES, ONLY_PIPE);
        openPrice(E1, new PriceScope(List.of(), List.of(), List.of(), List.of("WH01")));

        Outcome outcome = gate.apply(E1, DataType.SALES_LINE, now(), fiveLines());

        assertThat(outcome.filtered()).isEqualTo(2);
        assertThat(outcome.priceEnabled()).isTrue();
        assertThat(docs(outcome)).containsExactly("DOC-PIPE-1", "DOC-PIPE-2", "DOC-PIPE-3");
        assertThat(outcome.rows().get(0)).containsEntry("unitPrice", new BigDecimal("4000.5"))
                .doesNotContainKey("customerName");
        assertThat(outcome.rows().get(1)).doesNotContainKeys("unitPrice", "amount");
        assertThat(outcome.priceKeptRows()).isEqualTo(1);
        assertThat(outcome.priceDroppedRows()).isEqualTo(1);
        assertThat(outcome.hints()).containsExactly(
                new BatchHint("PRICE_DROPPED", 1, "价格字段未接收（超出企业设定的上传范围）"),
                new BatchHint("FIELD_DROPPED", 1, "收到禁止字段或未定义字段，已丢弃不落盘"));
        assertThat(outcome.toString()).doesNotContain(FILTERED_DOC).doesNotContain(FILTERED_PRICE.toPlainString());
    }

    @Test
    void 规则把整批都过滤了_字段丢弃拿到的是空的一批_没有任何提示() {
        saveRule(E1, UploadRuleDataType.SALES, ONLY_PIPE, NO_WH09);
        List<UploadIntakeGate.Row> rows = List.of(
                new UploadIntakeGate.Row(priced(line(FILTERED_DOC, "WH09"), FILTERED_PRICE),
                        facts("PIPE", "WH09", "TONNAGE")),
                new UploadIntakeGate.Row(priced(line(FILTERED_DOC + "-2", "WH01"), FILTERED_PRICE),
                        facts("SECTION_STEEL", "WH01", "TONNAGE")));

        Outcome outcome = gate.apply(E1, DataType.SALES_LINE, now(), rows);

        assertThat(steps).containsExactly("规则过滤 SALES 2 行", "字段丢弃 SALES_LINE 0 行");
        assertThat(outcome.received()).isEqualTo(2);
        assertThat(outcome.filtered()).isEqualTo(2);
        assertThat(outcome.rows()).isEmpty();
        assertThat(outcome.rowHints()).isEmpty();
        assertThat(outcome.hints()).isEmpty();
        assertThat(outcome.priceDroppedRows()).isZero();
        assertThat(outcome.toString()).doesNotContain(FILTERED_DOC).doesNotContain(FILTERED_PRICE.toPlainString());
    }

    @Test
    void 没有设过规则的企业_全量留下_字段照样丢弃() {
        openPrice(E1, PriceScope.UNRESTRICTED);

        Outcome outcome = gate.apply(E1, DataType.SALES_LINE, now(), fiveLines());

        assertThat(outcome.ruleVersionNo()).isNull();
        assertThat(outcome.filtered()).isZero();
        assertThat(outcome.sourceIndexes()).containsExactly(0, 1, 2, 3, 4);
        assertThat(outcome.priceKeptRows()).as("三行钢材带价格的都收").isEqualTo(3);
        assertThat(outcome.priceDroppedRows()).as("辅料是非钢材").isEqualTo(1);
        assertThat(outcome.fieldDroppedRows()).isEqualTo(2);
        assertThat(outcome.hints()).containsExactly(
                new BatchHint("PRICE_DROPPED", 1, "价格字段未接收（非钢材不接收价格和金额）"),
                new BatchHint("FIELD_DROPPED", 2, "收到禁止字段或未定义字段，已丢弃不落盘"));
        assertThat(outcome.rows().get(4)).doesNotContainKeys("unitPrice", "amount").containsKey("weight");
        assertThat(outcome.toString()).doesNotContain(FILTERED_CUSTOMER).doesNotContain(DROPPED_CUSTOMER);
    }

    @Test
    void 规则按收到数据那一刻执行的版本算_规则生效以前收到的不过滤_两种情况字段都丢弃() {
        LocalDateTime beforeRule = now();
        clock.advance(Duration.ofMinutes(10));
        saveRule(E1, UploadRuleDataType.SALES, ONLY_PIPE);

        Outcome early = gate.apply(E1, DataType.SALES_LINE, beforeRule, fiveLines());
        Outcome late = gate.apply(E1, DataType.SALES_LINE, now(), fiveLines());

        assertThat(early.filtered()).isZero();
        assertThat(early.ruleVersionNo()).isNull();
        assertThat(early.priceDroppedRows()).isEqualTo(4);
        assertThat(late.filtered()).isEqualTo(2);
        assertThat(late.priceDroppedRows()).isEqualTo(2);
        assertThat(steps).containsExactly("规则过滤 SALES 5 行", "字段丢弃 SALES_LINE 5 行", "规则过滤 SALES 5 行",
                "字段丢弃 SALES_LINE 3 行");
    }

    @Test
    void 规则有条件判断不了的行留下_价格因为不知道是不是钢材而丢弃() {
        saveRule(E1, UploadRuleDataType.SALES, ONLY_PIPE);
        openPrice(E1, PriceScope.UNRESTRICTED);
        List<UploadIntakeGate.Row> rows = List.of(
                new UploadIntakeGate.Row(priced(line("DOC-UNMAPPED", "WH01"), new BigDecimal("3900.5")),
                        facts(null, "WH01", null)),
                new UploadIntakeGate.Row(priced(line("DOC-PIPE-1", "WH01"), new BigDecimal("4000.5")),
                        facts("PIPE", "WH01", "TONNAGE")));

        Outcome outcome = gate.apply(E1, DataType.SALES_LINE, now(), rows);

        assertThat(outcome.filtered()).isZero();
        assertThat(outcome.undetermined()).isEqualTo(1);
        assertThat(docs(outcome)).containsExactly("DOC-UNMAPPED", "DOC-PIPE-1");
        assertThat(outcome.rows().get(0)).doesNotContainKeys("unitPrice", "amount");
        assertThat(outcome.rowHints().get(0).get(0).message())
                .isEqualTo("价格字段未接收（品名尚未映射，无法确认是钢材）");
        assertThat(outcome.rows().get(1)).containsKey("unitPrice");
    }

    @Test
    void 各家企业用各家的规则和价格设置() {
        saveRule(E1, UploadRuleDataType.SALES, ONLY_PIPE);
        openPrice(E2, PriceScope.UNRESTRICTED);

        Outcome first = gate.apply(E1, DataType.SALES_LINE, now(), fiveLines());
        Outcome second = gate.apply(E2, DataType.SALES_LINE, now(), fiveLines());

        assertThat(first.filtered()).isEqualTo(2);
        assertThat(first.priceEnabled()).isFalse();
        assertThat(second.filtered()).isZero();
        assertThat(second.priceEnabled()).isTrue();
        assertThat(second.priceKeptRows()).isEqualTo(3);
    }

    // ------------------------------------------------------------------ 三种数据

    @Test
    void 日汇总用销售的规则_库存快照用库存的规则_库存里的价格按未定义字段丢弃() {
        saveRule(E1, UploadRuleDataType.SALES, ONLY_PIPE);
        saveRule(E1, UploadRuleDataType.INVENTORY, NO_WH09);
        openPrice(E1, PriceScope.UNRESTRICTED);
        Map<String, Object> dailyPipe = new LinkedHashMap<>();
        dailyPipe.put("warehouseCode", "WH01");
        dailyPipe.put("netWeight", new BigDecimal("120"));
        dailyPipe.put("amount", new BigDecimal("480000.5"));
        Map<String, Object> dailyCoil = new LinkedHashMap<>(dailyPipe);
        dailyCoil.put("amount", FILTERED_PRICE);
        Map<String, Object> stockWh01 = new LinkedHashMap<>();
        stockWh01.put("warehouseCode", "WH01");
        stockWh01.put("weight", new BigDecimal("300"));
        stockWh01.put("unitPrice", new BigDecimal("4000.5"));
        Map<String, Object> stockWh09 = new LinkedHashMap<>(stockWh01);
        stockWh09.put("warehouseCode", "WH09");

        Outcome daily = gate.apply(E1, DataType.SALES_DAILY_SUMMARY, now(), List.of(
                new UploadIntakeGate.Row(dailyPipe, facts("PIPE", "WH01", "TONNAGE")),
                new UploadIntakeGate.Row(dailyCoil, facts("HOT_ROLLED_COIL", "WH01", "TONNAGE"))));
        Outcome stock = gate.apply(E1, DataType.INVENTORY_SNAPSHOT, now(), List.of(
                new UploadIntakeGate.Row(stockWh01, facts("HOT_ROLLED_COIL", "WH01", "TONNAGE")),
                new UploadIntakeGate.Row(stockWh09, facts("PIPE", "WH09", "TONNAGE"))));

        assertThat(steps).containsExactly("规则过滤 SALES 日汇总 2 行", "字段丢弃 SALES_DAILY_SUMMARY 1 行",
                "规则过滤 INVENTORY 2 行", "字段丢弃 INVENTORY_SNAPSHOT 1 行");
        assertThat(daily.filtered()).isEqualTo(1);
        assertThat(daily.rows()).hasSize(1);
        assertThat(daily.rows().get(0)).containsEntry("amount", new BigDecimal("480000.5"));
        assertThat(daily.priceKeptRows()).isEqualTo(1);
        assertThat(stock.filtered()).as("库存的规则排除 WH09；销售的“只上传管材”管不到库存").isEqualTo(1);
        assertThat(stock.rows()).hasSize(1);
        assertThat(stock.rows().get(0)).containsOnlyKeys("warehouseCode", "weight");
        assertThat(stock.hints()).containsExactly(
                new BatchHint("FIELD_DROPPED", 1, "收到禁止字段或未定义字段，已丢弃不落盘"));
        assertThat(stock.priceDroppedRows()).isZero();
    }

    // ------------------------------------------------------------------ 单独用字段丢弃的入口

    @Test
    void 字段丢弃的入口_每一批都按那一刻的设置算_开了就收_关了就丢() {
        PriceFieldGate.Row row = new PriceFieldGate.Row(priced(line("DOC-1", "WH01"), new BigDecimal("4000.5")), true,
                "PIPE", "700501", "730001");

        PriceFieldGate.Outcome off = fieldGate.apply(E1, DataType.SALES_LINE, List.of(row));
        openPrice(E1, PriceScope.UNRESTRICTED);
        PriceFieldGate.Outcome on = fieldGate.apply(E1, DataType.SALES_LINE, List.of(row));
        call(admin(E1), () -> prices.close(false));
        PriceFieldGate.Outcome closed = fieldGate.apply(E1, DataType.SALES_LINE, List.of(row));

        assertThat(off.priceEnabled()).isFalse();
        assertThat(off.rows().get(0)).doesNotContainKeys("unitPrice", "amount");
        assertThat(on.priceEnabled()).isTrue();
        assertThat(on.rows().get(0)).containsKeys("unitPrice", "amount");
        assertThat(on.rowHints().get(0)).isEmpty();
        assertThat(closed.priceEnabled()).isFalse();
        assertThat(closed.rows().get(0)).doesNotContainKeys("unitPrice", "amount");
        assertThat(closed.hints()).containsExactly(new BatchHint("PRICE_DROPPED", 1, "价格字段未接收（开关关闭）"));
    }

    @Test
    void 字段丢弃的入口_什么都没对上的行价格不收_报文最外层的多余字段丢弃() {
        openPrice(E1, PriceScope.UNRESTRICTED);
        PriceFieldGate.Row row = PriceFieldGate.Row.unresolved(priced(line("DOC-1", "WH01"),
                new BigDecimal("4000.5")));
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("items", List.of());
        envelope.put("operator", DROPPED_CUSTOMER);

        PriceFieldGate.Outcome outcome = fieldGate.apply(E1, DataType.SALES_LINE, List.of(row));
        PriceFieldGate.Envelope cleaned = fieldGate.applyEnvelope(DataType.SALES_LINE, envelope);

        assertThat(outcome.rows().get(0)).doesNotContainKeys("unitPrice", "amount");
        assertThat(outcome.priceDroppedRows()).isEqualTo(1);
        assertThat(cleaned.fields()).containsOnlyKeys("items");
        assertThat(cleaned.hint().code()).isEqualTo(PriceFieldGate.FIELD_DROPPED);
        assertThat(cleaned.hint().fields()).containsExactly("operator");
        assertThat(cleaned.toString()).doesNotContain(DROPPED_CUSTOMER);
        assertThat(fieldGate.applyEnvelope(DataType.SALES_LINE, Map.of("items", List.of())).hint()).isNull();
    }

    @Test
    void 参数不对的拒绝() {
        assertThatThrownBy(() -> gate.apply(E1, null, NOW, List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> gate.apply(E1, DataType.SALES_LINE, NOW, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> gate.apply(E1, DataType.SALES_LINE, NOW,
                List.of(new UploadIntakeGate.Row(Map.of(), null)))).isInstanceOf(IllegalArgumentException.class);
        assertThat(steps).as("参数不对的到不了任何一步").isEmpty();
        PriceFieldGate plain = new PriceFieldGate(new PriceUploadReader(db.uploadStore()));
        assertThatThrownBy(() -> plain.apply(E1, null, List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> plain.apply(E1, DataType.SALES_LINE, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> plain.applyEnvelope(null, Map.of())).isInstanceOf(IllegalArgumentException.class);
    }
}
