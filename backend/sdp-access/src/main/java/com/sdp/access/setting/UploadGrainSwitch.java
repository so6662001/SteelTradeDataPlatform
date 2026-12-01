package com.sdp.access.setting;

import com.sdp.access.AccessEnv;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 一家企业在一个环境里的一个来源系统的一次粒度切换（表 upload_grain_switch 的一行）。
 *
 * @param switchId        内部标识
 * @param effectiveDate   生效业务日期：从这一天的业务日期起用 toGrain
 * @param submittedByName 提交人当时的姓名；账号上没有登记姓名时为 null
 * @param cancelledBy     撤销人；只有已取消有
 * @param activatedAt     系统把它标成已生效的时间；只有已生效有。粒度从哪天起用看 effectiveDate，不看它
 */
public record UploadGrainSwitch(long switchId, long enterpriseId, AccessEnv env, String sourceSystem,
                                UploadGrain fromGrain, UploadGrain toGrain, LocalDate effectiveDate,
                                UploadGrainSwitchStatus status, long submittedBy, String submittedByName,
                                LocalDateTime submittedAt, Long cancelledBy, String cancelledByName,
                                LocalDateTime cancelledAt, LocalDateTime activatedAt, LocalDateTime updatedAt) {

    /** 这次切换算不算数：取消了的不算，别的（待生效、已生效）都按生效业务日期起作用。 */
    public boolean live() {
        return status != UploadGrainSwitchStatus.CANCELLED;
    }

    /** 今天还能不能撤销：待生效，而且还没有到生效业务日期。 */
    public boolean cancellable(LocalDate today) {
        return status == UploadGrainSwitchStatus.PENDING && effectiveDate.isAfter(today);
    }
}
