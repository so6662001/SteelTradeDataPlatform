package com.sdp.params;

import com.sdp.common.params.event.ParamNotice;
import com.sdp.common.params.event.ParamNoticeHandler;
import com.sdp.params.ParamChangeStore.PendingNotice;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 把变更单上记着“还没发”的通知发出去（PRD 08 第 8.3 节“参数变更待复核”、第 8.2 节“披露参数将调整”）。
 *
 * <p>为什么不会丢：要发的通知是变更单上的一个标记，和状态在同一条语句里一起写（提交、复核通过）或者一起清（驳回、撤回、
 * 生效前撤销）。这里按标记找要发的，交给 {@link ParamNoticeHandler}，它正常返回了才清标记；
 * 中途出错、进程停了，标记还在，下一轮从头再发。所以是“至少发一次”，重复的由通知组件按幂等键去掉。
 *
 * <p>待复核的通知只有一条，提交的那个请求里顺手就发（{@link #dispatchNow}），没发成再等定时任务。
 * 生效前公告要一家一家通知全部下游企业，量大，只由定时任务发，不占复核人的那个请求：
 * 所以公告比复核通过最多晚一个定时任务的间隔（默认 30 秒）。
 *
 * <p>找到标记以后、交给接收方以前，变更又被撤回了的，这条通知还是会发出去；它说的事在发的那一刻之前确实发生过。
 */
public final class ParamNoticeDispatcher {

    private static final Logger log = LoggerFactory.getLogger(ParamNoticeDispatcher.class);
    private static final int BATCH = 100;

    private final ParamChangeStore changes;
    private final ParamNoticeHandler handler;
    private final ParamClock clock;

    public ParamNoticeDispatcher(ParamChangeStore changes, ParamNoticeHandler handler, ParamClock clock) {
        this.changes = changes;
        this.handler = handler;
        this.clock = clock;
    }

    /**
     * 把现在记着没发的通知都发掉。一条出错不影响别的，下一轮再试。
     *
     * @return 这一轮发完了几条
     */
    public int dispatchPending() {
        int done = 0;
        for (PendingNotice pending : changes.findNoticePending(BATCH)) {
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
     * 马上发这条变更的某一种通知，不等定时任务。标记已经不是这一种了（发过了、状态变了）就不动。
     * 发不成不抛异常：标记还在，定时任务会再试。
     */
    public void dispatchNow(long changeId, ParamNotice.Kind kind) {
        try {
            Optional<ParamNotice.Kind> pending = changes.noticePending(changeId);
            if (pending.isEmpty() || pending.get() != kind) {
                return;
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
        handler.handle(noticeOf(change, kind));
        return changes.clearNotice(change.changeId(), kind, clock.now());
    }

    /** 发生日期：待复核是提交的那天；生效前公告是进入待生效的那天（复核通过的那天，不须复核的是提交的那天）。 */
    static ParamNotice noticeOf(ParamChange change, ParamNotice.Kind kind) {
        LocalDateTime raisedAt = kind == ParamNotice.Kind.ANNOUNCEMENT && change.reviewedAt() != null
                ? change.reviewedAt() : change.submittedAt();
        LocalDate raisedOn = raisedAt.toLocalDate();
        return new ParamNotice(kind, change.changeId(), change.changeNo(), change.paramType(), change.objectKey(),
                change.objectName(), change.effectiveAt(), raisedOn);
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
