package com.sdp.params;

import com.sdp.common.params.EffectiveContent;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** 放在内存里的“此刻生效的内容”，单元测试用。{@link #failReads} 以后每次读都报错，用来测读不到库时的行为。 */
public final class InMemoryParamEffectiveStore implements ParamEffectiveStore {

    private final Map<String, EffectiveContent> rows = new ConcurrentHashMap<>();
    private volatile boolean failing;
    private volatile int reads;

    public void failReads(boolean failing) {
        this.failing = failing;
    }

    /** 读了几次库。 */
    public int reads() {
        return reads;
    }

    @Override
    public Optional<EffectiveContent> find(String paramType, String objectKey) {
        read();
        return Optional.ofNullable(rows.get(paramType + ":" + objectKey));
    }

    @Override
    public List<EffectiveContent> findAll(String paramType) {
        read();
        return rows.values().stream().filter(row -> row.paramType().equals(paramType))
                .sorted(Comparator.comparing(EffectiveContent::objectKey)).toList();
    }

    @Override
    public void put(EffectiveContent content, LocalDateTime now) {
        rows.put(content.paramType() + ":" + content.objectKey(), content);
    }

    private void read() {
        reads++;
        if (failing) {
            throw new IllegalStateException("连不上库（测试里故意的）");
        }
    }
}
