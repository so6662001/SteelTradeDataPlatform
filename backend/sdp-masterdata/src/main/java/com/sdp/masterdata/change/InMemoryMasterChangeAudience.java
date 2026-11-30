package com.sdp.masterdata.change;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** 放在内存里的受众，默认是空的：应用没有接企业模块时用它，测试里也用它摆数据。 */
public class InMemoryMasterChangeAudience implements MasterChangeAudience {

    private final List<QualifiedMill> mills = new CopyOnWriteArrayList<>();
    private final Map<Long, Set<String>> downstream = new ConcurrentHashMap<>();

    public InMemoryMasterChangeAudience mill(long enterpriseId, String name,
            Map<String, Set<Long>> ownProductsByCategory) {
        mills.add(new QualifiedMill(enterpriseId, name, ownProductsByCategory));
        return this;
    }

    public InMemoryMasterChangeAudience downstream(long enterpriseId, Set<String> declaredCodes) {
        downstream.put(enterpriseId, Set.copyOf(declaredCodes));
        return this;
    }

    public void clear() {
        mills.clear();
        downstream.clear();
    }

    @Override
    public List<QualifiedMill> millsQualifiedFor(Collection<String> categoryCodes) {
        return mills.stream()
                .filter(mill -> mill.ownProductsByCategory().keySet().stream().anyMatch(categoryCodes::contains))
                .toList();
    }

    @Override
    public void forEachDownstreamDeclaring(Collection<String> categoryCodes, int batchSize,
            Consumer<List<Long>> consumer) {
        List<Long> batch = new ArrayList<>();
        downstream.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            if (entry.getValue().stream().anyMatch(categoryCodes::contains)) {
                batch.add(entry.getKey());
                if (batch.size() == batchSize) {
                    consumer.accept(List.copyOf(batch));
                    batch.clear();
                }
            }
        });
        if (!batch.isEmpty()) {
            consumer.accept(List.copyOf(batch));
        }
    }
}
