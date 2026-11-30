package com.sdp.access;

import com.sdp.access.persistence.biz.JdbcAccessCallLogStore;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 调用日志的写入入口：网关受理完的调用攒成一批交进来，这里成批写进 access_call_log。
 *
 * <p>给写入方（T-M2-02 的网关，或者替它落库的一方）的约定：
 * <ul>
 *   <li>攒批写，不要一次调用写一次库；一批不限行数，里面按一条语句 500 行、一个事务 1000 行分开提交；</li>
 *   <li>调用标识在受理时生成（雪花标识），同一批重写一遍主键冲突会报错，不会写出两份；</li>
 *   <li>只交技术信息：提示用错误码的固定文案，不带吨位、金额、客户名称、密钥；请求和响应的内容不交；</li>
 *   <li>太长的文字这里截断到列宽，不因为一条日志写不进去丢一整批。</li>
 * </ul>
 * 这个入口不查权限、不留痕：它是系统内部写技术日志，不是谁的操作。
 */
public class AccessCallLogWriter {

    static final int MAX_API = 64;
    static final int MAX_BATCH_NO = 64;
    static final int MAX_MESSAGE = 128;
    static final int MAX_HINTS = 128;
    static final int MAX_REQUEST_ID = 64;
    static final int MAX_SOURCE_SYSTEM = 32;

    private final JdbcAccessCallLogStore store;
    private final Clock clock;

    public AccessCallLogWriter(JdbcAccessCallLogStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    /** 写一批调用记录。 */
    public void write(List<AccessCallRecord> records) {
        LocalDateTime now = AccessTime.now(clock);
        List<JdbcAccessCallLogStore.Row> rows = new ArrayList<>(records.size());
        for (AccessCallRecord record : records) {
            rows.add(new JdbcAccessCallLogStore.Row(toLog(record), now));
        }
        store.insertAll(rows);
    }

    static AccessCallLog toLog(AccessCallRecord record) {
        List<String> hints = new ArrayList<>();
        int length = 0;
        for (String hint : record.hintCodes()) {
            String code = hint == null ? "" : hint.strip().replace(",", "");
            // 提示码放不下的就不要了，不留半截
            if (!code.isEmpty() && length + code.length() + (hints.isEmpty() ? 0 : 1) <= MAX_HINTS) {
                length += code.length() + (hints.isEmpty() ? 0 : 1);
                hints.add(code);
            }
        }
        return new AccessCallLog(record.enterpriseId(), record.env(), record.calledAt().toLocalDate(),
                record.callId(), record.appId(), limit(record.sourceSystem(), MAX_SOURCE_SYSTEM), record.calledAt(),
                limit(record.api(), MAX_API), record.batchNo() == null ? null : limit(record.batchNo(), MAX_BATCH_NO),
                record.rowCount(), record.httpStatus(), record.resultCode(),
                limit(record.resultMessage(), MAX_MESSAGE), record.success(), hints, Math.max(0, record.durationMs()),
                limit(record.requestId(), MAX_REQUEST_ID));
    }

    private static String limit(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max);
    }
}
