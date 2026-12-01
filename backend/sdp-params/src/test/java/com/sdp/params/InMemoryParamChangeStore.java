package com.sdp.params;

import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.params.event.ParamNotice;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * 放在内存里的变更单，单元测试用。行为要和 JdbcParamChangeStore 一样：同一套 {@link ParamChangeStoreContract}
 * 对着两个实现各跑一遍，保证这里没有比真的宽。
 */
public final class InMemoryParamChangeStore implements ParamChangeStore {

    private final Map<Long, ParamChange> rows = new TreeMap<>();
    private final Map<Long, ParamNotice.Kind> notices = new TreeMap<>();

    @Override
    public synchronized void insert(ParamChange change, ParamNotice.Kind notice) {
        for (ParamChange row : rows.values()) {
            if (row.changeNo().equals(change.changeNo())) {
                throw new ChangeNoConflictException(null);
            }
            if (row.status().inFlight() && row.paramType().equals(change.paramType())
                    && row.objectKey().equals(change.objectKey())) {
                throw new InFlightConflictException(null);
            }
        }
        if (rows.containsKey(change.changeId())) {
            throw new IllegalStateException("主键重复");
        }
        rows.put(change.changeId(), change);
        if (notice != null) {
            notices.put(change.changeId(), notice);
        }
    }

    @Override
    public synchronized Optional<ParamChange> find(long changeId) {
        return Optional.ofNullable(rows.get(changeId));
    }

    @Override
    public synchronized Optional<ParamChange> findInFlight(String paramType, String objectKey) {
        return rows.values().stream().filter(row -> row.status().inFlight() && row.paramType().equals(paramType)
                && row.objectKey().equals(objectKey)).findFirst();
    }

    @Override
    public synchronized List<ParamChange> findInFlightOfType(String paramType) {
        return rows.values().stream().filter(row -> row.status().inFlight() && row.paramType().equals(paramType))
                .sorted(Comparator.comparing(ParamChange::objectKey)).toList();
    }

    @Override
    public synchronized int countByNoPrefix(String prefix) {
        return (int) rows.values().stream().filter(row -> row.changeNo().startsWith(prefix)).count();
    }

    @Override
    public synchronized boolean approve(long changeId, Actor reviewer, LocalDateTime at, String comment,
            LocalDateTime effectiveAt, ParamNotice.Kind notice) {
        boolean changed = update(changeId,
                row -> row.status() == ParamChangeStatus.IN_REVIEW && row.submitter().id() != reviewer.id(),
                row -> row.toBuilder().status(ParamChangeStatus.PENDING_EFFECTIVE).reviewer(reviewer).reviewedAt(at)
                        .reviewComment(comment).effectiveAt(effectiveAt).build());
        if (changed) {
            notices.remove(changeId);
            if (notice != null) {
                notices.put(changeId, notice);
            }
        }
        return changed;
    }

    @Override
    public synchronized boolean reject(long changeId, Actor reviewer, LocalDateTime at, String comment) {
        boolean changed = update(changeId,
                row -> row.status() == ParamChangeStatus.IN_REVIEW && row.submitter().id() != reviewer.id(),
                row -> row.toBuilder().status(ParamChangeStatus.REJECTED).reviewer(reviewer).reviewedAt(at)
                        .reviewComment(comment).build());
        if (changed) {
            notices.remove(changeId);
        }
        return changed;
    }

    @Override
    public synchronized boolean withdraw(long changeId, Actor submitter, LocalDateTime at) {
        boolean changed = update(changeId,
                row -> row.status() == ParamChangeStatus.IN_REVIEW && row.submitter().id() == submitter.id(),
                row -> row.toBuilder().status(ParamChangeStatus.WITHDRAWN).withdrawnBy(submitter).withdrawnAt(at)
                        .build());
        if (changed) {
            notices.remove(changeId);
        }
        return changed;
    }

    @Override
    public synchronized boolean cancel(long changeId, Actor by, LocalDateTime at, String reason) {
        boolean changed = update(changeId, row -> row.status() == ParamChangeStatus.PENDING_EFFECTIVE,
                row -> row.toBuilder().status(ParamChangeStatus.WITHDRAWN).withdrawnBy(by).withdrawnAt(at)
                        .withdrawReason(reason).build());
        if (changed) {
            notices.remove(changeId);
        }
        return changed;
    }

    @Override
    public synchronized boolean activate(long changeId, LocalDateTime now, int versionNo) {
        return update(changeId,
                row -> row.status() == ParamChangeStatus.PENDING_EFFECTIVE && row.effectiveAt() != null
                        && !row.effectiveAt().isAfter(now),
                row -> row.toBuilder().status(ParamChangeStatus.EFFECTIVE).activatedAt(now).versionNo(versionNo)
                        .build());
    }

    @Override
    public synchronized int supersede(String paramType, String objectKey, long byChangeId, LocalDateTime at) {
        int changed = 0;
        for (ParamChange row : new ArrayList<>(rows.values())) {
            if (row.status() == ParamChangeStatus.EFFECTIVE && row.paramType().equals(paramType)
                    && row.objectKey().equals(objectKey) && row.changeId() != byChangeId) {
                rows.put(row.changeId(), row.toBuilder().status(ParamChangeStatus.SUPERSEDED).supersededAt(at)
                        .supersededBy(byChangeId).build());
                changed++;
            }
        }
        return changed;
    }

    @Override
    public synchronized List<ParamChange> findDue(LocalDateTime now, int limit) {
        return rows.values().stream()
                .filter(row -> row.status() == ParamChangeStatus.PENDING_EFFECTIVE && row.effectiveAt() != null
                        && !row.effectiveAt().isAfter(now))
                .sorted(Comparator.comparing(ParamChange::effectiveAt).thenComparing(ParamChange::changeId))
                .limit(limit).toList();
    }

    @Override
    public synchronized List<PendingNotice> findNoticePending(int limit) {
        return notices.entrySet().stream()
                .sorted(Map.Entry.<Long, ParamNotice.Kind>comparingByValue(Comparator.comparing(Enum::name))
                        .thenComparing(Map.Entry.comparingByKey()))
                .limit(limit).map(entry -> new PendingNotice(rows.get(entry.getKey()), entry.getValue())).toList();
    }

    @Override
    public synchronized Optional<ParamNotice.Kind> noticePending(long changeId) {
        return Optional.ofNullable(notices.get(changeId));
    }

    @Override
    public synchronized boolean clearNotice(long changeId, ParamNotice.Kind kind, LocalDateTime at) {
        return notices.remove(changeId, kind);
    }

    @Override
    public synchronized KeysetPage<ParamChange> list(Filter filter, String cursor, int pageSize) {
        long before = cursor == null ? Long.MAX_VALUE : (Long) KeysetCursor.decode(cursor, Long.class).get(0);
        List<ParamChange> matched = rows.values().stream()
                .filter(row -> filter.paramTypes().contains(row.paramType()))
                .filter(row -> filter.objectKey() == null || filter.objectKey().equals(row.objectKey()))
                .filter(row -> filter.status() == null || filter.status() == row.status())
                .filter(row -> filter.submitterId() == null || filter.submitterId() == row.submitter().id())
                .filter(row -> filter.notSubmitterId() == null || filter.notSubmitterId() != row.submitter().id())
                .filter(row -> row.changeId() < before)
                .sorted(Comparator.comparing(ParamChange::changeId).reversed())
                .limit(pageSize + 1L).toList();
        if (matched.size() <= pageSize) {
            return new KeysetPage<>(matched, null);
        }
        List<ParamChange> items = matched.subList(0, pageSize);
        return new KeysetPage<>(items, KeysetCursor.encode(List.of(items.get(pageSize - 1).changeId())));
    }

    @Override
    public synchronized List<ParamChange> versions(String paramType, String objectKey) {
        return rows.values().stream()
                .filter(row -> row.status() == ParamChangeStatus.EFFECTIVE
                        || row.status() == ParamChangeStatus.SUPERSEDED)
                .filter(row -> row.paramType().equals(paramType) && row.objectKey().equals(objectKey))
                .sorted(Comparator.comparing(ParamChange::changeId).reversed()).toList();
    }

    // ---------------------------------------------------------------- 两项一起改

    @Override
    public synchronized void insertPair(ParamChange lead, ParamChange companion, ParamNotice.Kind notice) {
        if (!lead.pairLead() || companion.pairId() == null || companion.pairId() != lead.changeId()
                || companion.changeId() == lead.changeId()) {
            throw new IllegalArgumentException("两条变更的 pairId 都要是主的一条的变更标识");
        }
        // 先把两条都查一遍再写：任何一条进不去，两条都不写
        List<ParamChange> existing = new ArrayList<>(rows.values());
        existing.add(lead);
        for (ParamChange change : List.of(lead, companion)) {
            for (ParamChange row : existing) {
                if (row == change) {
                    continue;
                }
                if (row.changeNo().equals(change.changeNo())) {
                    throw new ChangeNoConflictException(null);
                }
                if (row.status().inFlight() && row.paramType().equals(change.paramType())
                        && row.objectKey().equals(change.objectKey())) {
                    throw new InFlightConflictException(null);
                }
            }
            if (rows.containsKey(change.changeId())) {
                throw new IllegalStateException("主键重复");
            }
        }
        rows.put(lead.changeId(), lead);
        rows.put(companion.changeId(), companion);
        if (notice != null) {
            notices.put(lead.changeId(), notice);
        }
    }

    @Override
    public synchronized List<ParamChange> findPair(long pairId) {
        return rows.values().stream().filter(row -> row.pairId() != null && row.pairId() == pairId)
                .sorted(Comparator.comparing((ParamChange row) -> !row.pairLead())
                        .thenComparing(ParamChange::changeId))
                .toList();
    }

    @Override
    public synchronized int approvePair(long pairId, Actor reviewer, LocalDateTime at, String comment,
            LocalDateTime effectiveAt, ParamNotice.Kind notice) {
        int changed = 0;
        for (ParamChange member : findPair(pairId)) {
            if (update(member.changeId(),
                    row -> row.status() == ParamChangeStatus.IN_REVIEW && row.submitter().id() != reviewer.id(),
                    row -> row.toBuilder().status(ParamChangeStatus.PENDING_EFFECTIVE).reviewer(reviewer)
                            .reviewedAt(at).reviewComment(comment).effectiveAt(effectiveAt).build())) {
                changed++;
                notices.remove(member.changeId());
                if (notice != null && member.pairLead()) {
                    notices.put(member.changeId(), notice);
                }
            }
        }
        return changed;
    }

    @Override
    public synchronized int rejectPair(long pairId, Actor reviewer, LocalDateTime at, String comment) {
        return updatePair(pairId,
                row -> row.status() == ParamChangeStatus.IN_REVIEW && row.submitter().id() != reviewer.id(),
                row -> row.toBuilder().status(ParamChangeStatus.REJECTED).reviewer(reviewer).reviewedAt(at)
                        .reviewComment(comment).build());
    }

    @Override
    public synchronized int withdrawPair(long pairId, Actor submitter, LocalDateTime at) {
        return updatePair(pairId,
                row -> row.status() == ParamChangeStatus.IN_REVIEW && row.submitter().id() == submitter.id(),
                row -> row.toBuilder().status(ParamChangeStatus.WITHDRAWN).withdrawnBy(submitter).withdrawnAt(at)
                        .build());
    }

    @Override
    public synchronized int cancelPair(long pairId, Actor by, LocalDateTime at, String reason) {
        return updatePair(pairId, row -> row.status() == ParamChangeStatus.PENDING_EFFECTIVE,
                row -> row.toBuilder().status(ParamChangeStatus.WITHDRAWN).withdrawnBy(by).withdrawnAt(at)
                        .withdrawReason(reason).build());
    }

    /** 离开在途状态的转换：改到的行上没发出去的通知作废。 */
    private int updatePair(long pairId, Predicate<ParamChange> condition, UnaryOperator<ParamChange> change) {
        int changed = 0;
        for (ParamChange member : findPair(pairId)) {
            if (update(member.changeId(), condition, change)) {
                changed++;
                notices.remove(member.changeId());
            }
        }
        return changed;
    }

    private boolean update(long changeId, Predicate<ParamChange> condition, UnaryOperator<ParamChange> change) {
        ParamChange row = rows.get(changeId);
        if (row == null || !condition.test(row)) {
            return false;
        }
        rows.put(changeId, change.apply(row));
        return true;
    }
}
