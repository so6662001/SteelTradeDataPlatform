package com.sdp.enterprise.status;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 状态变化和 PRD 08 第 8 节通知事件的对应关系。
 */
class SectorStatusNotifierTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 29, 10, 0);

    @Test
    void 暂停_申请退出_退出完成发池内企业状态异常_别的不发() {
        Set<SectorTransition> notified = EnumSet.noneOf(SectorTransition.class);
        for (SectorTransition transition : SectorTransition.values()) {
            SectorStatusNotifier.noticeOf(event(transition, StatusActorType.SYSTEM)).ifPresent(notice -> {
                assertThat(notice.type()).isEqualTo(SectorNotice.Type.POOL_ENTERPRISE_STATUS_ABNORMAL);
                assertThat(notice.status()).isEqualTo(transition.to());
                notified.add(transition);
            });
        }

        assertThat(notified).containsExactlyInAnyOrder(SectorTransition.PAUSE, SectorTransition.REQUEST_EXIT,
                SectorTransition.COMPLETE_EXIT);
    }

    @Test
    void 运营暂停和企业暂停发的是同一种通知() {
        assertThat(SectorStatusNotifier.noticeOf(event(SectorTransition.PAUSE, StatusActorType.OPERATOR)))
                .isEqualTo(SectorStatusNotifier.noticeOf(event(SectorTransition.PAUSE, StatusActorType.ENTERPRISE)));
    }

    @Test
    void 通知带着企业_状态_事件标识_交给每一个接收方() {
        List<SectorNotice> first = new ArrayList<>();
        List<SectorNotice> second = new ArrayList<>();
        SectorStatusNotifier notifier = new SectorStatusNotifier(() -> List.of(first::add, second::add));

        notifier.onSectorStatusChanged(event(SectorTransition.PAUSE, StatusActorType.ENTERPRISE));
        notifier.onSectorStatusChanged(event(SectorTransition.RESUME, StatusActorType.ENTERPRISE));

        assertThat(first).containsExactly(new SectorNotice(SectorNotice.Type.POOL_ENTERPRISE_STATUS_ABNORMAL,
                9_530_001L, SectorStatus.PAUSED, 77L, AT));
        assertThat(second).isEqualTo(first);
    }

    @Test
    void 只写日志的接收方不抛异常() {
        new SectorStatusNotifier.Logging().onSectorNotice(new SectorNotice(
                SectorNotice.Type.POOL_ENTERPRISE_STATUS_ABNORMAL, 9_530_001L, SectorStatus.EXITED, 77L, AT));
    }

    private static SectorStatusChangedEvent event(SectorTransition transition, StatusActorType actor) {
        return new SectorStatusChangedEvent(77L, 9_530_001L, transition, null, transition.to(), 2, AT, actor, null,
                null);
    }
}
