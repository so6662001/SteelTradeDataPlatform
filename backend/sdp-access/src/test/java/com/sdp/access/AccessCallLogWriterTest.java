package com.sdp.access;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 调用记录变成一行日志：调用日期、成功与否怎么来，太长的怎么截。
 */
class AccessCallLogWriterTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 23, 9, 12, 7);

    private static AccessCallRecord record(int resultCode, String message, List<String> hints) {
        return new AccessCallRecord(88001L, 9615001L, AccessEnv.PROD, 501L, "ERP-NC", AT, "POST /sales/batch",
                "B20261123-0007", 120, resultCode == 0 ? 200 : 401, resultCode, message, hints, 86, "req-1");
    }

    @Test
    void 调用日期取调用时间的那一天_错误码是零才算成功() {
        AccessCallLog ok = AccessCallLogWriter.toLog(record(0, "成功", List.of("PRICE_DROPPED")));
        assertThat(ok.callDate()).isEqualTo(LocalDate.of(2026, 11, 23));
        assertThat(ok.success()).isTrue();
        assertThat(ok.hintCodes()).containsExactly("PRICE_DROPPED");
        assertThat(ok.rowCount()).isEqualTo(120);

        AccessCallLog failed = AccessCallLogWriter.toLog(record(1002, "签名错误", List.of()));
        assertThat(failed.success()).isFalse();
        assertThat(failed.httpStatus()).isEqualTo(401);
        assertThat(failed.resultCode()).isEqualTo(1002);
    }

    @Test
    void 没有的项_提示和追踪号写空串_批次号和条数留空() {
        AccessCallLog log = AccessCallLogWriter.toLog(new AccessCallRecord(1L, 9615001L, AccessEnv.SANDBOX, 501L,
                "ERP-NC", AT, "GET /ping", null, null, 200, 0, null, null, -5, null));
        assertThat(log.resultMessage()).isEmpty();
        assertThat(log.requestId()).isEmpty();
        assertThat(log.batchNo()).isNull();
        assertThat(log.rowCount()).isNull();
        assertThat(log.hintCodes()).isEmpty();
        assertThat(log.durationMs()).as("耗时不会是负的").isZero();
    }

    @Test
    void 太长的截到列宽() {
        AccessCallLog log = AccessCallLogWriter.toLog(new AccessCallRecord(1L, 9615001L, AccessEnv.PROD, 501L,
                "S".repeat(40), AT, "A".repeat(80), "B".repeat(80), 1, 400, 2001, "提".repeat(200), List.of(), 1,
                "R".repeat(80)));
        assertThat(log.sourceSystem()).hasSize(32);
        assertThat(log.api()).hasSize(64);
        assertThat(log.batchNo()).hasSize(64);
        assertThat(log.resultMessage()).hasSize(128);
        assertThat(log.requestId()).hasSize(64);
    }

    @Test
    void 提示码_去掉空的和逗号_放不下的整个不要() {
        List<String> hints = new ArrayList<>(List.of(" PRICE_DROPPED ", "", "A,B"));
        hints.add(null);
        for (int i = 0; i < 20; i++) {
            hints.add("HINT_CODE_" + i);
        }
        AccessCallLog log = AccessCallLogWriter.toLog(record(0, "成功", hints));
        assertThat(log.hintCodes()).startsWith("PRICE_DROPPED", "AB", "HINT_CODE_0");
        assertThat(String.join(",", log.hintCodes()).length()).isLessThanOrEqualTo(128);
        assertThat(log.hintCodes()).allSatisfy(code -> assertThat(code).doesNotContain(",").isNotBlank());
        assertThat(log.hintCodes().size()).isLessThan(22);
    }
}
