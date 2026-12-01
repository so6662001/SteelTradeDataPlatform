package com.sdp.access.gateway;

import com.sdp.access.AccessEnv;
import com.sdp.access.setting.UploadSettingPrice;
import com.sdp.access.setting.UploadSettingQueryService;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 给开放接入网关的只读入口：一个来源系统现在的上传设置（开放接口 GET /openapi/v1/settings，T-M2-03）。
 *
 * <p>放在这个包里，是因为网关对 sdp-access 只许用这个包（架构规则）；它返回的都是这里自己的类型，
 * 网关不用碰 com.sdp.access.setting 里的类。反过来，这个包对 com.sdp.access.setting 也只许用只读的查询
 * （另一条架构规则）：提交、撤销切换、改规格写法声明的服务到不了网关手里。
 *
 * <p>只读两张表：接入应用（找这个来源系统）、粒度切换。不留痕，不依赖审计、通知。
 * 企业、环境、来源系统由网关从已经验过签的应用上取，不取自请求。
 *
 * <p>返回里没有规格写法声明（需求文档 N-93 待确认，OQ-223）；价格上传的部分在 T-M2-05 做出来以前一律是“没有开启”。
 */
public class UploadSettingGatewayReader {

    private final UploadSettingQueryService queries;

    public UploadSettingGatewayReader(UploadSettingQueryService queries) {
        this.queries = queries;
    }

    /**
     * 已提交、还没有到生效业务日期的粒度切换。
     *
     * @param toGrain 目标粒度：LINE 行级，DAILY_SUMMARY 日汇总
     */
    public record PendingSwitch(String toGrain, LocalDate effectiveDate) {
    }

    /** 价格上传范围：大类、品名、品牌（生产厂家）、仓库。 */
    public record PriceScope(List<String> categories, List<String> products, List<String> mills,
                             List<String> warehouses) {
    }

    /** 价格口径默认值：是否含税、价格条件、计重方式。 */
    public record PriceDefaults(boolean taxIncluded, String priceTerm, String weightMode) {
    }

    /**
     * 价格上传。
     *
     * @param scope    没开时为 null
     * @param defaults 没开时为 null
     */
    public record PriceUpload(boolean enabled, PriceScope scope, PriceDefaults defaults) {
    }

    /**
     * 一个来源系统现在的上传设置，字段照原型 downstream/api-docs.html 的“上传设置查询”。
     *
     * @param grain              今天的业务日期用的粒度：LINE 行级，DAILY_SUMMARY 日汇总
     * @param grainEffectiveFrom 现在的粒度的生效业务日期
     * @param pendingSwitch      没有为 null
     */
    public record Setting(String sourceSystem, String grain, LocalDate grainEffectiveFrom,
                          PendingSwitch pendingSwitch, PriceUpload priceUpload) {
    }

    /**
     * @return 这家企业在这个环境里没有这个来源系统时为空（验签以后应用被删掉才会这样）
     */
    public Optional<Setting> find(long enterpriseId, AccessEnv env, String sourceSystem) {
        return queries.find(enterpriseId, env, sourceSystem).map(UploadSettingGatewayReader::settingOf);
    }

    private static Setting settingOf(UploadSettingQueryService.Snapshot snapshot) {
        UploadSettingQueryService.PendingSwitch pending = snapshot.pendingSwitch();
        return new Setting(snapshot.sourceSystem(), snapshot.grain().name(), snapshot.grainEffectiveFrom(),
                pending == null ? null : new PendingSwitch(pending.toGrain().name(), pending.effectiveDate()),
                priceOf(snapshot.priceUpload()));
    }

    private static PriceUpload priceOf(UploadSettingPrice price) {
        UploadSettingPrice.Scope scope = price.scope();
        UploadSettingPrice.Defaults defaults = price.defaults();
        return new PriceUpload(price.enabled(),
                scope == null ? null
                        : new PriceScope(scope.categories(), scope.products(), scope.mills(), scope.warehouses()),
                defaults == null ? null
                        : new PriceDefaults(defaults.taxIncluded(), defaults.priceTerm(), defaults.weightMode()));
    }
}
