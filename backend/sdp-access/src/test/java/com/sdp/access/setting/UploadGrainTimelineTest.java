package com.sdp.access.setting;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.AccessEnv;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 粒度时间线只看生效业务日期：切换日的前一天、当天、后一天各取到哪个粒度（SM-10、DN-82、DN-84）。不连库。
 */
class UploadGrainTimelineTest {

    private static final LocalDate D1 = LocalDate.of(2026, 12, 10);
    private static final LocalDate D2 = LocalDate.of(2027, 1, 15);

    private static UploadGrainSwitch row(long id, UploadGrain from, UploadGrain to, LocalDate effective,
            UploadGrainSwitchStatus status) {
        LocalDateTime at = LocalDateTime.of(2026, 12, 1, 10, 0);
        return new UploadGrainSwitch(id, 9_640_001L, AccessEnv.PROD, "SRC-HQ", from, to, effective, status, 1L,
                "测试", at, null, null, null, null, at);
    }

    @Test
    void 没有切换过_哪天都是行级() {
        UploadGrainTimeline timeline = new UploadGrainTimeline(List.of());
        assertThat(timeline.grainAt(LocalDate.of(2020, 1, 1))).isEqualTo(UploadGrain.LINE);
        assertThat(timeline.grainAt(D2)).isEqualTo(UploadGrain.LINE);
        assertThat(timeline.inEffectAt(D1)).isEmpty();
        assertThat(timeline.pending()).isEmpty();
        assertThat(UploadGrain.INITIAL).isEqualTo(UploadGrain.LINE);
    }

    @Test
    void 切换日的前一天还是原粒度_当天和后一天是新粒度() {
        UploadGrainTimeline timeline = new UploadGrainTimeline(List.of(
                row(1, UploadGrain.LINE, UploadGrain.DAILY_SUMMARY, D1, UploadGrainSwitchStatus.ACTIVE)));
        assertThat(timeline.grainAt(D1.minusDays(1))).isEqualTo(UploadGrain.LINE);
        assertThat(timeline.grainAt(D1)).isEqualTo(UploadGrain.DAILY_SUMMARY);
        assertThat(timeline.grainAt(D1.plusDays(1))).isEqualTo(UploadGrain.DAILY_SUMMARY);
        assertThat(timeline.inEffectAt(D1.minusDays(1))).isEmpty();
        assertThat(timeline.inEffectAt(D1)).map(UploadGrainSwitch::switchId).contains(1L);
    }

    @Test
    void 还标着待生效的也按生效业务日期起作用_不等系统把它标成已生效() {
        UploadGrainTimeline timeline = new UploadGrainTimeline(List.of(
                row(1, UploadGrain.LINE, UploadGrain.DAILY_SUMMARY, D1, UploadGrainSwitchStatus.PENDING)));
        assertThat(timeline.grainAt(D1.minusDays(1))).isEqualTo(UploadGrain.LINE);
        assertThat(timeline.grainAt(D1)).isEqualTo(UploadGrain.DAILY_SUMMARY);
        assertThat(timeline.pending()).map(UploadGrainSwitch::switchId).contains(1L);
        assertThat(timeline.after(D1.minusDays(1))).hasSize(1);
        assertThat(timeline.after(D1)).isEmpty();
    }

    @Test
    void 取消了的不算() {
        UploadGrainTimeline timeline = new UploadGrainTimeline(List.of(
                row(1, UploadGrain.LINE, UploadGrain.DAILY_SUMMARY, D1, UploadGrainSwitchStatus.CANCELLED)));
        assertThat(timeline.grainAt(D1)).isEqualTo(UploadGrain.LINE);
        assertThat(timeline.grainAt(D1.plusDays(30))).isEqualTo(UploadGrain.LINE);
        assertThat(timeline.pending()).isEmpty();
        assertThat(timeline.after(D1.minusDays(5))).isEmpty();
    }

    @Test
    void 切过去又切回来_两个切换日前后各自对得上_顺序给乱了也一样() {
        UploadGrainTimeline timeline = new UploadGrainTimeline(List.of(
                row(3, UploadGrain.DAILY_SUMMARY, UploadGrain.LINE, D2, UploadGrainSwitchStatus.PENDING),
                row(2, UploadGrain.LINE, UploadGrain.DAILY_SUMMARY, D1.plusDays(3), UploadGrainSwitchStatus.CANCELLED),
                row(1, UploadGrain.LINE, UploadGrain.DAILY_SUMMARY, D1, UploadGrainSwitchStatus.ACTIVE)));
        assertThat(timeline.grainAt(D1.minusDays(1))).isEqualTo(UploadGrain.LINE);
        assertThat(timeline.grainAt(D1)).isEqualTo(UploadGrain.DAILY_SUMMARY);
        assertThat(timeline.grainAt(D2.minusDays(1))).isEqualTo(UploadGrain.DAILY_SUMMARY);
        assertThat(timeline.grainAt(D2)).isEqualTo(UploadGrain.LINE);
        assertThat(timeline.grainAt(D2.plusDays(1))).isEqualTo(UploadGrain.LINE);
        // 补传第一次切换以前的业务日期，仍然是原粒度
        assertThat(timeline.grainAt(LocalDate.of(2026, 6, 1))).isEqualTo(UploadGrain.LINE);
        assertThat(timeline.inEffectAt(D2.minusDays(1))).map(UploadGrainSwitch::switchId).contains(1L);
        assertThat(timeline.inEffectAt(D2)).map(UploadGrainSwitch::switchId).contains(3L);
    }

    @Test
    void 能不能撤销_待生效而且还没到生效业务日期() {
        UploadGrainSwitch pending = row(1, UploadGrain.LINE, UploadGrain.DAILY_SUMMARY, D1,
                UploadGrainSwitchStatus.PENDING);
        assertThat(pending.cancellable(D1.minusDays(1))).isTrue();
        assertThat(pending.cancellable(D1)).isFalse();
        assertThat(pending.cancellable(D1.plusDays(1))).isFalse();
        assertThat(row(2, UploadGrain.LINE, UploadGrain.DAILY_SUMMARY, D1, UploadGrainSwitchStatus.ACTIVE)
                .cancellable(D1.minusDays(1))).isFalse();
        assertThat(row(3, UploadGrain.LINE, UploadGrain.DAILY_SUMMARY, D1, UploadGrainSwitchStatus.CANCELLED)
                .cancellable(D1.minusDays(1))).isFalse();
    }
}
