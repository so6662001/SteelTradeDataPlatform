package com.sdp.access.gateway;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 给开放接入网关的只读入口：上传来的一批数据在写消息队列之前要过的两步，按固定的先后合在一起
 * （T-M2-04 的规则过滤、T-M2-05 的字段丢弃）。上传接口是 T-M2-06 的，这里先把入口做好，它应当用这一个。
 *
 * <ol>
 *   <li><b>先</b>按收到数据那一刻执行的上传条件规则过滤（{@link UploadRuleGatewayReader#filter}）：
 *       决定每一行收不收。被过滤的行到此为止，只计数；</li>
 *   <li><b>再</b>对收下的行丢弃不该收的字段（{@link PriceFieldGate#apply}）：禁止字段、未定义字段，
 *       以及没有开、不是钢材、超出范围的价格和金额字段。</li>
 * </ol>
 * 这个先后是定死的，不能反过来：被规则过滤的行不进字段丢弃，所以它们的内容不会出现在返回的行里，
 * 也不计进 PRICE_DROPPED、FIELD_DROPPED 的条数、不产生逐行提示（US-S02 第 1 条：被过滤的行只计数，不返回内容）。
 * 规则判定用的是这一行对上的标准值和原始的吨位、数量，不看价格字段，所以先过滤不会因为后面丢了价格而判错。
 *
 * <p>调用方拿 {@link Outcome#rows()} 去写消息队列和原始归档，不许再用传进来的行。
 * 一批读两次库：规则版本表一次、价格上传设置表一次，都是点查。不留痕，不打日志。
 */
public class UploadIntakeGate {

    private final UploadRuleGatewayReader rules;
    private final PriceFieldGate fields;

    public UploadIntakeGate(UploadRuleGatewayReader rules, PriceFieldGate fields) {
        this.rules = rules;
        this.fields = fields;
    }

    /**
     * 上传来的一行。
     *
     * @param fields 解析好的字段：名字到值
     * @param facts  这一行对上标准值以后，判定要看的内容（规则过滤和价格范围用的是同一套编码）。
     *               是不是钢材看其中的计量类型：TONNAGE 是钢材，QUANTITY 是非钢材，null 是不知道（价格一律不收）
     */
    public record Row(Map<String, Object> fields, UploadRuleGatewayReader.Row facts) {
    }

    /**
     * 过完两步以后的一批。
     *
     * @param received         传进来多少行
     * @param filtered         被上传条件规则过滤的行数。这些行不在 rows 里，也不计进下面任何一个数
     * @param undetermined     留下的行里，有几行是有规则条件判断不了的
     * @param ruleVersionNo    用的是规则的哪个版本；这家企业那一刻没有规则为 null
     * @param priceEnabled     这家企业现在开没开价格上传
     * @param sourceIndexes    留下的每一行是传进来的第几行（从 0 起），和 rows 一一对应
     * @param rows             留下而且丢弃了字段以后的行。写消息队列、原始归档用它
     * @param rowHints         留下的每一行的提示，和 rows 一一对应
     * @param hints            批次一级的提示汇总，只算留下的行
     * @param priceKeptRows    留下的行里，带了价格字段而且收下了的行数
     * @param priceDroppedRows 留下的行里，带了价格字段但没有收的行数
     * @param fieldDroppedRows 留下的行里，有禁止字段或未定义字段被丢弃的行数
     */
    public record Outcome(int received, int filtered, int undetermined, Integer ruleVersionNo, boolean priceEnabled,
                          List<Integer> sourceIndexes, List<Map<String, Object>> rows,
                          List<List<PriceFieldGate.RowHint>> rowHints, List<PriceFieldGate.BatchHint> hints,
                          int priceKeptRows, int priceDroppedRows, int fieldDroppedRows) {

        public Outcome {
            sourceIndexes = List.copyOf(sourceIndexes);
        }
    }

    /**
     * @param receivedAt 平台收到这批数据的时间（东八区）：规则按这一刻执行的版本算
     * @param rows       解析好、对上了标准值的行
     */
    public Outcome apply(long enterpriseId, PriceFieldGate.DataType type, LocalDateTime receivedAt, List<Row> rows) {
        if (type == null || rows == null) {
            throw new IllegalArgumentException("数据种类、行都要有");
        }
        List<Indexed> indexed = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            if (row == null || row.fields() == null || row.facts() == null) {
                throw new IllegalArgumentException("行、行的字段、行对上的标准值都要有");
            }
            indexed.add(new Indexed(i, row));
        }
        // 第一步：规则过滤。决定这一行收不收
        UploadRuleGatewayReader.Filtered<Indexed> kept = rules.filter(enterpriseId, ruleDataType(type),
                type == PriceFieldGate.DataType.SALES_DAILY_SUMMARY, receivedAt, indexed, each -> each.row().facts());
        // 第二步：只对收下的行丢弃字段
        List<Integer> indexes = new ArrayList<>(kept.kept().size());
        List<PriceFieldGate.Row> priceRows = new ArrayList<>(kept.kept().size());
        for (Indexed each : kept.kept()) {
            UploadRuleGatewayReader.Row facts = each.row().facts();
            indexes.add(each.index());
            priceRows.add(new PriceFieldGate.Row(each.row().fields(), steelOf(facts.measureType()),
                    facts.categoryCode(), facts.productCode(), facts.millCode()));
        }
        PriceFieldGate.Outcome dropped = fields.apply(enterpriseId, type, priceRows);
        return new Outcome(rows.size(), kept.filtered(), kept.undetermined(), kept.versionNo(),
                dropped.priceEnabled(), indexes, dropped.rows(), dropped.rowHints(), dropped.hints(),
                dropped.priceKeptRows(), dropped.priceDroppedRows(), dropped.fieldDroppedRows());
    }

    private static String ruleDataType(PriceFieldGate.DataType type) {
        return type == PriceFieldGate.DataType.INVENTORY_SNAPSHOT ? UploadRuleGatewayReader.INVENTORY
                : UploadRuleGatewayReader.SALES;
    }

    /** 计量类型是按吨位的才是钢材；不知道的就是不知道。 */
    private static Boolean steelOf(String measureType) {
        if ("TONNAGE".equals(measureType)) {
            return Boolean.TRUE;
        }
        if ("QUANTITY".equals(measureType)) {
            return Boolean.FALSE;
        }
        return null;
    }

    private record Indexed(int index, Row row) {
    }
}
