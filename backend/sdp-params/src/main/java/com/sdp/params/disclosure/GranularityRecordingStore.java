package com.sdp.params.disclosure;

import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.disclosure.CategoryDisclosureGranularity;
import com.sdp.params.ParamEffectiveStore;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 包在规则型变更的“此刻生效的内容”存取外面的一层：分品类披露粒度的变更生效时，在同一个事务里把新的一版
 * 也写进 disclosure_granularity 和 disclosure_granularity_version。
 *
 * <p>为什么不用“生效以后收事件再抄一份”的做法：事件是事务提交以后发的，发丢了或者抄写失败，现行表就停在旧的一版上；
 * 对披露粒度来说，一条收紧的变更已经生效而查询还按旧的（更细的）配置放行，是披露门槛被放宽。
 * 写在一个事务里，参数中心认为生效了的，现行表里一定是新的；现行表写不进去的，这条变更就没有生效，下一轮再试。
 * 别的类型的变更原样交给里面那一层，不受影响。
 */
public final class GranularityRecordingStore implements ParamEffectiveStore {

    private final ParamEffectiveStore delegate;
    private final DisclosureGranularityStore granularity;

    public GranularityRecordingStore(ParamEffectiveStore delegate, DisclosureGranularityStore granularity) {
        this.delegate = delegate;
        this.granularity = granularity;
    }

    @Override
    public Optional<EffectiveContent> find(String paramType, String objectKey) {
        return delegate.find(paramType, objectKey);
    }

    @Override
    public List<EffectiveContent> findAll(String paramType) {
        return delegate.findAll(paramType);
    }

    @Override
    public void put(EffectiveContent content, LocalDateTime now) {
        delegate.put(content, now);
        if (DisclosureGranularityChangeType.CODE.equals(content.paramType())) {
            granularity.record(new CategoryDisclosureGranularity(content.objectKey(),
                    DisclosureGranularityCodec.parse(content.value()), content.versionNo(), content.effectiveFrom(),
                    content.changeId()), now);
        }
    }
}
