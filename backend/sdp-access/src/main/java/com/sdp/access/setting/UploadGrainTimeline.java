package com.sdp.access.setting;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 一个来源系统的粒度时间线：哪个业务日期用哪种粒度。读出来以后在内存里问，一批数据里有很多个业务日期时不用一个一个查库。
 *
 * <p>规则（SM-10、DN-82、DN-84）：一次切换从它的生效业务日期起起作用，取消了的不算。某个业务日期用的粒度，
 * 是生效业务日期不晚于这一天的最后一次切换的目标粒度；一次都没有就是行级。<b>只看日期，不看状态是待生效还是已生效</b>：
 * 到了生效业务日期而系统还没来得及把它标成已生效的，也已经在起作用。所以补传生效日之前的业务日期仍然按原粒度，
 * 生效日当天和之后的业务日期只认新粒度。
 */
public final class UploadGrainTimeline {

    private static final Comparator<UploadGrainSwitch> BY_EFFECT = Comparator
            .comparing(UploadGrainSwitch::effectiveDate).thenComparingLong(UploadGrainSwitch::switchId);

    private final List<UploadGrainSwitch> switches;

    /**
     * @param switches 同一个来源系统的切换，顺序不限；取消了的会被丢掉
     */
    public UploadGrainTimeline(List<UploadGrainSwitch> switches) {
        this.switches = switches.stream().filter(UploadGrainSwitch::live).sorted(BY_EFFECT).toList();
    }

    /** 这个业务日期用哪种粒度。 */
    public UploadGrain grainAt(LocalDate bizDate) {
        return inEffectAt(bizDate).map(UploadGrainSwitch::toGrain).orElse(UploadGrain.INITIAL);
    }

    /** 这个业务日期正在起作用的那次切换；这一天以前一次都没有切换过时为空。 */
    public Optional<UploadGrainSwitch> inEffectAt(LocalDate bizDate) {
        UploadGrainSwitch hit = null;
        for (UploadGrainSwitch each : switches) {
            if (each.effectiveDate().isAfter(bizDate)) {
                break;
            }
            hit = each;
        }
        return Optional.ofNullable(hit);
    }

    /** 生效业务日期在这一天之后的切换（也就是真的还没有起作用的），早的在前。 */
    public List<UploadGrainSwitch> after(LocalDate bizDate) {
        return switches.stream().filter(each -> each.effectiveDate().isAfter(bizDate)).toList();
    }

    /** 还标着待生效的那一条（一个来源系统同时最多一条）；没有为空。到了生效业务日期、系统还没标成已生效的也在这里。 */
    public Optional<UploadGrainSwitch> pending() {
        return switches.stream().filter(each -> each.status() == UploadGrainSwitchStatus.PENDING).findFirst();
    }
}
