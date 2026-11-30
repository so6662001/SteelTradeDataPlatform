package com.sdp.enterprise.listing;

import com.sdp.common.params.ParamReader;
import com.sdp.common.params.PlatformParams;
import java.time.LocalDateTime;
import java.util.function.Supplier;

/**
 * 下一个数据池调整周期从什么时候开始。画像里去掉的经营大类到那时才失效（DN-129）。
 *
 * <p>数据池是 M3 的事；在它做出来以前，这里按参数“池变更频率”自己算：每自然月一次的是下个月 1 日零点，
 * 每季度一次的是下个季度第一天零点。数据池有了自己的周期日历以后，在应用里登记一个实现把这里换掉。
 */
public interface PoolCycleCalendar {

    /** now 之后最近的一个周期起始时刻。 */
    LocalDateTime nextCycleStart(LocalDateTime now);

    /** 按“池变更频率”算。应用里没有参数中心（给的是 null）时按每自然月一次；参数读不出来时异常原样抛出，不猜。 */
    static PoolCycleCalendar byFrequency(Supplier<ParamReader> params) {
        return now -> {
            ParamReader reader = params.get();
            boolean quarterly = reader != null && "QUARTERLY".equals(
                    reader.snapshot().choice(PlatformParams.DISCLOSURE_POOL_CHANGE_FREQUENCY));
            LocalDateTime firstOfMonth = now.toLocalDate().withDayOfMonth(1).atStartOfDay();
            if (!quarterly) {
                return firstOfMonth.plusMonths(1);
            }
            int monthsIntoQuarter = (now.getMonthValue() - 1) % 3;
            return firstOfMonth.plusMonths(3 - monthsIntoQuarter);
        };
    }
}
