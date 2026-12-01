package com.sdp.params;

import com.sdp.common.paging.KeysetPage;
import com.sdp.common.params.event.ParamNotice;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 变更单的存取。改状态的方法都是带条件的更新：只有现在还在原状态的那一行才会被改，返回改到了没有。
 * 两个人同时操作同一条变更、定时任务和人同时操作，只有一个能成。实现在 persistence.biz 包里。
 */
public interface ParamChangeStore {

    /** 这个对象已经有一条在途的变更。由 in_flight_key 上的唯一索引挡下来。 */
    final class InFlightConflictException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        public InFlightConflictException(Throwable cause) {
            super("这个对象已有在途的变更", cause);
        }
    }

    /** 申请编号撞了（同一天同一个前缀，两个人同时提交）。换一个序号再试。 */
    final class ChangeNoConflictException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        public ChangeNoConflictException(Throwable cause) {
            super("申请编号重复", cause);
        }
    }

    /**
     * 列表的筛选条件。
     *
     * @param paramTypes      只看这些变更类型；不能为空集合
     * @param objectKey       只看这个对象；为 null 不限
     * @param status          只看这个状态；为 null 不限
     * @param submitterId     只看这个人提交的；为 null 不限
     * @param notSubmitterId  不看这个人提交的；为 null 不限
     */
    record Filter(Set<String> paramTypes, String objectKey, ParamChangeStatus status, Long submitterId,
            Long notSubmitterId) {
    }

    /** 一条变更和它还没有发出去的通知。 */
    record PendingNotice(ParamChange change, ParamNotice.Kind kind) {
    }

    /**
     * 新建一条变更（待复核，或者不须复核的直接待生效）。
     *
     * @param notice 这条变更一建出来就要发的通知，和这一行一起写进去；没有要发的为 null
     */
    void insert(ParamChange change, ParamNotice.Kind notice);

    /** 新建一条没有通知要发的变更。 */
    default void insert(ParamChange change) {
        insert(change, null);
    }

    Optional<ParamChange> find(long changeId);

    /** 这个对象在途的那一条。 */
    Optional<ParamChange> findInFlight(String paramType, String objectKey);

    /** 这个类型下面全部在途的变更。 */
    List<ParamChange> findInFlightOfType(String paramType);

    /** 申请编号以 prefix 开头的有多少条，用来定当日的序号。 */
    int countByNoPrefix(String prefix);

    /**
     * 待复核 → 待生效。只有不是提交人自己的才会改到。
     *
     * @param notice 进入待生效以后要发的通知，和状态在同一条语句里写进去，原来没发出去的“待复核”通知就此作废；
     *               没有要发的为 null
     */
    boolean approve(long changeId, Actor reviewer, LocalDateTime at, String comment, LocalDateTime effectiveAt,
            ParamNotice.Kind notice);

    /** 待复核 → 待生效，之后没有通知要发。 */
    default boolean approve(long changeId, Actor reviewer, LocalDateTime at, String comment,
            LocalDateTime effectiveAt) {
        return approve(changeId, reviewer, at, comment, effectiveAt, null);
    }

    /** 待复核 → 已驳回。只有不是提交人自己的才会改到。没发出去的通知作废（驳回、撤回、生效前撤销都是）。 */
    boolean reject(long changeId, Actor reviewer, LocalDateTime at, String comment);

    /** 待复核 → 已撤回。只有提交人自己的才会改到。 */
    boolean withdraw(long changeId, Actor submitter, LocalDateTime at);

    /** 待生效 → 已撤回（生效前撤销）。 */
    boolean cancel(long changeId, Actor by, LocalDateTime at, String reason);

    /** 待生效 → 已生效。只有生效时间已经到了的才会改到。 */
    boolean activate(long changeId, LocalDateTime now, int versionNo);

    /** 已生效 → 已被取代：这个对象除了 byChangeId 以外还在“已生效”的行。返回改了几行。 */
    int supersede(String paramType, String objectKey, long byChangeId, LocalDateTime at);

    /** 待生效并且生效时间已经到了的变更，先到的在前。 */
    List<ParamChange> findDue(LocalDateTime now, int limit);

    /** 还有通知没发出去的变更，最多 limit 条。 */
    List<PendingNotice> findNoticePending(int limit);

    /** 这条变更还没有发出去的通知；没有为空。 */
    Optional<ParamNotice.Kind> noticePending(long changeId);

    /** 通知发完了，清掉标记。只有标记还是 kind 的才会改到：中间状态变了、标记换成了另一种通知的不动。 */
    boolean clearNotice(long changeId, ParamNotice.Kind kind, LocalDateTime at);

    /** 变更记录，新的在前，键集分页。 */
    KeysetPage<ParamChange> list(Filter filter, String cursor, int pageSize);

    /** 这个对象生效过的版本（已生效、已被取代），新的在前。 */
    List<ParamChange> versions(String paramType, String objectKey);

    // ---------------------------------------------------------------- 两项一起改（一张变更单两条变更）

    /**
     * 新建一张“两项一起改”的变更单：两条变更（都是待复核）在一条语句里写进去，要么都在、要么都不在。
     * 两条各占各的在途键，任何一条撞上已有的在途变更，两条都不写。
     *
     * @param lead      主的一条；它的 pairId 是它自己的变更标识
     * @param companion 随行的一条；pairId 是主的一条的变更标识
     * @param notice    建出来就要发的通知，只记在主的一条上；没有要发的为 null
     */
    void insertPair(ParamChange lead, ParamChange companion, ParamNotice.Kind notice);

    /** 一张“两项一起改”的变更单的两条变更，主的一条在前。没有这张变更单时为空。 */
    List<ParamChange> findPair(long pairId);

    /**
     * 两条一起：待复核 → 待生效。一条语句改两行，只有不是提交人自己的才会改到。
     *
     * @param notice 进入待生效以后要发的通知，只记在主的一条上；随行的一条上的标记清空
     * @return 改到了几行：两行是成了，零行是没有改到（状态已经变了，或者是提交人自己）
     */
    int approvePair(long pairId, Actor reviewer, LocalDateTime at, String comment, LocalDateTime effectiveAt,
            ParamNotice.Kind notice);

    /** 两条一起：待复核 → 已驳回。只有不是提交人自己的才会改到。返回改到了几行。 */
    int rejectPair(long pairId, Actor reviewer, LocalDateTime at, String comment);

    /** 两条一起：待复核 → 已撤回。只有提交人自己的才会改到。返回改到了几行。 */
    int withdrawPair(long pairId, Actor submitter, LocalDateTime at);

    /** 两条一起：待生效 → 已撤回（生效前撤销）。返回改到了几行。 */
    int cancelPair(long pairId, Actor by, LocalDateTime at, String reason);
}
