package com.sdp.params;

import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.EffectiveContentReader;
import java.util.Optional;

/**
 * 读规则型变更此刻生效的内容：按主键读 param_rule_effective 的一行。平台参数读 param_effective。
 */
public final class StoredEffectiveContentReader implements EffectiveContentReader {

    private final EffectiveStores stores;

    public StoredEffectiveContentReader(EffectiveStores stores) {
        this.stores = stores;
    }

    @Override
    public Optional<EffectiveContent> current(String paramType, String objectKey) {
        return stores.of(paramType).find(paramType, objectKey);
    }
}
