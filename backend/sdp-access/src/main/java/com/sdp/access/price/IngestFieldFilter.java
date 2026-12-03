package com.sdp.access.price;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 写消息队列之前丢弃不该收的字段（US-S03；DN-50、DN-72、需求文档 13.7、DQ-27）。纯函数：不读库、不留痕、不打日志。
 *
 * <p>对每一行做两件事：
 * <ol>
 *   <li>字段最小化：{@link IngestFieldCatalog} 清单以外的字段（客户名称、业务员、成本、毛利，以及任何没有定义的字段）
 *       直接丢弃，这一行带一条 {@value #FIELD_DROPPED} 提示。清单里的字段，值只收文字、数字、真假；
 *       specAttrs 收一层的对象，里面只收认得的键。别的形状（数组、嵌套的对象）也丢弃；</li>
 *   <li>价格：价格组的字段只有“开关开着、这一行确认是钢材、在企业设定的范围里”才留下；否则整组丢弃，
 *       这一行带一条 {@value #PRICE_DROPPED} 提示，销量那些字段照常留下。原因按这个先后只报第一个：
 *       开关关闭 → 不知道是不是钢材 → 非钢材 → 超出范围。</li>
 * </ol>
 * 返回的行是新做的，里面只有留下的字段；传进来的行不动。被丢弃的值不出现在返回的任何地方——提示里只有字段的名字，
 * 而且只列写法规矩的名字（别人可以把值塞在字段名里）。调用方拿返回的行去写消息队列和原始归档，
 * 不许再用原来的行：这样被丢弃的内容在原始归档里也不会有（US-S03 第 2 条）。
 */
public final class IngestFieldFilter {

    /** 提示码：价格字段未接收。 */
    public static final String PRICE_DROPPED = "PRICE_DROPPED";

    /** 提示码：收到禁止字段或未定义字段，已丢弃不落盘。 */
    public static final String FIELD_DROPPED = "FIELD_DROPPED";

    /** 字段丢弃提示的文字（原型 api-docs.html 的提示码表）。 */
    public static final String FIELD_DROPPED_MESSAGE = "收到禁止字段或未定义字段，已丢弃不落盘";

    /** 一条提示里最多列多少个字段名。 */
    public static final int MAX_LISTED_FIELDS = 20;

    private static final Pattern PRINTABLE_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_.-]{0,63}");

    private IngestFieldFilter() {
    }

    /** 价格字段没有收的原因。 */
    public enum PriceDropReason {

        SWITCH_OFF("价格字段未接收（开关关闭）"),
        STEEL_UNKNOWN("价格字段未接收（品名尚未映射，无法确认是钢材）"),
        NON_STEEL("价格字段未接收（非钢材不接收价格和金额）"),
        OUT_OF_SCOPE("价格字段未接收（超出企业设定的上传范围）");

        private final String message;

        PriceDropReason(String message) {
            this.message = message;
        }

        public String message() {
            return message;
        }
    }

    /**
     * 一行上的一条提示。
     *
     * @param code    {@link #PRICE_DROPPED} 或 {@link #FIELD_DROPPED}
     * @param fields  被丢弃的字段的名字（只列写法规矩的，最多 {@value #MAX_LISTED_FIELDS} 个）；不带值
     * @param dropped 一共丢弃了多少个字段（包括没有列出名字的）
     */
    public record RowHint(String code, String message, List<String> fields, int dropped) {

        public RowHint {
            fields = List.copyOf(fields);
        }
    }

    /**
     * 批次一级的提示汇总。
     *
     * @param count 有这条提示的行数
     */
    public record BatchHint(String code, int count, String message) {
    }

    /**
     * 丢弃字段以后的一批。
     *
     * @param rows             丢弃以后的行，和传进来的一一对应、顺序不变
     * @param rowHints         每一行的提示，和 rows 一一对应；没有提示的是空清单
     * @param hints            批次一级的汇总：价格的按原因各一条，字段的一条
     * @param priceKeptRows    带了价格字段而且收下了的行数
     * @param priceDroppedRows 带了价格字段但没有收的行数
     * @param fieldDroppedRows 有禁止字段或未定义字段被丢弃的行数
     */
    public record Result(List<Map<String, Object>> rows, List<List<RowHint>> rowHints, List<BatchHint> hints,
                         int priceKeptRows, int priceDroppedRows, int fieldDroppedRows) {

        public Result {
            rows = Collections.unmodifiableList(rows);
            rowHints = Collections.unmodifiableList(rowHints);
            hints = List.copyOf(hints);
        }
    }

    /**
     * 丢弃字段以后的报文最外层。
     *
     * @param envelope 留下的字段；items 原样带着（行另外用 {@link #filter} 处理）
     * @param hint     有字段被丢弃时的提示，没有为 null
     */
    public record EnvelopeResult(Map<String, Object> envelope, RowHint hint) {
    }

    /**
     * 丢弃一批行里不该收的字段。
     *
     * @param setting 这家企业现在的价格上传设置
     * @param rows    解析好的行：字段名到值
     * @param facts   每一行对上标准值以后的几件事，和 rows 一一对应；整个给 null 是都不知道
     */
    public static Result filter(IngestDataType type, PriceUploadSetting setting, List<Map<String, Object>> rows,
            List<IngestRowFacts> facts) {
        if (type == null || setting == null || rows == null) {
            throw new IllegalArgumentException("数据种类、设置、行都要有");
        }
        if (facts != null && facts.size() != rows.size()) {
            throw new IllegalArgumentException("行和它们对上的标准值要一一对应");
        }
        Set<String> plain = IngestFieldCatalog.plainFields(type);
        Set<String> price = IngestFieldCatalog.priceFields(type);
        List<Map<String, Object>> cleaned = new ArrayList<>(rows.size());
        List<List<RowHint>> rowHints = new ArrayList<>(rows.size());
        Map<PriceDropReason, Integer> reasons = new EnumMap<>(PriceDropReason.class);
        int priceKept = 0;
        int priceDropped = 0;
        int fieldDropped = 0;
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> row = rows.get(i);
            if (row == null) {
                throw new IllegalArgumentException("行不能是空的");
            }
            IngestRowFacts fact = facts == null || facts.get(i) == null ? IngestRowFacts.UNKNOWN : facts.get(i);
            PriceDropReason reason = reasonOf(setting, fact, row.get(IngestFieldCatalog.WAREHOUSE_CODE));
            Map<String, Object> kept = new LinkedHashMap<>();
            Dropped fields = new Dropped();
            Dropped prices = new Dropped();
            boolean carriesPrice = false;
            for (Map.Entry<String, Object> entry : row.entrySet()) {
                String name = entry.getKey();
                Object value = entry.getValue();
                if (name != null && price.contains(name)) {
                    if (value == null) {
                        // 没有给值，等于没有带这个字段
                        continue;
                    }
                    if (!scalar(value)) {
                        fields.add(name);
                    } else if (reason == null) {
                        carriesPrice = true;
                        kept.put(name, value);
                    } else {
                        carriesPrice = true;
                        prices.add(name);
                    }
                } else if (name != null && plain.contains(name)) {
                    if (IngestFieldCatalog.SPEC_ATTRS.equals(name)) {
                        keepSpecAttrs(kept, value, fields);
                    } else if (value == null || scalar(value)) {
                        kept.put(name, value);
                    } else {
                        fields.add(name);
                    }
                } else {
                    fields.add(name);
                }
            }
            List<RowHint> hints = new ArrayList<>(2);
            if (prices.count > 0) {
                priceDropped++;
                reasons.merge(reason, 1, Integer::sum);
                hints.add(new RowHint(PRICE_DROPPED, reason.message(), prices.names, prices.count));
            } else if (carriesPrice) {
                priceKept++;
            }
            if (fields.count > 0) {
                fieldDropped++;
                hints.add(new RowHint(FIELD_DROPPED, FIELD_DROPPED_MESSAGE, fields.names, fields.count));
            }
            cleaned.add(Collections.unmodifiableMap(kept));
            rowHints.add(List.copyOf(hints));
        }
        List<BatchHint> batch = new ArrayList<>();
        reasons.forEach((reason, count) -> batch.add(new BatchHint(PRICE_DROPPED, count, reason.message())));
        if (fieldDropped > 0) {
            batch.add(new BatchHint(FIELD_DROPPED, fieldDropped, FIELD_DROPPED_MESSAGE));
        }
        return new Result(cleaned, rowHints, batch, priceKept, priceDropped, fieldDropped);
    }

    /**
     * 丢弃报文最外层不该收的字段。items 原样带着，不看里面。
     */
    public static EnvelopeResult filterEnvelope(IngestDataType type, Map<String, Object> envelope) {
        if (type == null || envelope == null) {
            throw new IllegalArgumentException("数据种类、报文都要有");
        }
        Set<String> allowed = IngestFieldCatalog.envelopeFields(type);
        Map<String, Object> kept = new LinkedHashMap<>();
        Dropped fields = new Dropped();
        for (Map.Entry<String, Object> entry : envelope.entrySet()) {
            String name = entry.getKey();
            Object value = entry.getValue();
            if (name == null || !allowed.contains(name)) {
                fields.add(name);
            } else if (IngestFieldCatalog.ITEMS.equals(name) || value == null || scalar(value)) {
                kept.put(name, value);
            } else {
                fields.add(name);
            }
        }
        return new EnvelopeResult(Collections.unmodifiableMap(kept), fields.count == 0 ? null
                : new RowHint(FIELD_DROPPED, FIELD_DROPPED_MESSAGE, fields.names, fields.count));
    }

    /** 这一行的价格为什么不收；收的话为 null。 */
    private static PriceDropReason reasonOf(PriceUploadSetting setting, IngestRowFacts fact, Object warehouseCode) {
        if (!setting.status().enabled()) {
            return PriceDropReason.SWITCH_OFF;
        }
        if (fact.steel() == null) {
            return PriceDropReason.STEEL_UNKNOWN;
        }
        if (!fact.steel()) {
            return PriceDropReason.NON_STEEL;
        }
        String warehouse = warehouseCode instanceof String text ? text.strip() : null;
        if (!setting.scope().covers(fact.categoryCode(), fact.productCode(), fact.millCode(), warehouse)) {
            return PriceDropReason.OUT_OF_SCOPE;
        }
        return null;
    }

    private static void keepSpecAttrs(Map<String, Object> kept, Object value, Dropped fields) {
        if (value == null) {
            kept.put(IngestFieldCatalog.SPEC_ATTRS, null);
            return;
        }
        if (!(value instanceof Map<?, ?> attrs)) {
            fields.add(IngestFieldCatalog.SPEC_ATTRS);
            return;
        }
        Set<String> keys = IngestFieldCatalog.specAttrKeys();
        Map<String, Object> keptAttrs = new LinkedHashMap<>();
        for (Map.Entry<?, ?> attr : attrs.entrySet()) {
            Object key = attr.getKey();
            Object attrValue = attr.getValue();
            if (key instanceof String name && keys.contains(name) && (attrValue == null || scalar(attrValue))) {
                keptAttrs.put(name, attrValue);
            } else {
                fields.add(IngestFieldCatalog.SPEC_ATTRS + "." + key);
            }
        }
        kept.put(IngestFieldCatalog.SPEC_ATTRS, Collections.unmodifiableMap(keptAttrs));
    }

    private static boolean scalar(Object value) {
        return value instanceof String || value instanceof Number || value instanceof Boolean;
    }

    /** 一行里被丢弃的字段：个数，和能列出来的名字。 */
    private static final class Dropped {

        private final List<String> names = new ArrayList<>();
        private int count;

        void add(String name) {
            count++;
            if (name != null && names.size() < MAX_LISTED_FIELDS && PRINTABLE_NAME.matcher(name).matches()
                    && !names.contains(name)) {
                names.add(name);
            }
        }
    }
}
