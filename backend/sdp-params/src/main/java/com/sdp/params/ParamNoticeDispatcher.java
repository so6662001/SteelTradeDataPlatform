package com.sdp.params;

import com.sdp.common.params.event.ParamNotice;
import com.sdp.common.params.event.ParamNoticeHandler;
import com.sdp.params.ParamChangeStore.PendingNotice;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 把变更单上记着“还没发”的通知发出去（PRD 08 第 8.3 节“参数变更待复核”，第 8.2 节“披露参数将调整”
 * “披露参数已调整（未提前公告）”“披露参数调整公告作废”）。
 *
 * <p>为什么不会丢：要发的通知是变更单上的一个标记，和状态在同一条语句里一起写（提交、复核通过、生效、撤销复核通过）
 * 或者一起清（驳回、撤回）。这里按标记找要发的，交给 {@link ParamNoticeHandler}，它正常返回了才清标记；
 * 中途出错、进程停了，标记还在，下一轮从头再发。所以是“至少发一次”，重复的由通知组件按幂等键去掉。
 * 撤销申请待复核的通知不占标记（那时候公告可能正排着队），看的是“撤销待复核并且这一次申请还没通知过”。
 *
 * <p>各种通知什么时候发：
 * <ul>
 *   <li>待复核、撤销申请待复核：只有一条，提交、申请撤销的那个请求里顺手就发（{@link #dispatchNow}），没发成再等定时任务；</li>
 *   <li>生效前公告：到了发出日（生效时间减提前天数）才发，由定时任务发（业务方 2026-12-01 确认，OQ-296）。
 *       动手发以前先在变更单上记下“开始发了”（{@link ParamChangeStore#startAnnouncement}）：从这一刻起算“发过公告”，
 *       之后撤销的要通知下游公告作废；记不上的（变更刚被撤销）不发；</li>
 *   <li>生效时通知（关闭了提前公告的变更）：标记在变更生效的同一条语句里写上，由定时任务发；</li>
 *   <li>公告作废：标记在撤销复核通过的同一条语句里写上（只有公告已经开始发了的才写），由定时任务发。</li>
 * </ul>
 * 后三种要一家一家通知全部下游企业，量大，不占操作人的那个请求，所以最多晚一个定时任务的间隔（默认 30 秒）。
 *
 * <p>公告开始发了以后、发完以前变更被撤销的：这一轮公告可能已经送到一部分下游，下一轮再发一条公告作废，两条都发。
 * 找到待复核的标记以后、交给接收方以前变更又被撤回了的，这条通知还是会发出去；它说的事在发的那一刻之前确实发生过。
 */
public final class ParamNoticeDispatcher {

    private static final Logger log = LoggerFactory.getLogger(ParamNoticeDispatcher.class);
    private static final int BATCH = 100;
    /** 公告作废的通知里，变更单上几项的名称用什么连起来。 */
    static final String NAME_SEPARATOR = "、";

    private final ParamChangeStore changes;
    private final ParamNoticeHandler handler;
    private final ParamClock clock;

    public ParamNoticeDispatcher(ParamChangeStore changes, ParamNoticeHandler handler, ParamClock clock) {
        this.changes = changes;
        this.handler = handler;
        this.clock = clock;
    }

    /**
     * 把现在该发的通知都发掉。一条出错不影响别的，下一轮再试。
     *
     * @return 这一轮发完了几条
     */
    public int dispatchPending() {
        int done = 0;
        for (PendingNotice pending : changes.findNoticePending(clock.now(), BATCH)) {
            try {
                if (dispatch(pending.change(), pending.kind())) {
                    done++;
                }
            } catch (RuntimeException e) {
                log.error("变更 {} 的{}通知没有发完，下一轮再试", pending.change().changeNo(), pending.kind().label(), e);
            }
        }
        return done;
    }

    /**
     * 马上发这条变更的某一种通知，不等定时任务。已经不该发这一种了（发过了、状态变了）就不动。
     * 发不成不抛异常：标记还在，定时任务会再试。只用于待复核、撤销申请待复核这两种只有一条的通知。
     */
    public void dispatchNow(long changeId, ParamNotice.Kind kind) {
        try {
            if (kind == ParamNotice.Kind.CANCEL_REVIEW_PENDING) {
                if (!changes.cancelNoticePending(changeId)) {
                    return;
                }
            } else {
                Optional<ParamNotice.Kind> pending = changes.noticePending(changeId);
                if (pending.isEmpty() || pending.get() != kind) {
                    return;
                }
            }
            Optional<ParamChange> change = changes.find(changeId);
            if (change.isPresent()) {
                dispatch(change.get(), kind);
            }
        } catch (RuntimeException e) {
            log.error("变更 {} 的{}通知没有当场发成，等定时任务再试", changeId, kind.label(), e);
        }
    }

    private boolean dispatch(ParamChange change, ParamNotice.Kind kind) {
        LocalDateTime now = clock.now();
        if (kind == ParamNotice.Kind.CANCEL_REVIEW_PENDING) {
            ParamCancelRequest request = change.cancelRequest();
            if (change.status() != ParamChangeStatus.CANCEL_REVIEW || request == null) {
                return false;
            }
            handler.handle(noticeOf(change, kind, change.objectName()));
            return changes.markCancelNotified(change.changeId(), request.appliedAt(), now);
        }
        if (kind == ParamNotice.Kind.ANNOUNCEMENT) {
            if (change.announceAt() != null && change.announceAt().isAfter(now)) {
                // 还没到发出日
                return false;
            }
            if (change.announceStartedAt() == null && !changes.startAnnouncement(change.changeId(), now)) {
                // 记不上“开始发了”：变更刚被撤销（公告作废，不发），或者别的实例抢先开始了（由它发）
                return false;
            }
        }
        handler.handle(noticeOf(change, kind, kind == ParamNotice.Kind.ANNOUNCE_VOID ? sheetNames(change)
                : change.objectName()));
        return changes.clearNotice(change.changeId(), kind, now);
    }

    /** 公告作废的通知要说原公告说的是哪一项：单项变更就是它的名称，一起改的变更单是各项的名称连起来。 */
    private String sheetNames(ParamChange change) {
        if (!change.paired()) {
            return change.objectName();
        }
        List<ParamChange> members = changes.findPair(change.pairId());
        if (members.isEmpty()) {
            return change.objectName();
        }
        return members.stream().map(ParamChange::objectName).collect(Collectors.joining(NAME_SEPARATOR));
    }

    /**
     * 这件事发生的时刻：待复核是提交的时刻；生效前公告是公告的发出日；撤销申请待复核是申请撤销的时刻；
     * 生效时通知是实际生效的时刻；公告作废是撤销复核通过的时刻。重发时都不变。
     */
    static ParamNotice noticeOf(ParamChange change, ParamNotice.Kind kind, String objectName) {
        LocalDateTime raisedAt = switch (kind) {
            case REVIEW_PENDING -> change.submittedAt();
            case ANNOUNCEMENT -> firstNonNull(change.announceAt(), change.reviewedAt(), change.submittedAt());
            case CANCEL_REVIEW_PENDING -> firstNonNull(
                    change.cancelRequest() == null ? null : change.cancelRequest().appliedAt(),
                    change.submittedAt());
            case EFFECTIVE_NOTICE -> firstNonNull(change.activatedAt(), change.effectiveAt(), change.submittedAt());
            case ANNOUNCE_VOID -> firstNonNull(change.withdrawnAt(), change.submittedAt());
        };
        return new ParamNotice(kind, change.changeId(), change.changeNo(), change.paramType(), change.objectKey(),
                objectName, change.effectiveAt(), raisedAt.toLocalDate(), raisedAt);
    }

    private static LocalDateTime firstNonNull(LocalDateTime... candidates) {
        for (LocalDateTime candidate : candidates) {
            if (candidate != null) {
                return candidate;
            }
        }
        throw new IllegalStateException("变更单上没有可用的时刻");
    }

    /** 没有别的接收方时用的：只写日志。业务后台里由接通知组件的实现替换。 */
    public static final class Logging implements ParamNoticeHandler {

        @Override
        public void handle(ParamNotice notice) {
            log.info("参数变更的通知（只记日志）：{} 申请编号 {}，{} {}，生效时间 {}", notice.kind().label(),
                    notice.changeNo(), notice.paramType(), notice.objectKey(), notice.effectiveAt());
        }
    }
}
