package com.sdp.params.disclosure;

import com.sdp.common.error.BizException;
import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.params.ParamClock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 分品类披露粒度的历史版本，和“某个时刻生效的是哪一版”。读的是 disclosure_granularity_version。
 *
 * <p>版本号 0 是起步值，没有生效时间，任何时刻都算在它之后；以后的版本按实际生效的时间排。
 * 版本表里没有 0 版的大类（建大类的时候没有给它起步值），0 版是最粗的那一组
 * （{@link com.sdp.common.params.disclosure.DisclosureGranularity#FALLBACK}）。
 */
public final class DisclosureGranularityHistory {

    private static final Logger log = LoggerFactory.getLogger(DisclosureGranularityHistory.class);

    private final DisclosureGranularityStore store;
    private final ParamClock clock;

    public DisclosureGranularityHistory(DisclosureGranularityStore store, ParamClock clock) {
        this.store = store;
        this.clock = clock;
    }

    /** 一个大类生效过的全部版本，新的在前，最后一条是 0 版。 */
    public List<CategoryDisclosureGranularity> versions(String categoryCode) {
        List<CategoryDisclosureGranularity> versions = new ArrayList<>(guarded(() -> store.versions(categoryCode)));
        boolean hasInitial = !versions.isEmpty() && versions.get(versions.size() - 1).initial();
        if (!hasInitial) {
            versions.add(guarded(() -> store.version(categoryCode, 0))
                    .orElseGet(() -> CategoryDisclosureGranularity.fallback(categoryCode)));
        }
        return versions;
    }

    /**
     * 这个时刻生效的是哪一版：实际生效时间不晚于它的版本里最新的那个；那个时刻还没有生效过任何变更的，是 0 版。
     *
     * @param time 东八区的时刻，不能晚于现在
     * @throws BizException 时刻晚于现在（2823）
     */
    public CategoryDisclosureGranularity at(String categoryCode, LocalDateTime time) {
        if (time.isAfter(clock.now())) {
            throw new BizException(DisclosureParamErrorCode.TIME_IN_FUTURE);
        }
        List<CategoryDisclosureGranularity> versions = versions(categoryCode);
        for (CategoryDisclosureGranularity version : versions) {
            if (version.effectiveFrom() == null || !version.effectiveFrom().isAfter(time)) {
                return version;
            }
        }
        return versions.get(versions.size() - 1);
    }

    /** 读库出错（不是业务上的拒绝）一律按读不到处理：5820。 */
    static <T> T guarded(Supplier<T> read) {
        try {
            return read.get();
        } catch (BizException e) {
            throw e;
        } catch (RuntimeException e) {
            log.error("读分品类披露粒度失败，按读不到处理", e);
            throw new BizException(DisclosureParamErrorCode.GRANULARITY_UNAVAILABLE,
                    DisclosureParamErrorCode.GRANULARITY_UNAVAILABLE.message(), e);
        }
    }
}
