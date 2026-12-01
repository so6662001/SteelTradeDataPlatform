package com.sdp.access.setting;

import com.sdp.access.AccessEnv;
import com.sdp.access.setting.persistence.biz.JdbcUploadGrainSwitchStore;
import com.sdp.common.error.BizException;
import java.time.LocalDate;

/**
 * 给开放接入网关和上传的任务的只读入口：按企业、环境、来源系统、业务日期取当时生效的粒度（US-D08 第 4 条：
 * 同一来源系统、同一业务日期只接受一种粒度，另一种拒收——拒收和返回 3004 由调用的一方做）。
 *
 * <p>只读粒度切换这一张表，不改任何东西，不留痕，不依赖登录态、审计、通知。企业、环境、来源系统由调用的一方
 * 从已经验过签的应用上取（{@code AccessCredential}），这里不再核对这个来源系统有没有应用：没有切换过的一律是行级。
 *
 * <p>一批数据里有很多个业务日期时用 {@link #timeline} 取一次，再在内存里按日期问，不要一个日期查一次库。
 * 这里不做缓存。提交和撤销都只动明天以后的业务日期（生效业务日期不早于明天，到了生效业务日期就不能撤销），
 * 所以调用的一方要缓存的话：对不晚于今天的业务日期，时间线缓存到当天结束都不会过时；晚于今天的业务日期不能用缓存的〔开发设计〕。
 */
public final class UploadGrainReader {

    private final JdbcUploadGrainSwitchStore switches;

    public UploadGrainReader(JdbcUploadGrainSwitchStore switches) {
        this.switches = switches;
    }

    /** 这个来源系统在这个业务日期用哪种粒度。 */
    public UploadGrain grainAt(long enterpriseId, AccessEnv env, String sourceSystem, LocalDate bizDate) {
        if (bizDate == null) {
            throw new BizException(UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        }
        return timeline(enterpriseId, env, sourceSystem).grainAt(bizDate);
    }

    /** 这个来源系统的粒度时间线。 */
    public UploadGrainTimeline timeline(long enterpriseId, AccessEnv env, String sourceSystem) {
        if (env == null || sourceSystem == null || sourceSystem.isBlank()) {
            throw new BizException(UploadSettingErrorCode.UPLOAD_SETTING_REQUEST_INVALID);
        }
        return new UploadGrainTimeline(switches.liveOfSource(enterpriseId, env, sourceSystem));
    }
}
