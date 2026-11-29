package com.sdp.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.RecordComponent;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class AuditDigestTest {

    private static final String PREV = "ab".repeat(32);

    @Test
    void 同样的内容算出同样的摘要_是64位十六进制() {
        String first = AuditDigest.of(AuditTestKit.sampleLogRow(1), 5L, 1L, AuditDigest.GENESIS);
        String second = AuditDigest.of(AuditTestKit.sampleLogRow(1), 5L, 1L, AuditDigest.GENESIS);

        assertThat(first).isEqualTo(second).matches("[0-9a-f]{64}");
    }

    @Test
    void 链标识_序号_上一行摘要变了_摘要都变() {
        AuditRow row = AuditTestKit.sampleLogRow(1);
        String base = AuditDigest.of(row, 5L, 2L, PREV);

        assertThat(AuditDigest.of(row, 6L, 2L, PREV)).isNotEqualTo(base);
        assertThat(AuditDigest.of(row, 5L, 3L, PREV)).isNotEqualTo(base);
        assertThat(AuditDigest.of(row, 5L, 2L, AuditDigest.GENESIS)).isNotEqualTo(base);
    }

    /** 逐个改操作审计行的每一项：哪一项没有算进摘要，改了它摘要不变，这里就会失败。 */
    @Test
    void 操作审计行的每一项都算进了摘要() throws Exception {
        AuditRow base = AuditTestKit.sampleLogRow(1);
        String baseDigest = AuditDigest.of(base, 5L, 2L, PREV);
        RecordComponent[] components = AuditRow.class.getRecordComponents();

        for (int i = 0; i < components.length; i++) {
            Object[] values = valuesOf(base, components);
            values[i] = changed(values[i], components[i].getType());
            AuditRow altered = (AuditRow) AuditRow.class.getDeclaredConstructors()[0].newInstance(values);

            assertThat(AuditDigest.of(altered, 5L, 2L, PREV)).as("改了 " + components[i].getName())
                    .isNotEqualTo(baseDigest);
        }
    }

    @Test
    void 查询审计行的每一项都算进了摘要() throws Exception {
        QueryAuditRow base = AuditTestKit.sampleQueryRow(1);
        String baseDigest = AuditDigest.of(base, 5L, 2L, PREV);
        RecordComponent[] components = QueryAuditRow.class.getRecordComponents();

        for (int i = 0; i < components.length; i++) {
            Object[] values = valuesOf(base, components);
            values[i] = changed(values[i], components[i].getType());
            QueryAuditRow altered = (QueryAuditRow) QueryAuditRow.class.getDeclaredConstructors()[0]
                    .newInstance(values);

            assertThat(AuditDigest.of(altered, 5L, 2L, PREV)).as("改了 " + components[i].getName())
                    .isNotEqualTo(baseDigest);
        }
    }

    @Test
    void 空和空串不一样_相邻两项的内容挪一挪也不一样() throws Exception {
        AuditRow base = AuditTestKit.sampleLogRow(1);
        AuditRow nullReason = with(base, "failureReason", null);
        AuditRow emptyReason = with(base, "failureReason", "");
        AuditRow shiftedA = with(with(base, "summary", "ab"), "reason", "c");
        AuditRow shiftedB = with(with(base, "summary", "a"), "reason", "bc");

        assertThat(AuditDigest.of(nullReason, 5L, 2L, PREV)).isNotEqualTo(AuditDigest.of(emptyReason, 5L, 2L, PREV));
        assertThat(AuditDigest.of(shiftedA, 5L, 2L, PREV)).isNotEqualTo(AuditDigest.of(shiftedB, 5L, 2L, PREV));
    }

    @Test
    void 两张表的摘要不会串() {
        // 就算两张表某一行的各项碰巧一样，表名也算进了摘要
        assertThat(AuditDigest.of(AuditTestKit.sampleLogRow(1), 5L, 1L, PREV))
                .isNotEqualTo(AuditDigest.of(AuditTestKit.sampleQueryRow(1), 5L, 1L, PREV));
    }

    @Test
    void 读回来的行_内容没动对得上_动过对不上() throws Exception {
        AuditRow row = AuditTestKit.sampleLogRow(1);
        ChainStamp stamp = new ChainStamp(5L, 1L, AuditDigest.GENESIS,
                AuditDigest.of(row, 5L, 1L, AuditDigest.GENESIS), AuditDigest.VERSION);

        assertThat(AuditDigest.matchesLog(new Stamped<>(row, stamp))).isTrue();
        assertThat(AuditDigest.matchesLog(new Stamped<>(with(row, "outcome", "FAILURE"), stamp))).isFalse();
        assertThat(AuditDigest.matchesLog(new Stamped<>(with(row, "afterValue", "{\"k\":\"7\"}"), stamp))).isFalse();
        assertThat(AuditDigest.matchesLog(new Stamped<>(row,
                new ChainStamp(5L, 1L, AuditDigest.GENESIS, stamp.rowDigest(), 99)))).isFalse();

        QueryAuditRow query = AuditTestKit.sampleQueryRow(2);
        ChainStamp queryStamp = new ChainStamp(6L, 1L, AuditDigest.GENESIS,
                AuditDigest.of(query, 6L, 1L, AuditDigest.GENESIS), AuditDigest.VERSION);
        assertThat(AuditDigest.matchesQuery(new Stamped<>(query, queryStamp))).isTrue();
        assertThat(AuditDigest.matchesQuery(new Stamped<>(AuditTestKit.sampleQueryRow(3), queryStamp))).isFalse();
    }

    @Test
    void 链连续时没有断点_缺行_换了上一行摘要_混进别的链都查得出() {
        List<ChainStamp> chain = chain(5L, 4);

        assertThat(AuditDigest.firstBreak(chain)).isEmpty();
        assertThat(AuditDigest.firstBreak(chain.subList(1, 4))).as("从中间开始的一段也算连续").isEmpty();

        List<ChainStamp> missing = new ArrayList<>(chain);
        missing.remove(2);
        assertThat(AuditDigest.firstBreak(missing)).hasValueSatisfying(text -> assertThat(text).contains("缺行"));

        List<ChainStamp> relinked = new ArrayList<>(chain);
        ChainStamp third = relinked.get(2);
        relinked.set(2, new ChainStamp(5L, 3L, "ff".repeat(32), third.rowDigest(), 1));
        assertThat(AuditDigest.firstBreak(relinked)).hasValueSatisfying(text -> assertThat(text).contains("对不上"));

        List<ChainStamp> mixed = new ArrayList<>(chain);
        mixed.add(chain(6L, 1).get(0));
        assertThat(AuditDigest.firstBreak(mixed)).hasValueSatisfying(text -> assertThat(text).contains("不是同一条链"));

        ChainStamp badFirst = new ChainStamp(5L, 1L, "ff".repeat(32), "aa".repeat(32), 1);
        assertThat(AuditDigest.firstBreak(List.of(badFirst))).isPresent();
    }

    private static List<ChainStamp> chain(long chainId, int length) {
        List<ChainStamp> stamps = new ArrayList<>();
        String previous = AuditDigest.GENESIS;
        for (int seq = 1; seq <= length; seq++) {
            String digest = AuditDigest.of(AuditTestKit.sampleLogRow(seq), chainId, seq, previous);
            stamps.add(new ChainStamp(chainId, seq, previous, digest, AuditDigest.VERSION));
            previous = digest;
        }
        return stamps;
    }

    private static Object[] valuesOf(Object record, RecordComponent[] components) throws Exception {
        Object[] values = new Object[components.length];
        for (int i = 0; i < components.length; i++) {
            values[i] = components[i].getAccessor().invoke(record);
        }
        return values;
    }

    private static AuditRow with(AuditRow row, String name, Object value) throws Exception {
        RecordComponent[] components = AuditRow.class.getRecordComponents();
        Object[] values = valuesOf(row, components);
        for (int i = 0; i < components.length; i++) {
            if (components[i].getName().equals(name)) {
                values[i] = value;
            }
        }
        return (AuditRow) AuditRow.class.getDeclaredConstructors()[0].newInstance(values);
    }

    private static Object changed(Object value, Class<?> type) {
        if (type == long.class) {
            return (Long) value + 1;
        }
        if (type == int.class) {
            return (Integer) value + 1;
        }
        if (type == boolean.class) {
            return !(Boolean) value;
        }
        if (type == Integer.class) {
            return value == null ? 1 : (Integer) value + 1;
        }
        if (type == LocalDate.class) {
            return ((LocalDate) value).plusDays(1);
        }
        if (type == LocalDateTime.class) {
            return ((LocalDateTime) value).plusNanos(1_000_000);
        }
        return value == null ? "x" : value + "x";
    }
}
