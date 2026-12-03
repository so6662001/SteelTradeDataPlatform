package com.sdp.params;

import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.params.event.ParamNotice;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * 放在内存里的变更单，单元测试用。行为要和 JdbcParamChangeStore 一样：同一套 {@link ParamChangeStoreContract}
 * 对着两个实现各跑一遍，保证这里没有比真的宽。
 */
public final class InMemoryParamChangeStore implements ParamChangeStore {

    private final Map<Long, ParamChange> rows = new TreeMap<>();
    /** 记在标记上还没发的通知（库里的 notice_pending）。 */
    private final Map<Long, ParamNotice.Kind> notices = new TreeMap<>();
    /** 占着申请编号的行（库里的 change_no_holder = 1）：单项变更，和一起改里主的一行。 */
    private final Set<Long> numberHolders = new HashSet<>();
    /** 撤销申请已经通知过复核人的行（库里的 cancel_notified_at 不为空）。 */
    private final Set<Long> cancelNotified = new HashSet<>();

    @Override
    public synchronized void insert(ParamChange change, ParamNotice.Kind notice) {
        requireInsertable(change, true, List.of());
        rows.put(change.changeId(), change);
        numberHolders.add(change.changeId());
        if (notice != null) {
            notices.put(change.changeId(), notice);
        }
    }

    /** 写进去以前查：占编号的行不能重号，在途键不能相撞，主键不能重复。 */
    private void requireInsertable(ParamChange change, boolean holdsNumber, List<ParamChange> together) {
        List<ParamChange> existing = new ArrayList<>(rows.values());
        existing.addAll(together);
        for (ParamChange row : existing) {
            boolean rowHolds = numberHolders.contains(row.changeId())
                    || (together.contains(row) && row.pairLead());
            if (holdsNumber && rowHolds && row.changeNo().equals(change.changeNo())) {
                throw new ChangeNoConflictException(null);
            }
            if (row.status().inFlight() && row.paramType().equals(change.paramType())
                    && row.objectKey().equals(change.objectKey())) {
                throw new InFlightConflictException(null);
            }
        }
        if (rows.containsKey(change.changeId())
                || together.stream().anyMatch(row -> row.changeId() == change.changeId())) {
            throw new IllegalStateException("主键重复");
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
        return (int) rows.values().stream().filter(row -> numberHolders.contains(row.changeId()))
                .filter(row -> row.changeNo().startsWith(prefix)).count();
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
                row -> voidAnnouncement(row).status(ParamChangeStatus.WITHDRAWN).withdrawnBy(by).withdrawnAt(at)
                        .withdrawReason(reason).build());
        if (changed) {
            markVoid(changeId);
        }
        return changed;
    }

    /** 变更不生效了：公告开始发了的记成发过。 */
    private static ParamChange.Builder voidAnnouncement(ParamChange row) {
        return row.toBuilder().announcedAt(row.announcedAt() != null ? row.announcedAt() : row.announceStartedAt());
    }

    /** 变更不生效了：公告开始发了的记上“公告作废”的通知，没开始的标记清掉。 */
    private void markVoid(long changeId) {
        notices.remove(changeId);
        if (rows.get(changeId).announceStartedAt() != null) {
            notices.put(changeId, ParamNotice.Kind.ANNOUNCE_VOID);
        }
    }

    private static UnaryOperator<ParamChange> requested(Actor applicant, LocalDateTime at, String reason) {
        return row -> row.toBuilder().status(ParamChangeStatus.CANCEL_REVIEW)
                .cancelRequest(new ParamCancelRequest(ParamCancelStatus.APPLIED, applicant, at, reason, null, null,
                        null))
                .build();
    }

    private static UnaryOperator<ParamChange> cancelApproved(Actor reviewer, LocalDateTime at, String comment) {
        return row -> {
            ParamCancelRequest request = row.cancelRequest();
            return voidAnnouncement(row).status(ParamChangeStatus.WITHDRAWN).withdrawnBy(request.applicant())
                    .withdrawnAt(at).withdrawReason(request.reason())
                    .cancelRequest(new ParamCancelRequest(ParamCancelStatus.APPROVED, request.applicant(),
                            request.appliedAt(), request.reason(), reviewer, at, comment))
                    .build();
        };
    }

    private static UnaryOperator<ParamChange> cancelRejected(Actor reviewer, LocalDateTime at, String comment) {
        return row -> {
            ParamCancelRequest request = row.cancelRequest();
            return row.toBuilder().status(ParamChangeStatus.PENDING_EFFECTIVE)
                    .cancelRequest(new ParamCancelRequest(ParamCancelStatus.REJECTED, request.applicant(),
                            request.appliedAt(), request.reason(), reviewer, at, comment))
                    .build();
        };
    }

    private static Predicate<ParamChange> cancelReviewableBy(Actor reviewer) {
        return row -> row.status() == ParamChangeStatus.CANCEL_REVIEW
                && row.cancelRequest().applicant().id() != reviewer.id();
    }

    @Override
    public synchronized boolean requestCancel(long changeId, Actor applicant, LocalDateTime at, String reason) {
        boolean changed = update(changeId, row -> row.status() == ParamChangeStatus.PENDING_EFFECTIVE,
                requested(applicant, at, reason));
        if (changed) {
            cancelNotified.remove(changeId);
        }
        return changed;
    }

    @Override
    public synchronized boolean approveCancel(long changeId, Actor reviewer, LocalDateTime at, String comment) {
        boolean changed = update(changeId, cancelReviewableBy(reviewer), cancelApproved(reviewer, at, comment));
        if (changed) {
            markVoid(changeId);
        }
        return changed;
    }

    @Override
    public synchronized boolean rejectCancel(long changeId, Actor reviewer, LocalDateTime at, String comment) {
        return update(changeId, cancelReviewableBy(reviewer), cancelRejected(reviewer, at, comment));
    }

    @Override
    public synchronized boolean activate(long changeId, ParamChangeStatus from, LocalDateTime now, int versionNo,
            ParamNotice.Kind notice) {
        if (!from.awaitingEffect()) {
            throw new IllegalArgumentException("只有待生效、撤销待复核的变更能生效");
        }
        boolean changed = update(changeId,
                row -> row.status() == from && row.effectiveAt() != null && !row.effectiveAt().isAfter(now),
                row -> {
                    ParamChange.Builder builder = row.toBuilder().status(ParamChangeStatus.EFFECTIVE).activatedAt(now)
                            .versionNo(versionNo);
                    if (from == ParamChangeStatus.CANCEL_REVIEW) {
                        ParamCancelRequest request = row.cancelRequest();
                        builder.cancelRequest(new ParamCancelRequest(ParamCancelStatus.CLOSED, request.applicant(),
                                request.appliedAt(), request.reason(), null, now, ParamCancelStatus.CLOSED_NOTE));
                    }
                    return builder.build();
                });
        if (changed && notice != null) {
            notices.put(changeId, notice);
        }
        return changed;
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
                .filter(row -> row.status().awaitingEffect() && row.effectiveAt() != null
                        && !row.effectiveAt().isAfter(now))
                .sorted(Comparator.comparing(ParamChange::effectiveAt).thenComparing(ParamChange::changeId))
                .limit(limit).toList();
    }

    @Override
    public synchronized List<PendingNotice> findNoticePending(LocalDateTime now, int limit) {
        List<PendingNotice> pending = new ArrayList<>(notices.entrySet().stream()
                .filter(entry -> {
                    LocalDateTime announceAt = rows.get(entry.getKey()).announceAt();
                    return entry.getValue() != ParamNotice.Kind.ANNOUNCEMENT || announceAt == null
                            || !announceAt.isAfter(now);
                })
                .sorted(Map.Entry.<Long, ParamNotice.Kind>comparingByValue(Comparator.comparing(Enum::name))
                        .thenComparing(Map.Entry.comparingByKey()))
                .limit(limit).map(entry -> new PendingNotice(rows.get(entry.getKey()), entry.getValue())).toList());
        rows.values().stream()
                .filter(row -> cancelNoticePending(row.changeId()) && (!row.paired() || row.pairLead()))
                .limit(limit)
                .forEach(row -> pending.add(new PendingNotice(row, ParamNotice.Kind.CANCEL_REVIEW_PENDING)));
        return pending;
    }

    @Override
    public synchronized Optional<ParamNotice.Kind> noticePending(long changeId) {
        return Optional.ofNullable(notices.get(changeId));
    }

    @Override
    public synchronized boolean cancelNoticePending(long changeId) {
        ParamChange row = rows.get(changeId);
        return row != null && row.status() == ParamChangeStatus.CANCEL_REVIEW && !cancelNotified.contains(changeId);
    }

    @Override
    public synchronized boolean startAnnouncement(long changeId, LocalDateTime at) {
        return update(changeId,
                row -> notices.get(changeId) == ParamNotice.Kind.ANNOUNCEMENT && row.announceStartedAt() == null,
                row -> row.toBuilder().announceStartedAt(at).build());
    }

    @Override
    public synchronized boolean clearNotice(long changeId, ParamNotice.Kind kind, LocalDateTime at) {
        if (!kind.marker()) {
            throw new IllegalArgumentException(kind + " 不记在标记上");
        }
        if (!notices.remove(changeId, kind)) {
            return false;
        }
        if (kind == ParamNotice.Kind.ANNOUNCEMENT) {
            rows.put(changeId, rows.get(changeId).toBuilder().announcedAt(at).build());
        }
        return true;
    }

    @Override
    public synchronized boolean markCancelNotified(long changeId, LocalDateTime appliedAt, LocalDateTime at) {
        ParamChange row = rows.get(changeId);
        if (!cancelNoticePending(changeId) || !row.cancelRequest().appliedAt().equals(appliedAt)) {
            return false;
        }
        cancelNotified.add(changeId);
        return true;
    }

    @Override
    public synchronized KeysetPage<ParamChange> list(Filter filter, String cursor, int pageSize) {
        long before = cursor == null ? Long.MAX_VALUE : (Long) KeysetCursor.decode(cursor, Long.class).get(0);
        List<StatusCase> cases = filter.statusCases();
        List<ParamChange> matched = rows.values().stream()
                .filter(row -> filter.paramTypes().contains(row.paramType()))
                .filter(row -> filter.objectKey() == null || filter.objectKey().equals(row.objectKey()))
                .filter(row -> filter.submitterId() == null || filter.submitterId() == row.submitter().id())
                .filter(row -> cases.stream().anyMatch(statusCase -> matches(statusCase, row)))
                .filter(row -> row.changeId() < before)
                .sorted(Comparator.comparing(ParamChange::changeId).reversed())
                .limit(pageSize + 1L).toList();
        if (matched.size() <= pageSize) {
            return new KeysetPage<>(matched, null);
        }
        List<ParamChange> items = matched.subList(0, pageSize);
        return new KeysetPage<>(items, KeysetCursor.encode(List.of(items.get(pageSize - 1).changeId())));
    }

    private static boolean matches(StatusCase statusCase, ParamChange row) {
        if (statusCase.status() != null && statusCase.status() != row.status()) {
            return false;
        }
        if (statusCase.notSubmitterId() != null && statusCase.notSubmitterId() == row.submitter().id()) {
            return false;
        }
        // 库里是 cancel_applicant_id <> ?：没有申请过撤销的行这一列是 NULL，比不出来，也不算
        return statusCase.notCancelApplicantId() == null || (row.cancelRequest() != null
                && row.cancelRequest().applicant().id() != statusCase.notCancelApplicantId());
    }

    @Override
    public synchronized List<ParamChange> versions(String paramType, String objectKey) {
        return rows.values().stream()
                .filter(row -> row.status() == ParamChangeStatus.EFFECTIVE
                        || row.status() == ParamChangeStatus.SUPERSEDED)
                .filter(row -> row.paramType().equals(paramType) && row.objectKey().equals(objectKey))
                .sorted(Comparator.comparing(ParamChange::changeId).reversed()).toList();
    }

    // ---------------------------------------------------------------- 一起改

    @Override
    public synchronized void insertPair(ParamChange lead, List<ParamChange> companions, ParamNotice.Kind notice) {
        ParamChangeStore.requirePair(lead, companions);
        // 先把各条都查一遍再写：任何一条进不去，都不写
        List<ParamChange> together = new ArrayList<>();
        requireInsertable(lead, true, together);
        together.add(lead);
        for (ParamChange companion : companions) {
            requireInsertable(companion, false, together);
            together.add(companion);
        }
        together.forEach(change -> rows.put(change.changeId(), change));
        numberHolders.add(lead.changeId());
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
                        .reviewComment(comment).build(), true);
    }

    @Override
    public synchronized int withdrawPair(long pairId, Actor submitter, LocalDateTime at) {
        return updatePair(pairId,
                row -> row.status() == ParamChangeStatus.IN_REVIEW && row.submitter().id() == submitter.id(),
                row -> row.toBuilder().status(ParamChangeStatus.WITHDRAWN).withdrawnBy(submitter).withdrawnAt(at)
                        .build(), true);
    }

    @Override
    public synchronized int requestCancelPair(long pairId, Actor applicant, LocalDateTime at, String reason) {
        int changed = updatePair(pairId, row -> row.status() == ParamChangeStatus.PENDING_EFFECTIVE,
                requested(applicant, at, reason), false);
        findPair(pairId).forEach(member -> cancelNotified.remove(member.changeId()));
        return changed;
    }

    @Override
    public synchronized int approveCancelPair(long pairId, Actor reviewer, LocalDateTime at, String comment) {
        int changed = 0;
        for (ParamChange member : findPair(pairId)) {
            if (update(member.changeId(), cancelReviewableBy(reviewer), cancelApproved(reviewer, at, comment))) {
                changed++;
                markVoid(member.changeId());
            }
        }
        return changed;
    }

    @Override
    public synchronized int rejectCancelPair(long pairId, Actor reviewer, LocalDateTime at, String comment) {
        return updatePair(pairId, cancelReviewableBy(reviewer), cancelRejected(reviewer, at, comment), false);
    }

    /**
     * 整张单一起改。
     *
     * @param dropNotices 改到的行上没发出去的通知是不是作废（驳回、撤回是；申请撤销、驳回撤销不动标记）
     */
    private int updatePair(long pairId, Predicate<ParamChange> condition, UnaryOperator<ParamChange> change,
            boolean dropNotices) {
        int changed = 0;
        for (ParamChange member : findPair(pairId)) {
            if (update(member.changeId(), condition, change)) {
                changed++;
                if (dropNotices) {
                    notices.remove(member.changeId());
                }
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
