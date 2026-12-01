package com.sdp.access.gateway;

import com.sdp.access.rule.UploadRuleCondition;
import com.sdp.access.rule.UploadRuleDataType;
import com.sdp.access.rule.UploadRuleDim;
import com.sdp.access.rule.UploadRuleMode;
import com.sdp.access.rule.UploadRuleQueryService;
import com.sdp.access.rule.UploadRuleRow;
import com.sdp.access.rule.UploadRuleVersion;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * 给开放接入网关的只读入口：上传条件规则（T-M2-04）。两件事：
 * <ul>
 *   <li>ERP 拉当前生效的规则（开放接口 GET /openapi/v1/rules/effective，US-S02 的源头过滤）：{@link #effective}；</li>
 *   <li>上传接口在写消息队列之前按收到数据那一刻执行的规则过滤一遍（接入服务的二次过滤）：{@link #filter}。
 *       上传接口是 T-M2-06 的，这里先把入口做好。</li>
 * </ul>
 *
 * <p>放在这个包里，是因为网关对 sdp-access 只许用这个包（架构规则）；它收的、返回的都是这里自己的类型，
 * 网关不用碰 com.sdp.access.rule 里的类。反过来，这个包对 com.sdp.access.rule 也只许用只读的查询和几个值类型
 * （另一条架构规则）：改草稿、保存、取消、回滚的服务，到期生效的任务，数据访问类到不了网关手里。
 *
 * <p>只读一张表（规则版本表），一次调用读一次。不留痕，不依赖审计、通知。企业由网关从已经验过签的应用上取，不取自请求。
 * 被过滤掉的行只在返回里以条数出现：调用方不许把它们写进消息队列、归档、日志（US-S02 第 1 条：不落盘只计数）。
 */
public class UploadRuleGatewayReader {

    /** 数据类型的两个写法，和开放接口的 dataType 参数一样。 */
    public static final String SALES = "SALES";
    public static final String INVENTORY = "INVENTORY";

    private final UploadRuleQueryService queries;

    public UploadRuleGatewayReader(UploadRuleQueryService queries) {
        this.queries = queries;
    }

    /**
     * 规则里的一个条件，写法照原型 downstream/api-docs.html 的“生效规则拉取”。
     *
     * @param dim     维度在开放接口里的写法，例如 category、warehouse、bizDate、lineWeight
     * @param op      运算：IN、GTE、GT、LT、BETWEEN
     * @param values  取值，都是字符串：字典编码、ERP 的仓库编码、日期（yyyy-MM-dd）、十进制数字
     * @param labels  取值的名称，和 values 一一对应；没有名称的为空
     * @param erpOnly 这个条件是不是只能在 ERP 端执行（平台入口没法再过滤一次）
     */
    public record Condition(String dim, String op, List<String> values, List<String> labels, boolean erpOnly) {

        public Condition {
            values = List.copyOf(values);
            labels = List.copyOf(labels);
        }
    }

    /**
     * 某一刻执行的规则。
     *
     * @param versionNo     版本号；这家企业到那一刻还没有生效过任何版本时为 null（全量上传）
     * @param effectiveFrom 这个版本的生效时间（东八区）；没有版本时为 null
     * @param include       白名单条件：只上传符合全部条件的数据
     * @param exclude       黑名单条件：命中任何一个就不上传。排除优先
     */
    public record EffectiveRule(String dataType, Integer versionNo, LocalDateTime effectiveFrom,
                                List<Condition> include, List<Condition> exclude) {

        public EffectiveRule {
            include = List.copyOf(include);
            exclude = List.copyOf(exclude);
        }
    }

    /**
     * 上传来的一行里，判定上传条件要看的那些内容。由上传接口在解析、对上标准值以后填；对不上、没有传的填 null。
     * 编码都用字典下发给 ERP 的那一套（规则里存的也是它们）。
     *
     * @param bizDate             业务日期
     * @param categoryCode        标准大类编码
     * @param productCode         标准品名编码
     * @param materialCode        标准牌号
     * @param millCode            品牌编码
     * @param warehouseCode       ERP 的仓库编码
     * @param warehouseRegionCode 仓库所在地的 6 位行政区划代码
     * @param destRegionCode      流向地的 6 位行政区划代码
     * @param customerType        客户类型，上传报文里的写法（终端、贸易商）
     * @param measureType         计量类型：TONNAGE 按吨位（钢材）、QUANTITY 按数量（非钢材）
     * @param template            品名的统计维度模板编码（CONSTRUCTION、PLATE、PIPE、SECTION、OTHER）
     * @param secondDim           型材品名配置的第二维度（KG_BAND、NEG_BAND）
     * @param weight              这一行的吨位；日汇总记录是汇总后的，不是单笔的
     * @param quantity            这一行的数量
     * @param specValues          规格的原始值，键是上传报文里 specAttrs 的字段名（diameter、thickness、width、wallThickness、
     *                            negTolerancePct、unitWeightKg），只放读得出来的；别的键不看
     */
    public record Row(LocalDate bizDate, String categoryCode, String productCode, String materialCode,
                      String millCode, String warehouseCode, String warehouseRegionCode, String destRegionCode,
                      String customerType, String measureType, String template, String secondDim, BigDecimal weight,
                      BigDecimal quantity, Map<String, BigDecimal> specValues) {

        public Row {
            specValues = specValues == null ? Map.of() : Map.copyOf(specValues);
        }

        UploadRuleRow toRuleRow() {
            Map<UploadRuleDim, BigDecimal> specs = new EnumMap<>(UploadRuleDim.class);
            specValues.forEach((name, value) -> UploadRuleDim.ofApiName(name)
                    .filter(dim -> dim.template() != null).ifPresent(dim -> specs.put(dim, value)));
            return new UploadRuleRow(bizDate, categoryCode, productCode, materialCode, millCode, warehouseCode,
                    warehouseRegionCode, destRegionCode, customerType, measureType, template, secondDim, weight,
                    quantity, specs);
        }
    }

    /**
     * 过滤一批数据的结果。
     *
     * @param kept         留下的（顺序不变）
     * @param filtered     被规则过滤的条数。被过滤的数据不许再往消息队列、归档、日志里放，只把这个数记进批次结果
     * @param undetermined 留下的里面，有几条是有条件判断不了的（要看的内容没对上标准值）
     * @param versionNo    用的是哪个版本；这家企业那一刻没有规则为 null
     */
    public record Filtered<T>(List<T> kept, int filtered, int undetermined, Integer versionNo) {

        public Filtered {
            kept = List.copyOf(kept);
        }
    }

    /** dataType 是不是认得的写法。 */
    public static boolean knownDataType(String dataType) {
        return SALES.equals(dataType) || INVENTORY.equals(dataType);
    }

    /**
     * 某一刻执行的规则。
     *
     * @param dataType     {@link #SALES} 或 {@link #INVENTORY}
     * @param dailySummary 调用的来源系统是不是按日汇总上传销售数据；只影响 erpOnly，不影响条件本身
     * @param at           哪一刻（东八区）；null 是现在。给将来的时刻时，已保存、到那时会生效的版本也算
     *                     （企业在那以前取消它或者又保存了别的版本，结果会变）
     */
    public EffectiveRule effective(long enterpriseId, String dataType, boolean dailySummary, LocalDateTime at) {
        UploadRuleDataType type = typeOf(dataType);
        Optional<UploadRuleVersion> version = queries.effectiveAt(enterpriseId, type, at);
        if (version.isEmpty()) {
            return new EffectiveRule(type.name(), null, null, List.of(), List.of());
        }
        boolean summarized = dailySummary && type == UploadRuleDataType.SALES;
        List<UploadRuleCondition> conditions = version.get().conditions();
        return new EffectiveRule(type.name(), version.get().versionNo(), version.get().effectiveAt(),
                conditionsOf(conditions, UploadRuleMode.INCLUDE, summarized),
                conditionsOf(conditions, UploadRuleMode.EXCLUDE, summarized));
    }

    /**
     * 在写消息队列之前，拿收到这批数据时执行的规则过滤一遍。一批只读一次库。
     *
     * @param dataType     {@link #SALES} 或 {@link #INVENTORY}
     * @param dailySummary 这一批是不是销售日汇总记录；行级销售、库存快照是 false
     * @param receivedAt   平台收到这批数据的时间（东八区）
     * @param items        解析好的行
     * @param rowOf        从一行里取出判定要看的内容
     */
    public <T> Filtered<T> filter(long enterpriseId, String dataType, boolean dailySummary, LocalDateTime receivedAt,
            List<T> items, Function<T, Row> rowOf) {
        if (rowOf == null) {
            throw new IllegalArgumentException("没有写明取行内容的办法");
        }
        UploadRuleQueryService.Filtered<T> result = queries.filter(enterpriseId, typeOf(dataType), dailySummary,
                receivedAt, items, item -> rowOf.apply(item).toRuleRow());
        return new Filtered<>(result.kept(), result.filtered(), result.undetermined(), result.versionNo());
    }

    private static UploadRuleDataType typeOf(String dataType) {
        if (!knownDataType(dataType)) {
            throw new IllegalArgumentException("数据类型只能是 " + SALES + " 或 " + INVENTORY);
        }
        return UploadRuleDataType.valueOf(dataType);
    }

    private static List<Condition> conditionsOf(List<UploadRuleCondition> conditions, UploadRuleMode mode,
            boolean summarized) {
        return conditions.stream().filter(each -> each.mode() == mode)
                .map(each -> new Condition(each.dim().apiName(), each.op().name(), each.values(), each.labels(),
                        summarized && each.dim().erpOnlyInDailySummary()))
                .toList();
    }
}
