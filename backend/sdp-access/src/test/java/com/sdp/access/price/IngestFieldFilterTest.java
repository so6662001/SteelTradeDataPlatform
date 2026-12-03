package com.sdp.access.price;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.access.price.IngestFieldFilter.BatchHint;
import com.sdp.access.price.IngestFieldFilter.EnvelopeResult;
import com.sdp.access.price.IngestFieldFilter.PriceDropReason;
import com.sdp.access.price.IngestFieldFilter.Result;
import com.sdp.access.price.IngestFieldFilter.RowHint;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 字段丢弃的规则逐条核对（US-S03 的三条验收标准；DN-50、DN-72、13.7、DQ-27）。纯函数，不用库。
 */
class IngestFieldFilterTest {

    private static final IngestDataType LINE = IngestDataType.SALES_LINE;
    private static final IngestDataType DAILY = IngestDataType.SALES_DAILY_SUMMARY;
    private static final IngestDataType INVENTORY = IngestDataType.INVENTORY_SNAPSHOT;

    private static final PriceUploadSetting OFF = PriceUploadSetting.initial(1L);
    private static final PriceUploadSetting ON = on(PriceUploadStatus.ON_SHARE, PriceScope.UNRESTRICTED);
    private static final IngestRowFacts STEEL = new IngestRowFacts(true, "PIPE", "700501", "730001");
    private static final IngestRowFacts NON_STEEL = new IngestRowFacts(false, "AUX_MATERIAL", "700901", null);

    /** 测试里当作“被丢弃的值”的几个记号：返回的任何地方都不许出现。 */
    private static final String SECRET_CUSTOMER = "某某建设集团有限公司";
    private static final String SECRET_SALESMAN = "张业务";
    private static final BigDecimal SECRET_PRICE = new BigDecimal("4321.09");
    private static final BigDecimal SECRET_AMOUNT = new BigDecimal("135246.80");

    private static PriceUploadSetting on(PriceUploadStatus status, PriceScope scope) {
        return new PriceUploadSetting(1L, status, scope, PriceDefaults.INITIAL, null, null, null, null, null, 1L,
                null, null);
    }

    /** 一行带价格的行级销售。 */
    private static Map<String, Object> pricedLine() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("docNo", "XS001");
        row.put("lineNo", 1);
        row.put("bizDate", "2026-12-01");
        row.put("warehouseCode", "WH01");
        row.put("productName", "焊管");
        row.put("weight", new BigDecimal("12.345"));
        row.put("unitPrice", SECRET_PRICE);
        row.put("amount", SECRET_AMOUNT);
        row.put("taxIncluded", true);
        row.put("priceTerm", "DELIVERED");
        return row;
    }

    private static Result filter(IngestDataType type, PriceUploadSetting setting, Map<String, Object> row,
            IngestRowFacts facts) {
        return IngestFieldFilter.filter(type, setting, List.of(row), Arrays.asList(facts));
    }

    private static RowHint only(Result result, String code) {
        List<RowHint> hints = result.rowHints().get(0).stream().filter(hint -> hint.code().equals(code)).toList();
        assertThat(hints).as(code).hasSize(1);
        return hints.get(0);
    }

    // ------------------------------------------------------------------ 价格：开关

    @Test
    void 开关关闭_价格和金额整组丢弃_销量照常留下_提示开关关闭() {
        Result result = filter(LINE, OFF, pricedLine(), STEEL);

        assertThat(result.rows().get(0)).containsOnlyKeys("docNo", "lineNo", "bizDate", "warehouseCode",
                "productName", "weight");
        assertThat(result.rows().get(0)).containsEntry("weight", new BigDecimal("12.345"));
        RowHint hint = only(result, IngestFieldFilter.PRICE_DROPPED);
        assertThat(hint.message()).isEqualTo("价格字段未接收（开关关闭）");
        assertThat(hint.fields()).containsExactly("unitPrice", "amount", "taxIncluded", "priceTerm");
        assertThat(hint.dropped()).isEqualTo(4);
        assertThat(result.hints()).containsExactly(new BatchHint("PRICE_DROPPED", 1, "价格字段未接收（开关关闭）"));
        assertThat(result.priceDroppedRows()).isEqualTo(1);
        assertThat(result.priceKeptRows()).isZero();
        assertThat(result.fieldDroppedRows()).isZero();
    }

    @Test
    void 开着_钢材_范围不限_价格留下_没有提示() {
        Result result = filter(LINE, ON, pricedLine(), STEEL);

        assertThat(result.rows().get(0)).isEqualTo(pricedLine());
        assertThat(result.rowHints().get(0)).isEmpty();
        assertThat(result.hints()).isEmpty();
        assertThat(result.priceKeptRows()).isEqualTo(1);
        assertThat(result.priceDroppedRows()).isZero();
    }

    @Test
    void 仅自查与对标的开启也收价格() {
        Result result = filter(LINE, on(PriceUploadStatus.ON_SELF, PriceScope.UNRESTRICTED), pricedLine(), STEEL);

        assertThat(result.rows().get(0)).containsKeys("unitPrice", "amount");
        assertThat(result.priceKeptRows()).isEqualTo(1);
    }

    @Test
    void 行级销售的价格组七个字段都算价格() {
        Map<String, Object> row = pricedLine();
        row.put("taxRate", new BigDecimal("0.13"));
        row.put("provisional", false);
        row.put("paymentTerm", "现款");

        Result off = filter(LINE, OFF, row, STEEL);
        assertThat(only(off, IngestFieldFilter.PRICE_DROPPED).fields()).containsExactlyInAnyOrder("unitPrice",
                "amount", "taxIncluded", "taxRate", "priceTerm", "provisional", "paymentTerm");
        assertThat(off.rows().get(0)).doesNotContainKeys("unitPrice", "amount", "taxIncluded", "taxRate",
                "priceTerm", "provisional", "paymentTerm");

        assertThat(filter(LINE, ON, row, STEEL).rows().get(0)).isEqualTo(row);
    }

    // ------------------------------------------------------------------ 价格：钢材不钢材

    @Test
    void 非钢材行的价格一律丢弃_开着也丢() {
        Result result = filter(LINE, ON, pricedLine(), NON_STEEL);

        assertThat(result.rows().get(0)).doesNotContainKeys("unitPrice", "amount", "taxIncluded", "priceTerm");
        assertThat(only(result, IngestFieldFilter.PRICE_DROPPED).message())
                .isEqualTo("价格字段未接收（非钢材不接收价格和金额）");
    }

    @Test
    void 不知道是不是钢材_价格丢弃() {
        Result unknown = filter(LINE, ON, pricedLine(), IngestRowFacts.UNKNOWN);
        Result missing = IngestFieldFilter.filter(LINE, ON, List.of(pricedLine()), null);

        for (Result result : List.of(unknown, missing)) {
            assertThat(result.rows().get(0)).doesNotContainKeys("unitPrice", "amount");
            assertThat(only(result, IngestFieldFilter.PRICE_DROPPED).message())
                    .isEqualTo("价格字段未接收（品名尚未映射，无法确认是钢材）");
        }
    }

    // ------------------------------------------------------------------ 价格：范围

    @Test
    void 超出范围_价格丢弃_范围里的留下() {
        PriceUploadSetting pipesInWh01 = on(PriceUploadStatus.ON_SHARE,
                new PriceScope(List.of("PIPE"), List.of(), List.of(), List.of("WH01")));
        Map<String, Object> otherWarehouse = pricedLine();
        otherWarehouse.put("warehouseCode", "WH02");

        Result result = IngestFieldFilter.filter(LINE, pipesInWh01,
                List.of(pricedLine(), otherWarehouse, pricedLine()),
                List.of(STEEL, STEEL, new IngestRowFacts(true, "HOT_ROLLED_COIL", "700201", "730001")));

        assertThat(result.rows().get(0)).containsKeys("unitPrice", "amount");
        assertThat(result.rows().get(1)).doesNotContainKeys("unitPrice", "amount").containsKey("weight");
        assertThat(result.rows().get(2)).doesNotContainKeys("unitPrice", "amount").containsKey("weight");
        assertThat(result.rowHints().get(0)).isEmpty();
        assertThat(result.rowHints().get(1).get(0).message()).isEqualTo("价格字段未接收（超出企业设定的上传范围）");
        assertThat(result.rowHints().get(2).get(0).message()).isEqualTo("价格字段未接收（超出企业设定的上传范围）");
        assertThat(result.priceKeptRows()).isEqualTo(1);
        assertThat(result.priceDroppedRows()).isEqualTo(2);
        assertThat(result.hints()).containsExactly(
                new BatchHint("PRICE_DROPPED", 2, "价格字段未接收（超出企业设定的上传范围）"));
    }

    @Test
    void 范围的四个维度各自起作用() {
        PriceUploadSetting byProduct = on(PriceUploadStatus.ON_SHARE,
                new PriceScope(List.of(), List.of("700501"), List.of(), List.of()));
        PriceUploadSetting byMill = on(PriceUploadStatus.ON_SHARE,
                new PriceScope(List.of(), List.of(), List.of("730002"), List.of()));

        assertThat(filter(LINE, byProduct, pricedLine(), STEEL).priceKeptRows()).isEqualTo(1);
        assertThat(filter(LINE, byProduct, pricedLine(), new IngestRowFacts(true, "PIPE", "700502", "730001"))
                .priceDroppedRows()).isEqualTo(1);
        assertThat(filter(LINE, byMill, pricedLine(), STEEL).priceDroppedRows()).isEqualTo(1);
        assertThat(filter(LINE, byMill, pricedLine(), new IngestRowFacts(true, "PIPE", "700501", "730002"))
                .priceKeptRows()).isEqualTo(1);
    }

    @Test
    void 限定了品牌而这一行的品牌没对上_价格丢弃() {
        PriceUploadSetting byMill = on(PriceUploadStatus.ON_SHARE,
                new PriceScope(List.of(), List.of(), List.of("730001"), List.of()));

        Result result = filter(LINE, byMill, pricedLine(), new IngestRowFacts(true, "PIPE", "700501", null));

        assertThat(only(result, IngestFieldFilter.PRICE_DROPPED).message())
                .isEqualTo("价格字段未接收（超出企业设定的上传范围）");
    }

    @Test
    void 限定了仓库而这一行没有仓库编码或者不是文字_价格丢弃() {
        PriceUploadSetting byWarehouse = on(PriceUploadStatus.ON_SHARE,
                new PriceScope(List.of(), List.of(), List.of(), List.of("WH01")));
        Map<String, Object> noWarehouse = pricedLine();
        noWarehouse.remove("warehouseCode");
        Map<String, Object> numberWarehouse = pricedLine();
        numberWarehouse.put("warehouseCode", 1);
        Map<String, Object> padded = pricedLine();
        padded.put("warehouseCode", " WH01 ");

        assertThat(filter(LINE, byWarehouse, noWarehouse, STEEL).priceDroppedRows()).isEqualTo(1);
        assertThat(filter(LINE, byWarehouse, numberWarehouse, STEEL).priceDroppedRows()).isEqualTo(1);
        assertThat(filter(LINE, byWarehouse, padded, STEEL).priceKeptRows()).as("首尾空白不算").isEqualTo(1);
    }

    @Test
    void 原因按先后只报第一个_开关关闭先于不知道是不是钢材先于非钢材先于超出范围() {
        PriceUploadSetting narrow = on(PriceUploadStatus.ON_SHARE,
                new PriceScope(List.of("PIPE"), List.of(), List.of(), List.of()));

        assertThat(only(filter(LINE, OFF, pricedLine(), NON_STEEL), "PRICE_DROPPED").message())
                .isEqualTo(PriceDropReason.SWITCH_OFF.message());
        assertThat(only(filter(LINE, OFF, pricedLine(), IngestRowFacts.UNKNOWN), "PRICE_DROPPED").message())
                .isEqualTo(PriceDropReason.SWITCH_OFF.message());
        assertThat(only(filter(LINE, narrow, pricedLine(), IngestRowFacts.UNKNOWN), "PRICE_DROPPED").message())
                .isEqualTo(PriceDropReason.STEEL_UNKNOWN.message());
        assertThat(only(filter(LINE, narrow, pricedLine(), NON_STEEL), "PRICE_DROPPED").message())
                .isEqualTo(PriceDropReason.NON_STEEL.message());
        assertThat(PriceDropReason.values()).containsExactly(PriceDropReason.SWITCH_OFF,
                PriceDropReason.STEEL_UNKNOWN, PriceDropReason.NON_STEEL, PriceDropReason.OUT_OF_SCOPE);
    }

    @Test
    void 批次汇总_价格的按原因各一条_条数是行数() {
        PriceUploadSetting pipes = on(PriceUploadStatus.ON_SHARE,
                new PriceScope(List.of("PIPE"), List.of(), List.of(), List.of()));
        Map<String, Object> noPrice = pricedLine();
        noPrice.keySet().removeAll(List.of("unitPrice", "amount", "taxIncluded", "priceTerm"));

        Result result = IngestFieldFilter.filter(LINE, pipes,
                List.of(pricedLine(), pricedLine(), pricedLine(), pricedLine(), noPrice),
                Arrays.asList(STEEL, NON_STEEL, NON_STEEL, new IngestRowFacts(true, "SECTION_STEEL", "1", "2"),
                        NON_STEEL));

        assertThat(result.hints()).containsExactly(
                new BatchHint("PRICE_DROPPED", 2, "价格字段未接收（非钢材不接收价格和金额）"),
                new BatchHint("PRICE_DROPPED", 1, "价格字段未接收（超出企业设定的上传范围）"));
        assertThat(result.priceKeptRows()).isEqualTo(1);
        assertThat(result.priceDroppedRows()).isEqualTo(3);
        assertThat(result.rowHints().get(4)).as("没有带价格的行没有提示").isEmpty();
    }

    @Test
    void 没有带价格字段的行_关着也没有提示() {
        Map<String, Object> row = pricedLine();
        row.keySet().removeAll(List.of("unitPrice", "amount", "taxIncluded", "priceTerm"));

        Result result = filter(LINE, OFF, row, STEEL);

        assertThat(result.rows().get(0)).isEqualTo(row);
        assertThat(result.rowHints().get(0)).isEmpty();
        assertThat(result.priceDroppedRows()).isZero();
        assertThat(result.priceKeptRows()).isZero();
    }

    @Test
    void 价格字段给的是空值_等于没有带_不提示也不留() {
        Map<String, Object> row = pricedLine();
        row.put("unitPrice", null);
        row.put("amount", null);
        row.remove("taxIncluded");
        row.remove("priceTerm");

        Result off = filter(LINE, OFF, row, STEEL);
        Result on = filter(LINE, ON, row, STEEL);

        for (Result result : List.of(off, on)) {
            assertThat(result.rows().get(0)).doesNotContainKeys("unitPrice", "amount");
            assertThat(result.rowHints().get(0)).isEmpty();
            assertThat(result.priceDroppedRows()).isZero();
            assertThat(result.priceKeptRows()).isZero();
        }
    }

    // ------------------------------------------------------------------ 三种数据

    @Test
    void 日汇总的价格组是金额和它的口径_日汇总里的单价是未定义字段() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("warehouseCode", "WH01");
        row.put("productName", "焊管");
        row.put("netWeight", new BigDecimal("100.5"));
        row.put("lineCount", 12);
        row.put("amount", SECRET_AMOUNT);
        row.put("taxIncluded", true);
        row.put("priceTerm", "EX_WAREHOUSE");
        row.put("provisional", false);
        row.put("unitPrice", SECRET_PRICE);

        Result off = filter(DAILY, OFF, row, STEEL);
        assertThat(off.rows().get(0)).containsOnlyKeys("warehouseCode", "productName", "netWeight", "lineCount");
        assertThat(only(off, "PRICE_DROPPED").fields()).containsExactly("amount", "taxIncluded", "priceTerm",
                "provisional");
        assertThat(only(off, "FIELD_DROPPED").fields()).containsExactly("unitPrice");

        Result on = filter(DAILY, ON, row, STEEL);
        assertThat(on.rows().get(0)).containsKeys("amount", "taxIncluded", "priceTerm", "provisional")
                .doesNotContainKey("unitPrice");
        assertThat(on.priceKeptRows()).isEqualTo(1);
    }

    @Test
    void 库存快照没有价格组_带来的价格和金额按未定义字段丢弃_开着也丢() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("warehouseCode", "WH01");
        row.put("productName", "焊管");
        row.put("weight", new BigDecimal("300"));
        row.put("stockType", "自有");
        row.put("unitPrice", SECRET_PRICE);
        row.put("amount", SECRET_AMOUNT);

        Result result = filter(INVENTORY, ON, row, STEEL);

        assertThat(result.rows().get(0)).containsOnlyKeys("warehouseCode", "productName", "weight", "stockType");
        assertThat(only(result, "FIELD_DROPPED").fields()).containsExactly("unitPrice", "amount");
        assertThat(result.priceDroppedRows()).isZero();
        assertThat(result.priceKeptRows()).isZero();
        assertThat(result.fieldDroppedRows()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ 禁止字段、未定义字段

    @Test
    void 客户名称_业务员_成本_毛利直接丢弃_并提示() {
        Map<String, Object> row = pricedLine();
        row.put("customerName", SECRET_CUSTOMER);
        row.put("salesman", SECRET_SALESMAN);
        row.put("cost", new BigDecimal("3999.99"));
        row.put("grossProfit", new BigDecimal("321.10"));
        row.put("customerType", "终端");

        Result result = filter(LINE, ON, row, STEEL);

        assertThat(result.rows().get(0)).doesNotContainKeys("customerName", "salesman", "cost", "grossProfit")
                .containsEntry("customerType", "终端").containsKeys("unitPrice", "amount");
        RowHint hint = only(result, IngestFieldFilter.FIELD_DROPPED);
        assertThat(hint.message()).isEqualTo("收到禁止字段或未定义字段，已丢弃不落盘");
        assertThat(hint.fields()).containsExactly("customerName", "salesman", "cost", "grossProfit");
        assertThat(hint.dropped()).isEqualTo(4);
        assertThat(result.hints()).containsExactly(
                new BatchHint("FIELD_DROPPED", 1, "收到禁止字段或未定义字段，已丢弃不落盘"));
        assertThat(result.fieldDroppedRows()).isEqualTo(1);
    }

    @Test
    void 任何没有定义的字段都丢弃_大小写不一样也算没有定义() {
        Map<String, Object> row = pricedLine();
        row.put("remark", "随便写的备注");
        row.put("Weight", 1);
        row.put("UNITPRICE", SECRET_PRICE);
        row.put("x-internal", "abc");

        Result result = filter(LINE, ON, row, STEEL);

        assertThat(result.rows().get(0)).isEqualTo(pricedLine());
        assertThat(only(result, "FIELD_DROPPED").fields()).containsExactly("remark", "Weight", "UNITPRICE",
                "x-internal");
    }

    @Test
    void 一行里价格和禁止字段都被丢弃_两条提示都有() {
        Map<String, Object> row = pricedLine();
        row.put("customerName", SECRET_CUSTOMER);

        Result result = filter(LINE, OFF, row, STEEL);

        assertThat(result.rowHints().get(0)).extracting(RowHint::code)
                .containsExactly("PRICE_DROPPED", "FIELD_DROPPED");
        assertThat(result.hints()).extracting(BatchHint::code).containsExactly("PRICE_DROPPED", "FIELD_DROPPED");
    }

    @Test
    void 清单里的字段值只收文字数字真假_数组和嵌套对象丢弃() {
        Map<String, Object> row = pricedLine();
        row.put("material", List.of("Q235B", SECRET_CUSTOMER));
        row.put("spec", Map.of("customerName", SECRET_CUSTOMER));
        row.put("amount", List.of(SECRET_AMOUNT));
        row.put("millName", null);

        Result result = filter(LINE, ON, row, STEEL);

        assertThat(result.rows().get(0)).doesNotContainKeys("material", "spec", "amount")
                .containsEntry("millName", null).containsKey("unitPrice");
        assertThat(only(result, "FIELD_DROPPED").fields()).containsExactlyInAnyOrder("material", "spec", "amount");
        assertThat(result.toString()).doesNotContain(SECRET_CUSTOMER).doesNotContain(SECRET_AMOUNT.toPlainString());
    }

    @Test
    void 规格属性只收认得的键_别的键丢弃_不是对象的整个丢弃() {
        Map<String, Object> attrs = new LinkedHashMap<>();
        attrs.put("thickness", new BigDecimal("2.75"));
        attrs.put("width", 1250);
        attrs.put("customerName", SECRET_CUSTOMER);
        attrs.put("wallThickness", Map.of("x", SECRET_SALESMAN));
        Map<String, Object> row = pricedLine();
        row.put("specAttrs", attrs);

        Result result = filter(LINE, ON, row, STEEL);

        assertThat(result.rows().get(0).get("specAttrs")).isEqualTo(
                Map.of("thickness", new BigDecimal("2.75"), "width", 1250));
        assertThat(only(result, "FIELD_DROPPED").fields()).containsExactly("specAttrs.customerName",
                "specAttrs.wallThickness");

        Map<String, Object> wrongShape = pricedLine();
        wrongShape.put("specAttrs", "thickness=2.75;" + SECRET_CUSTOMER);
        Result dropped = filter(LINE, ON, wrongShape, STEEL);
        assertThat(dropped.rows().get(0)).doesNotContainKey("specAttrs");
        assertThat(only(dropped, "FIELD_DROPPED").fields()).containsExactly("specAttrs");
    }

    @Test
    void 被丢弃的值不出现在返回的任何地方() {
        Map<String, Object> row = pricedLine();
        row.put("customerName", SECRET_CUSTOMER);
        row.put("salesman", SECRET_SALESMAN);
        row.put("specAttrs", new LinkedHashMap<>(Map.of("note", SECRET_SALESMAN)));

        Result result = filter(LINE, OFF, row, NON_STEEL);

        assertThat(result.toString()).doesNotContain(SECRET_CUSTOMER).doesNotContain(SECRET_SALESMAN)
                .doesNotContain(SECRET_PRICE.toPlainString()).doesNotContain(SECRET_AMOUNT.toPlainString());
    }

    @Test
    void 字段名写得不规矩的不列进提示_只计数() {
        Map<String, Object> row = pricedLine();
        row.put(SECRET_CUSTOMER, 1);
        row.put("customer name=" + SECRET_SALESMAN, 2);
        row.put("a".repeat(65), 3);
        row.put(null, 4);
        row.put("ok_name", 5);

        Result result = filter(LINE, ON, row, STEEL);

        RowHint hint = only(result, "FIELD_DROPPED");
        assertThat(hint.fields()).containsExactly("ok_name");
        assertThat(hint.dropped()).isEqualTo(5);
        assertThat(result.toString()).doesNotContain(SECRET_CUSTOMER).doesNotContain(SECRET_SALESMAN);
    }

    @Test
    void 提示里列的字段名有上限_个数照实() {
        Map<String, Object> row = pricedLine();
        for (int i = 0; i < IngestFieldFilter.MAX_LISTED_FIELDS + 15; i++) {
            row.put("extra" + i, i);
        }

        RowHint hint = only(filter(LINE, ON, row, STEEL), "FIELD_DROPPED");

        assertThat(hint.fields()).hasSize(IngestFieldFilter.MAX_LISTED_FIELDS);
        assertThat(hint.dropped()).isEqualTo(IngestFieldFilter.MAX_LISTED_FIELDS + 15);
    }

    // ------------------------------------------------------------------ 行的对应、不改传进来的东西

    @Test
    void 返回的行和传进来的一一对应_顺序不变_传进来的行不动() {
        Map<String, Object> first = pricedLine();
        first.put("docNo", "A");
        first.put("customerName", SECRET_CUSTOMER);
        Map<String, Object> second = pricedLine();
        second.put("docNo", "B");
        Map<String, Object> firstBefore = new LinkedHashMap<>(first);
        Map<String, Object> secondBefore = new LinkedHashMap<>(second);

        Result result = IngestFieldFilter.filter(LINE, OFF, List.of(first, second), List.of(STEEL, STEEL));

        assertThat(result.rows()).hasSize(2);
        assertThat(result.rowHints()).hasSize(2);
        assertThat(result.rows().get(0)).containsEntry("docNo", "A");
        assertThat(result.rows().get(1)).containsEntry("docNo", "B");
        assertThat(first).isEqualTo(firstBefore);
        assertThat(second).isEqualTo(secondBefore);
        assertThat(result.rows().get(0)).isNotSameAs(first);
    }

    @Test
    void 留下的字段保持原来的先后() {
        Result result = filter(LINE, ON, pricedLine(), STEEL);

        assertThat(new ArrayList<>(result.rows().get(0).keySet()))
                .isEqualTo(new ArrayList<>(pricedLine().keySet()));
    }

    @Test
    void 返回的行和提示改不了() {
        Result result = filter(LINE, OFF, pricedLine(), STEEL);

        assertThatThrownBy(() -> result.rows().get(0).put("unitPrice", SECRET_PRICE))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> result.rows().add(Map.of())).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> result.rowHints().get(0).clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void 空的一批() {
        Result result = IngestFieldFilter.filter(LINE, OFF, List.of(), List.of());

        assertThat(result.rows()).isEmpty();
        assertThat(result.hints()).isEmpty();
    }

    @Test
    void 参数不对的拒绝() {
        assertThatThrownBy(() -> IngestFieldFilter.filter(null, OFF, List.of(), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IngestFieldFilter.filter(LINE, null, List.of(), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IngestFieldFilter.filter(LINE, OFF, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IngestFieldFilter.filter(LINE, OFF, List.of(pricedLine()), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IngestFieldFilter.filter(LINE, OFF, Arrays.asList((Map<String, Object>) null), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------------ 报文最外层

    @Test
    void 报文最外层_清单以外的字段丢弃_行原样带着() {
        List<Map<String, Object>> items = List.of(pricedLine());
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("sourceSystem", "ERP-A");
        envelope.put("bizDate", "2026-12-01");
        envelope.put("summaryBatchNo", "B001");
        envelope.put("seq", 1);
        envelope.put("isLast", true);
        envelope.put("items", items);
        envelope.put("operator", SECRET_SALESMAN);
        envelope.put("totalAmount", SECRET_AMOUNT);

        EnvelopeResult result = IngestFieldFilter.filterEnvelope(DAILY, envelope);

        assertThat(result.envelope()).containsOnlyKeys("sourceSystem", "bizDate", "summaryBatchNo", "seq", "isLast",
                "items");
        assertThat(result.envelope().get("items")).isSameAs(items);
        assertThat(result.hint().code()).isEqualTo("FIELD_DROPPED");
        assertThat(result.hint().fields()).containsExactly("operator", "totalAmount");
        assertThat(result.hint().toString()).doesNotContain(SECRET_SALESMAN)
                .doesNotContain(SECRET_AMOUNT.toPlainString());
    }

    @Test
    void 报文最外层_三种数据各有各的清单_没有多余字段时没有提示() {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("items", List.of());
        line.put("sourceSystem", "ERP-A");
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("sourceSystem", "ERP-A");
        snapshot.put("snapshotDate", "2026-12-01");
        snapshot.put("snapshotBatchNo", "S1");
        snapshot.put("seq", 1);
        snapshot.put("isLast", false);
        snapshot.put("items", List.of());

        EnvelopeResult lineResult = IngestFieldFilter.filterEnvelope(LINE, line);
        assertThat(lineResult.envelope()).containsOnlyKeys("items");
        assertThat(lineResult.hint().fields()).containsExactly("sourceSystem");

        EnvelopeResult snapshotResult = IngestFieldFilter.filterEnvelope(INVENTORY, snapshot);
        assertThat(snapshotResult.envelope()).isEqualTo(snapshot);
        assertThat(snapshotResult.hint()).isNull();

        Map<String, Object> nested = new LinkedHashMap<>(snapshot);
        nested.put("seq", List.of(1, 2));
        assertThat(IngestFieldFilter.filterEnvelope(INVENTORY, nested).hint().fields()).containsExactly("seq");
    }

    // ------------------------------------------------------------------ 清单本身

    @Test
    void 清单里没有客户名称业务员成本毛利这一类字段_价格组和平常字段不重叠() {
        for (IngestDataType type : IngestDataType.values()) {
            assertThat(IngestFieldCatalog.plainFields(type)).as(type.name())
                    .doesNotContain("customerName", "customer", "salesman", "salesperson", "cost", "costPrice",
                            "grossProfit", "profit", "margin", "contact", "phone", "remark");
            assertThat(IngestFieldCatalog.priceFields(type)).as(type.name() + " 的价格组和平常字段不重叠")
                    .noneMatch(IngestFieldCatalog.plainFields(type)::contains);
        }
        assertThat(IngestFieldCatalog.priceFields(LINE)).containsExactly("unitPrice", "amount", "taxIncluded",
                "taxRate", "priceTerm", "provisional", "paymentTerm");
        assertThat(IngestFieldCatalog.priceFields(DAILY)).containsExactly("amount", "taxIncluded", "priceTerm",
                "provisional");
        assertThat(IngestFieldCatalog.priceFields(INVENTORY)).isEmpty();
        assertThat(IngestFieldCatalog.plainFields(INVENTORY)).doesNotContain("unitPrice", "amount");
    }

    @Test
    void 清单和原型接口文档的字段表对得上() {
        assertThat(IngestFieldCatalog.plainFields(LINE)).containsExactlyInAnyOrder("sourceSystem", "docNo", "lineNo",
                "opType", "docType", "bizDate", "warehouseCode", "warehouseName", "warehouseRegionCode",
                "destRegionCode", "deliveryMode", "itemCode", "categoryName", "productName", "material", "spec",
                "specAttrs", "millName", "weight", "weightMode", "quantity", "quantityUnit", "customerType",
                "customerIndustry", "updatedAt");
        assertThat(IngestFieldCatalog.plainFields(DAILY)).containsExactlyInAnyOrder("warehouseRegionCode",
                "warehouseCode", "warehouseName", "destRegionCode", "deliveryMode", "itemCode", "categoryName",
                "productName", "material", "spec", "specAttrs", "millName", "weightMode", "customerType",
                "customerIndustry", "netWeight", "outWeight", "returnWeight", "quantity", "netQuantity",
                "quantityUnit", "outQuantity", "returnQuantity", "bandDictVersion", "lineCount");
        assertThat(IngestFieldCatalog.plainFields(INVENTORY)).containsExactlyInAnyOrder("warehouseCode",
                "warehouseName", "warehouseRegionCode", "itemCode", "categoryName", "productName", "material",
                "spec", "specAttrs", "millName", "weight", "quantity", "quantityUnit", "stockType", "ageBand");
        assertThat(IngestFieldCatalog.specAttrKeys()).containsExactlyInAnyOrder("diameter", "thickness", "width",
                "length", "outerDiameter", "nominalSize", "wallThickness", "sideA", "sideB", "sectionModel",
                "unitWeightKg", "unitWeightBasis", "negTolerancePct");
        assertThat(IngestFieldCatalog.envelopeFields(LINE)).containsExactly("items");
        assertThat(IngestFieldCatalog.envelopeFields(DAILY)).containsExactly("sourceSystem", "bizDate",
                "summaryBatchNo", "seq", "isLast", "items");
        assertThat(IngestFieldCatalog.envelopeFields(INVENTORY)).containsExactly("sourceSystem", "snapshotDate",
                "snapshotBatchNo", "seq", "isLast", "items");
    }
}
