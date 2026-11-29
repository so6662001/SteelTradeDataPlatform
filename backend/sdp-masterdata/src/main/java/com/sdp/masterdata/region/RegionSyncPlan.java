package com.sdp.masterdata.region;

import java.util.List;

/**
 * 比对的结果：要做哪些变化，以及生效以后每个受影响的代码是什么样子。
 *
 * @param changes 逐条的变化，按代码升序、再按变化的种类
 * @param added   要新增的代码（生效以后的样子）
 * @param updated 要改的已有代码（生效以后的样子）
 */
public record RegionSyncPlan(List<RegionSyncChange> changes, List<Region> added, List<Region> updated) {

    public RegionSyncPlan {
        changes = List.copyOf(changes);
        added = List.copyOf(added);
        updated = List.copyOf(updated);
    }

    public int count(RegionSyncChangeType type) {
        return (int) changes.stream().filter(change -> change.type() == type).count();
    }

    public boolean isEmpty() {
        return changes.isEmpty();
    }
}
