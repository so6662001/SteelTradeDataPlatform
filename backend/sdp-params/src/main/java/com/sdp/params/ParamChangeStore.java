package com.sdp.params;

import com.sdp.common.paging.KeysetPage;
import com.sdp.common.params.event.ParamNotice;
import java.time.LocalDateTime;
import java.util.ArrayList;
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
     * <p>“撤销待复核”的变更仍排在待生效的变更里（需求文档 21.19）：按“待生效”筛的时候把它一起带出来；
     * 按“撤销待复核”筛只出它自己。
     *
     * @param paramTypes      只看这些变更类型；不能为空集合
     * @param objectKey       只看这个对象；为 null 不限
     * @param status          只看这个状态；为 null 不限
     * @param submitterId     只看这个人提交的；为 null 不限
     * @param notSubmitterId  不看这个人提交的；为 null 不限
     * @param toReviewBy      只看等这个人复核的：待复核并且不是他提交的，或者撤销待复核并且不是他申请撤销的。
     *                        为 null 不限；给了它就不再看 notSubmitterId，status 只能是 null（两种都要）、待复核、撤销待复核
     */
    record Filter(Set<String> paramTypes, String objectKey, ParamChangeStatus status, Long submitterId,
            Long notSubmitterId, Long toReviewBy) {

        public Filter(Set<String> paramTypes, String objectKey, ParamChangeStatus status, Long submitterId,
                Long notSubmitterId) {
            this(paramTypes, objectKey, status, submitterId, notSubmitterId, null);
        }

        /**
         * 这个筛选条件拆成按状态的几种情形，命中任何一种的行都算；不限状态时只有一种、状态为 null。
         * 一种都没有（等人复核的里面筛别的状态）就是什么都查不到。
         */
        public List<StatusCase> statusCases() {
            List<StatusCase> cases = new ArrayList<>();
            if (toReviewBy != null) {
                if (status == null || status == ParamChangeStatus.IN_REVIEW) {
                    cases.add(new StatusCase(ParamChangeStatus.IN_REVIEW, toReviewBy, null));
                }
                if (status == null || status == ParamChangeStatus.CANCEL_REVIEW) {
                    cases.add(new StatusCase(ParamChangeStatus.CANCEL_REVIEW, null, toReviewBy));
                }
            } else if (status == ParamChangeStatus.PENDING_EFFECTIVE) {
                cases.add(new StatusCase(ParamChangeStatus.PENDING_EFFECTIVE, notSubmitterId, null));
                cases.add(new StatusCase(ParamChangeStatus.CANCEL_REVIEW, notSubmitterId, null));
            } else {
                cases.add(new StatusCase(status, notSubmitterId, null));
            }
            return cases;
        }
    }

    /**
     * 列表筛选里按状态的一种情形。
     *
     * @param status               状态；为 null 不限
     * @param notSubmitterId       不看这个人提交的；为 null 不限
     * @param notCancelApplicantId 不看这个人申请撤销的；为 null 不限
     */
    record StatusCase(ParamChangeStatus status, Long notSubmitterId, Long notCancelApplicantId) {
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

    /** 以 prefix 开头的申请编号用掉了多少个，用来定当日的序号。一起改的变更单几行共用一个编号，只算一个。 */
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

    /** 待复核 → 已驳回。只有不是提交人自己的才会改到。没发出去的通知作废（驳回、撤回都是）。 */
    boolean reject(long changeId, Actor reviewer, LocalDateTime at, String comment);

    /** 待复核 → 已撤回。只有提交人自己的才会改到。 */
    boolean withdraw(long changeId, Actor submitter, LocalDateTime at);

    /**
     * 待生效 → 已撤回：不须复核的变更一个人就能在生效前撤销。
     * 公告已经开始发了的，同一条语句里记上“公告作废”的通知；还没发的，排着的公告就此作废，不通知下游。
     */
    boolean cancel(long changeId, Actor by, LocalDateTime at, String reason);

    /**
     * 待生效 → 撤销待复核：记下谁在什么时候为什么申请撤销，上一次申请留下的复核结果清掉。
     * 排着队还没到发出日的公告不动：变更仍会按原定时间生效，公告到了发出日照发。
     */
    boolean requestCancel(long changeId, Actor applicant, LocalDateTime at, String reason);

    /**
     * 撤销待复核 → 已撤回。只有不是申请撤销的人自己的才会改到。撤回人、撤回原因记成申请撤销的人和他填的原因。
     * 公告已经开始发了的，同一条语句里记上“公告作废”的通知；还没发的，排着的公告就此作废，不通知下游。
     */
    boolean approveCancel(long changeId, Actor reviewer, LocalDateTime at, String comment);

    /** 撤销待复核 → 待生效。只有不是申请撤销的人自己的才会改到。生效时间不变。 */
    boolean rejectCancel(long changeId, Actor reviewer, LocalDateTime at, String comment);

    /**
     * 待生效或撤销待复核 → 已生效。只有状态还是 from、生效时间已经到了的才会改到。
     * 从撤销待复核生效的，同一条语句里把撤销申请关掉（{@link ParamCancelStatus#CLOSED}）。
     *
     * @param from   现在的状态，只能是待生效或撤销待复核
     * @param notice 生效以后要发的通知（关闭了提前公告的是“生效时通知”）；没有要发的为 null，原来的标记不动
     */
    boolean activate(long changeId, ParamChangeStatus from, LocalDateTime now, int versionNo,
            ParamNotice.Kind notice);

    /** 待生效 → 已生效，之后没有通知要发。 */
    default boolean activate(long changeId, LocalDateTime now, int versionNo) {
        return activate(changeId, ParamChangeStatus.PENDING_EFFECTIVE, now, versionNo, null);
    }

    /** 已生效 → 已被取代：这个对象除了 byChangeId 以外还在“已生效”的行。返回改了几行。 */
    int supersede(String paramType, String objectKey, long byChangeId, LocalDateTime at);

    /** 待生效、撤销待复核并且生效时间已经到了的变更，先到的在前。 */
    List<ParamChange> findDue(LocalDateTime now, int limit);

    /**
     * 现在该发的通知，每一种最多 limit 条。记着“生效前公告”的要到了发出日才算该发；
     * 撤销待复核、还没通知过复核人的也在里面（{@link ParamNotice.Kind#CANCEL_REVIEW_PENDING}）。
     */
    List<PendingNotice> findNoticePending(LocalDateTime now, int limit);

    /** 这条变更记在标记上还没有发出去的通知；没有为空。不含撤销申请待复核的通知。 */
    Optional<ParamNotice.Kind> noticePending(long changeId);

    /** 这条变更是不是撤销待复核、并且这一次申请还没有通知过复核人。 */
    boolean cancelNoticePending(long changeId);

    /**
     * 公告开始往外发：记下开始的时刻。从这一刻起这条变更算“发过公告”。只有标记还是生效前公告、
     * 还没有开始过的才会改到；改不到说明已经开始过（上一轮没发完），或者变更刚被撤销、公告作废了。
     */
    boolean startAnnouncement(long changeId, LocalDateTime at);

    /**
     * 通知发完了，清掉标记。只有标记还是 kind 的才会改到：中间状态变了、标记换成了另一种通知的不动。
     * 生效前公告发完的同时记下发完的时刻。撤销申请待复核的通知不走这里，走 {@link #markCancelNotified}。
     */
    boolean clearNotice(long changeId, ParamNotice.Kind kind, LocalDateTime at);

    /**
     * 撤销申请待复核的通知发完了，记在撤销申请上。只有还是撤销待复核、还是 appliedAt 那一次申请、
     * 还没有记过的才会改到：中间被驳回又重新申请了的是另一次申请，要另发一条。
     */
    boolean markCancelNotified(long changeId, LocalDateTime appliedAt, LocalDateTime at);

    /** 变更记录，新的在前，键集分页。 */
    KeysetPage<ParamChange> list(Filter filter, String cursor, int pageSize);

    /** 这个对象生效过的版本（已生效、已被取代），新的在前。 */
    List<ParamChange> versions(String paramType, String objectKey);

    // ---------------------------------------------------------------- 一起改（一张变更单两条或三条变更）

    /**
     * 新建一张“一起改”的变更单：几条变更（都是待复核）在一条语句里写进去，要么都在、要么都不在。
     * 各条占各的在途键，任何一条撞上已有的在途变更，都不写。几条的申请编号是同一个，只有主的一条占着编号。
     *
     * @param lead       主的一条；它的 pairId 是它自己的变更标识
     * @param companions 随行的一条或两条；pairId 是主的一条的变更标识，申请编号和主的一条一样
     * @param notice     建出来就要发的通知，只记在主的一条上；没有要发的为 null
     */
    void insertPair(ParamChange lead, List<ParamChange> companions, ParamNotice.Kind notice);

    /** 一张变更单各行之间应当有的关系。各个实现写进去以前都先查这一遍。 */
    static void requirePair(ParamChange lead, List<ParamChange> companions) {
        if (!lead.pairLead() || companions.isEmpty() || companions.size() > 2) {
            throw new IllegalArgumentException("一张变更单是主的一条加随行的一条或两条");
        }
        for (ParamChange companion : companions) {
            if (companion.pairId() == null || companion.pairId() != lead.changeId()
                    || companion.changeId() == lead.changeId()) {
                throw new IllegalArgumentException("各条变更的 pairId 都要是主的一条的变更标识");
            }
            if (!companion.changeNo().equals(lead.changeNo())) {
                throw new IllegalArgumentException("一张变更单只有一个申请编号");
            }
        }
    }

    /** 一张“一起改”的变更单的各条变更，主的一条在前，其余按变更标识。没有这张变更单时为空。 */
    List<ParamChange> findPair(long pairId);

    /**
     * 整张单：待复核 → 待生效。一条语句改各行，只有不是提交人自己的才会改到。
     *
     * @param notice 进入待生效以后要发的通知，只记在主的一条上；随行的各条上的标记清空
     * @return 改到了几行：和变更单的行数一样是成了，零行是没有改到（状态已经变了，或者是提交人自己）
     */
    int approvePair(long pairId, Actor reviewer, LocalDateTime at, String comment, LocalDateTime effectiveAt,
            ParamNotice.Kind notice);

    /** 整张单：待复核 → 已驳回。只有不是提交人自己的才会改到。返回改到了几行。 */
    int rejectPair(long pairId, Actor reviewer, LocalDateTime at, String comment);

    /** 整张单：待复核 → 已撤回。只有提交人自己的才会改到。返回改到了几行。 */
    int withdrawPair(long pairId, Actor submitter, LocalDateTime at);

    /** 整张单：待生效 → 撤销待复核。返回改到了几行。 */
    int requestCancelPair(long pairId, Actor applicant, LocalDateTime at, String reason);

    /** 整张单：撤销待复核 → 已撤回。只有不是申请撤销的人自己的才会改到。公告作废的通知只记在主的一条上。返回改到了几行。 */
    int approveCancelPair(long pairId, Actor reviewer, LocalDateTime at, String comment);

    /** 整张单：撤销待复核 → 待生效。只有不是申请撤销的人自己的才会改到。返回改到了几行。 */
    int rejectCancelPair(long pairId, Actor reviewer, LocalDateTime at, String comment);
}
