package com.sdp.params;

import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.ParamHistory;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 历史版本从变更单里来：生效过的变更（已生效、已被取代）每一条就是一个版本，内容和生效时刻都不会再变。
 */
public final class StoredParamHistory implements ParamHistory {

    private final ParamChangeStore changes;

    public StoredParamHistory(ParamChangeStore changes) {
        this.changes = changes;
    }

    @Override
    public List<EffectiveContent> versions(String paramType, String objectKey) {
        return changes.versions(paramType, objectKey).stream().map(StoredParamHistory::version).toList();
    }

    @Override
    public Optional<EffectiveContent> versionAt(String paramType, String objectKey, LocalDateTime at) {
        // 新的在前，第一个“那时已经生效”的就是当时生效的版本
        return versions(paramType, objectKey).stream().filter(version -> !version.effectiveFrom().isAfter(at))
                .findFirst();
    }

    private static EffectiveContent version(ParamChange change) {
        return new EffectiveContent(change.paramType(), change.objectKey(), change.versionNo(), change.afterValue(),
                change.activatedAt(), change.changeId());
    }
}
