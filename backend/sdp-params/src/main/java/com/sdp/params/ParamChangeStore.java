package com.sdp.params;

import com.sdp.common.paging.KeysetPage;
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

    /** 新建一条变更（待复核，或者不须复核的直接待生效）。 */
    void insert(ParamChange change);

    Optional<ParamChange> find(long changeId);

    /** 这个对象在途的那一条。 */
    Optional<ParamChange> findInFlight(String paramType, String objectKey);

    /** 这个类型下面全部在途的变更。 */
    List<ParamChange> findInFlightOfType(String paramType);

    /** 申请编号以 prefix 开头的有多少条，用来定当日的序号。 */
    int countByNoPrefix(String prefix);

    /** 待复核 → 待生效。只有不是提交人自己的才会改到。 */
    boolean approve(long changeId, Actor reviewer, LocalDateTime at, String comment, LocalDateTime effectiveAt);

    /** 待复核 → 已驳回。只有不是提交人自己的才会改到。 */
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

    /** 变更记录，新的在前，键集分页。 */
    KeysetPage<ParamChange> list(Filter filter, String cursor, int pageSize);

    /** 这个对象生效过的版本（已生效、已被取代），新的在前。 */
    List<ParamChange> versions(String paramType, String objectKey);
}
