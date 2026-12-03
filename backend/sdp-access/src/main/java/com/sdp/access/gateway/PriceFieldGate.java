package com.sdp.access.gateway;

import com.sdp.access.price.IngestDataType;
import com.sdp.access.price.IngestFieldFilter;
import com.sdp.access.price.IngestRowFacts;
import com.sdp.access.price.PriceUploadReader;
import com.sdp.access.price.PriceUploadSetting;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 给开放接入网关的只读入口：写消息队列之前丢弃不该收的字段（T-M2-05；US-S03）。
 * 上传接口是 T-M2-06 的，这里先把入口做好。
 *
 * <p>做两件事（细则在 {@link IngestFieldFilter}）：清单以外的字段（客户名称、业务员、成本、毛利和任何没有定义的字段）
 * 直接丢弃，提示 FIELD_DROPPED；价格和金额字段只有企业开着价格上传、这一行确认是钢材而且在企业设定的范围里才留下，
 * 否则丢弃，提示 PRICE_DROPPED，销量照常。
 *
 * <p><b>先后</b>：上传链路里上传条件规则的过滤在前，字段丢弃在后——先按规则决定这一行收不收，
 * 再对收下的行丢弃字段。两步合在一起的入口是 {@link UploadIntakeGate}，上传接口应当用它；
 * 这个类单独用时，传进来的必须是规则过滤以后留下的行。
 *
 * <p>调用方拿返回的行去写消息队列和原始归档，不许再用传进来的行：被丢弃的内容不落盘，原始归档里也不保留。
 * 被丢弃的值不出现在返回的任何地方，也不打进日志。
 *
 * <p>放在这个包里，是因为网关对 sdp-access 只许用这个包（架构规则）；它收的、返回的都是这里自己的类型。
 * 反过来，这个包对 com.sdp.access.price 只许用只读的读取和丢弃字段的纯函数（另一条架构规则）：
 * 改设置、提交清除的服务和数据访问类到不了网关手里。
 * 只读一张表（价格上传设置表），一批读一次（按企业标识的主键点查）。企业由网关从已经验过签的应用上取，不取自请求。
 */
public class PriceFieldGate {

    /** 提示码，和开放接口批次结果里的一样。 */
    public static final String PRICE_DROPPED = IngestFieldFilter.PRICE_DROPPED;
    public static final String FIELD_DROPPED = IngestFieldFilter.FIELD_DROPPED;

    private final PriceUploadReader reader;

    public PriceFieldGate(PriceUploadReader reader) {
        this.reader = reader;
    }

    /** 上传接口收的三种数据。 */
    public enum DataType {
        /** 行级销售数据。 */
        SALES_LINE,
        /** 销售日汇总记录。 */
        SALES_DAILY_SUMMARY,
        /** 库存快照。没有价格字段。 */
        INVENTORY_SNAPSHOT
    }

    /**
     * 上传来的一行。
     *
     * @param fields       解析好的字段：名字到值
     * @param steel        这一行是不是钢材（按吨位统计）；品名还没有对上、不知道为 null（价格一律不收）
     * @param categoryCode 标准大类编码；没对上为 null
     * @param productCode  标准品名编码；没对上为 null
     * @param millCode     品牌编码；没对上为 null
     */
    public record Row(Map<String, Object> fields, Boolean steel, String categoryCode, String productCode,
                      String millCode) {

        /** 什么都还没有对上的一行：禁止字段照丢，价格一律不收。 */
        public static Row unresolved(Map<String, Object> fields) {
            return new Row(fields, null, null, null, null);
        }
    }

    /**
     * 一行上的一条提示。
     *
     * @param code    {@link #PRICE_DROPPED} 或 {@link #FIELD_DROPPED}
     * @param fields  被丢弃的字段的名字（只列写法规矩的，有上限）；不带值
     * @param dropped 一共丢弃了多少个字段
     */
    public record RowHint(String code, String message, List<String> fields, int dropped) {

        public RowHint {
            fields = List.copyOf(fields);
        }
    }

    /** 批次一级的提示汇总：有这条提示的行数。 */
    public record BatchHint(String code, int count, String message) {
    }

    /**
     * 丢弃字段以后的一批。
     *
     * @param priceEnabled     这家企业现在开没开价格上传
     * @param rows             丢弃以后的行，和传进来的一一对应、顺序不变。写消息队列、原始归档用它
     * @param rowHints         每一行的提示，和 rows 一一对应
     * @param hints            批次一级的汇总
     * @param priceKeptRows    带了价格字段而且收下了的行数
     * @param priceDroppedRows 带了价格字段但没有收的行数
     * @param fieldDroppedRows 有禁止字段或未定义字段被丢弃的行数
     */
    public record Outcome(boolean priceEnabled, List<Map<String, Object>> rows, List<List<RowHint>> rowHints,
                          List<BatchHint> hints, int priceKeptRows, int priceDroppedRows, int fieldDroppedRows) {
    }

    /**
     * 丢弃字段以后的报文最外层。
     *
     * @param fields 留下的字段；items 原样带着
     * @param hint   有字段被丢弃时的提示，没有为 null
     */
    public record Envelope(Map<String, Object> fields, RowHint hint) {
    }

    /**
     * 丢弃一批行里不该收的字段。传进来的必须是上传条件规则过滤以后留下的行。
     */
    public Outcome apply(long enterpriseId, DataType type, List<Row> rows) {
        if (type == null || rows == null) {
            throw new IllegalArgumentException("数据种类、行都要有");
        }
        PriceUploadSetting setting = reader.settingOf(enterpriseId);
        List<Map<String, Object>> fields = new ArrayList<>(rows.size());
        List<IngestRowFacts> facts = new ArrayList<>(rows.size());
        for (Row row : rows) {
            if (row == null || row.fields() == null) {
                throw new IllegalArgumentException("行不能是空的");
            }
            fields.add(row.fields());
            facts.add(new IngestRowFacts(row.steel(), row.categoryCode(), row.productCode(), row.millCode()));
        }
        IngestFieldFilter.Result result = IngestFieldFilter.filter(typeOf(type), setting, fields, facts);
        return new Outcome(setting.status().enabled(), result.rows(),
                result.rowHints().stream().map(hints -> hints.stream().map(PriceFieldGate::hintOf).toList()).toList(),
                result.hints().stream().map(hint -> new BatchHint(hint.code(), hint.count(), hint.message())).toList(),
                result.priceKeptRows(), result.priceDroppedRows(), result.fieldDroppedRows());
    }

    /** 丢弃报文最外层不该收的字段。不读库。 */
    public Envelope applyEnvelope(DataType type, Map<String, Object> envelope) {
        if (type == null) {
            throw new IllegalArgumentException("数据种类要有");
        }
        IngestFieldFilter.EnvelopeResult result = IngestFieldFilter.filterEnvelope(typeOf(type), envelope);
        return new Envelope(result.envelope(), result.hint() == null ? null : hintOf(result.hint()));
    }

    private static IngestDataType typeOf(DataType type) {
        return IngestDataType.valueOf(type.name());
    }

    private static RowHint hintOf(IngestFieldFilter.RowHint hint) {
        return new RowHint(hint.code(), hint.message(), hint.fields(), hint.dropped());
    }
}
