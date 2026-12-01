package com.sdp.access.setting;

import com.sdp.access.AccessApp;
import com.sdp.access.AccessEnv;
import com.sdp.access.AccessTime;
import com.sdp.access.persistence.biz.JdbcAccessAppStore;
import com.sdp.access.setting.persistence.biz.JdbcUploadGrainSwitchStore;
import com.sdp.common.error.BizException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;

/**
 * 给 ERP 的“上传设置查询”（开放接口 GET /openapi/v1/settings，US-D09 第 7 条）在模块里的那一半：
 * 按企业、环境、来源系统返回现在的上传粒度、粒度的生效业务日期、还没有生效的切换、价格上传的开关与范围。
 *
 * <p>这里不看登录态，也不依赖网关的类：企业、环境、来源系统由调用的一方（开放接入网关）从已经验过签的应用上取，
 * 不能取自请求里的参数。只读，不留痕。网关不直接用这个类，用 com.sdp.access.gateway.UploadSettingGatewayReader（第二步）。
 *
 * <p>返回里没有规格写法声明：声明在开放接口里读不读得到还没有定（需求文档 N-93，OQ-223），定了以前不放。
 *
 * <p>原型的返回里还有 reporting（截止时点、应报送日、是否不参加评定），标的是“v1.2 计划”，属于报送达标，这里没有。
 */
public class UploadSettingQueryService {

    private final JdbcAccessAppStore apps;
    private final JdbcUploadGrainSwitchStore switches;
    private final UploadSettingPriceLookup prices;
    private final Clock clock;

    public UploadSettingQueryService(JdbcAccessAppStore apps, JdbcUploadGrainSwitchStore switches,
            UploadSettingPriceLookup prices, Clock clock) {
        this.apps = apps;
        this.switches = switches;
        this.prices = prices;
        this.clock = clock;
    }

    /**
     * 已提交、还没有到生效业务日期的粒度切换。
     */
    public record PendingSwitch(UploadGrain toGrain, LocalDate effectiveDate) {
    }

    /**
     * 一个来源系统现在的上传设置。字段名照原型 downstream/api-docs.html 的“上传设置查询”。
     *
     * @param grain              今天的业务日期用的粒度
     * @param grainEffectiveFrom 现在的粒度的生效业务日期；没有切换过的是登记来源系统（创建应用）的那一天
     * @param pendingSwitch      没有为 null
     */
    public record Snapshot(String sourceSystem, UploadGrain grain, LocalDate grainEffectiveFrom,
                           PendingSwitch pendingSwitch, UploadSettingPrice priceUpload) {
    }

    /**
     * @throws BizException 这家企业在这个环境里没有这个来源系统（3940）；没有写明环境或来源系统（3949）
     */
    public Snapshot query(long enterpriseId, AccessEnv env, String sourceSystem) {
        return find(enterpriseId, env, sourceSystem)
                .orElseThrow(() -> new BizException(UploadSettingErrorCode.UPLOAD_SETTING_SOURCE_NOT_FOUND));
    }

    /**
     * 同 {@link #query}，这家企业在这个环境里没有这个来源系统时为空，不抛错。给开放接入网关的只读入口用：
     * 模块里的错误码不是对外的错误码，不能从开放接口漏出去。
     *
     * @throws BizException 没有写明环境或来源系统（3949）
     */
    public Optional<Snapshot> find(long enterpriseId, AccessEnv env, String sourceSystem) {
        if (env == null || sourceSystem == null || sourceSystem.isBlank()) {
            throw new BizException(UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        }
        Optional<AccessApp> found = apps.list(enterpriseId, env).stream()
                .filter(each -> each.sourceSystem().equals(sourceSystem)).findFirst();
        if (found.isEmpty()) {
            return Optional.empty();
        }
        AccessApp app = found.get();
        LocalDate today = AccessTime.now(clock).toLocalDate();
        UploadGrainTimeline timeline = new UploadGrainTimeline(
                switches.liveOfSource(enterpriseId, env, sourceSystem));
        LocalDate from = timeline.inEffectAt(today).map(UploadGrainSwitch::effectiveDate)
                .orElse(app.createdAt().toLocalDate());
        PendingSwitch pending = timeline.after(today).stream().findFirst()
                .map(each -> new PendingSwitch(each.toGrain(), each.effectiveDate())).orElse(null);
        UploadSettingPrice price = prices.priceOf(enterpriseId, env, sourceSystem);
        return Optional.of(new Snapshot(sourceSystem, timeline.grainAt(today), from, pending,
                price == null ? UploadSettingPrice.OFF : price));
    }
}
