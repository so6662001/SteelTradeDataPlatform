package com.sdp.enterprise.status;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 把板块状态的变化对应到 PRD 08 第 8 节的通知事件，统一从这里发出。
 *
 * <p>对应关系：暂停（企业或运营）、申请退出、退出完成，是 8.1 的“池内企业状态异常”。
 * 恢复、撤回退出、首次有效报送在第 8 节没有对应的通知，不发；准入通过和重新入驻的“准入审核结果”由准入流程发，不从状态变化发。
 */
public final class SectorStatusNotifier implements SectorStatusListener {

    private static final Logger log = LoggerFactory.getLogger(SectorStatusNotifier.class);

    private final Supplier<List<SectorNoticeListener>> listeners;

    public SectorStatusNotifier(Supplier<List<SectorNoticeListener>> listeners) {
        this.listeners = listeners;
    }

    /** 这个状态变化要发什么通知；不用发时为空。 */
    public static Optional<SectorNotice> noticeOf(SectorStatusChangedEvent event) {
        return switch (event.transition()) {
            case PAUSE, REQUEST_EXIT, COMPLETE_EXIT -> Optional.of(new SectorNotice(
                    SectorNotice.Type.POOL_ENTERPRISE_STATUS_ABNORMAL, event.enterpriseId(), event.toStatus(),
                    event.eventId(), event.occurredAt()));
            case ADMIT, READMIT, FIRST_VALID_REPORT, RESUME, WITHDRAW_EXIT -> Optional.empty();
        };
    }

    @Override
    public void onSectorStatusChanged(SectorStatusChangedEvent event) {
        noticeOf(event).ifPresent(notice -> {
            for (SectorNoticeListener listener : listeners.get()) {
                listener.onSectorNotice(notice);
            }
        });
    }

    /** 通知组件接进来以前用的实现：只写日志。 */
    public static final class Logging implements SectorNoticeListener {

        @Override
        public void onSectorNotice(SectorNotice notice) {
            log.info("通知（暂只记日志）：type={} enterpriseId={} status={} eventId={} occurredAt={}", notice.type(),
                    notice.enterpriseId(), notice.status(), notice.eventId(), notice.occurredAt());
        }
    }
}
