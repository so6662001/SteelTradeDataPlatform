package com.sdp.datagen.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 框架里的几块小积木：可重现的随机数、按名额打散、断点文件、限速、标识段。
 */
class CoreBuildingBlocksTest {

    // ------------------------------------------------------------ 随机数

    @Test
    void 随机数只由种子_用途_第几个_第几项决定() {
        GenRandom a = new GenRandom(42);
        GenRandom b = new GenRandom(42);
        // 先问哪个后问哪个，结果一样
        long late = a.bits("x", 1000, 3);
        assertThat(a.bits("x", 7, 0)).isEqualTo(b.bits("x", 7, 0));
        assertThat(b.bits("x", 1000, 3)).isEqualTo(late);
        // 这几个值钉住：算法不能悄悄变，变了以后同样的档位、种子、基准日期就造不出和以前一样的数据了。
        // 确实要改算法的时候，这里的数跟着改，并在汇报里写明“以前造的数据复现不出来了”
        GenRandom pinned = new GenRandom(20_260_101L);
        assertThat(pinned.bits("enterprise.size", 0, 0)).isEqualTo(1_991_695_906_018_673_184L);
        assertThat(pinned.bits("warehouse.city", 320_500, 0)).isEqualTo(-7_110_738_716_037_198_568L);
        assertThat(pinned.between("enterprise.joinedAt", 17, 0, 30, 209)).isEqualTo(77);
        assertThat(new GenRandom(1).bits("x", 7, 3)).isEqualTo(2_593_795_948_419_107_731L);

        assertThat(a.bits("x", 7, 0)).isNotEqualTo(a.bits("x", 8, 0)).isNotEqualTo(a.bits("x", 7, 1))
                .isNotEqualTo(a.bits("y", 7, 0)).isNotEqualTo(new GenRandom(43).bits("x", 7, 0));
    }

    @Test
    void 随机数落在要求的范围里_而且各个值都会出现() {
        GenRandom random = new GenRandom(1);
        Set<Integer> seen = new HashSet<>();
        for (int i = 0; i < 2_000; i++) {
            int value = random.between("range", i, 0, 3, 9);
            assertThat(value).isBetween(3, 9);
            seen.add(value);
            assertThat(random.below("range", i, 1, 5)).isBetween(0, 4);
        }
        assertThat(seen).containsExactlyInAnyOrder(3, 4, 5, 6, 7, 8, 9);
        assertThatThrownBy(() -> random.below("range", 0, 0, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------ 按名额打散

    @Test
    void 每一类的个数一个不差_而且不是按顺序排的() {
        long[] counts = {140, 50, 10};
        Allocation allocation = Allocation.of(counts, new GenRandom(7).bits("a", 0, 0));
        assertThat(allocation.size()).isEqualTo(200);
        int[] actual = new int[3];
        StringBuilder head = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            int type = allocation.classOf(i);
            actual[type]++;
            if (i < 140) {
                head.append(type);
            }
        }
        assertThat(actual).containsExactly(140, 50, 10);
        assertThat(head.toString()).as("前 140 个不全是第 0 类").contains("1");
        assertThatThrownBy(() -> allocation.classOf(200)).isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void 各种个数和各种种子下名额都对() {
        for (int size : new int[] {1, 2, 3, 7, 12, 97, 100, 1_000}) {
            for (long key : new long[] {0, 1, -1, 123_456_789L, Long.MIN_VALUE, Long.MAX_VALUE}) {
                long[] counts = {size / 2, size - size / 2 - size / 5, size / 5};
                Allocation allocation = Allocation.of(counts, key);
                long[] actual = new long[3];
                for (int i = 0; i < size; i++) {
                    actual[allocation.classOf(i)]++;
                }
                assertThat(actual).as("共 %d 个，种子 %d", size, key).containsExactly(counts);
            }
        }
        assertThat(Allocation.of(new long[] {0, 0}, 5).size()).isZero();
    }

    // ------------------------------------------------------------ 断点文件

    @Test
    void 断点写下去再读回来是一样的(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("sub/checkpoint.properties");
        assertThat(Checkpoint.read(file)).isEmpty();

        Checkpoint checkpoint = new Checkpoint("S", 20_260_101L, LocalDate.of(2026, 11, 30));
        for (int unit : new int[] {0, 1, 2, 3, 7, 9, 10, 11}) {
            checkpoint.markDone("enterprise", unit);
        }
        checkpoint.markDone("buyer", 0);
        checkpoint.write(file);
        assertThat(Files.readAllLines(file)).contains("profile=S", "seed=20260101", "asOf=2026-11-30",
                "done.enterprise=0-3,7,9-11", "done.buyer=0");

        Checkpoint read = Checkpoint.read(file).orElseThrow();
        assertThat(read.profile()).isEqualTo("S");
        assertThat(read.seed()).isEqualTo(20_260_101L);
        assertThat(read.asOf()).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(read.isDone("enterprise", 3)).isTrue();
        assertThat(read.isDone("enterprise", 4)).isFalse();
        assertThat(read.isDone("enterprise", 11)).isTrue();
        assertThat(read.isDone("warehouse", 0)).isFalse();
        assertThat(read.doneUnits("enterprise")).isEqualTo(8);
        assertThat(read.doneUnits("warehouse")).isZero();

        // 再写一次是覆盖，不留临时文件
        read.markDone("warehouse", 0);
        read.write(file);
        assertThat(Checkpoint.read(file).orElseThrow().isDone("warehouse", 0)).isTrue();
        try (var files = Files.list(file.getParent())) {
            assertThat(files.map(p -> p.getFileName().toString())).containsExactly("checkpoint.properties");
        }

        Checkpoint.delete(file);
        assertThat(Checkpoint.read(file)).isEmpty();
        Checkpoint.delete(file);
    }

    @Test
    void 造完的单元写成一段一段的_几百万个单元也只有几个字() {
        BitSet units = new BitSet();
        units.set(0, 8_000_000);
        assertThat(Checkpoint.ranges(units)).isEqualTo("0-7999999");
        assertThat(Checkpoint.parseRanges("0-7999999").cardinality()).isEqualTo(8_000_000);
        assertThat(Checkpoint.ranges(new BitSet())).isEmpty();
        assertThat(Checkpoint.parseRanges("").isEmpty()).isTrue();
        assertThat(Checkpoint.ranges(Checkpoint.parseRanges("5, 1-2,9"))).isEqualTo("1-2,5,9");
    }

    @Test
    void 断点文件的内容看不懂_说清楚怎么办(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("checkpoint.properties");
        Files.writeString(file, "profile=S\nseed=abc\nasOf=2026-11-30\n");
        assertThatThrownBy(() -> Checkpoint.read(file)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("看不懂").hasMessageContaining("clean");
    }

    // ------------------------------------------------------------ 限速

    @Test
    void 写得比限速快就等一等() {
        FakeClock clock = new FakeClock();
        Throttle throttle = new Throttle(1_000, clock);
        // 每秒 1,000 行：第一批 500 行马上放行，后面每一批都要等上一批“用完”它的半秒
        throttle.acquire(500);
        assertThat(clock.slept).isEmpty();
        throttle.acquire(500);
        throttle.acquire(500);
        assertThat(clock.slept).containsExactly(500_000_000L, 500_000_000L);
        // 歇了很久以后不会把欠的额度攒起来猛写
        clock.now += 10_000_000_000L;
        throttle.acquire(1_000);
        assertThat(clock.slept).hasSize(2);
        throttle.acquire(1);
        assertThat(clock.slept).hasSize(3).last().isEqualTo(1_000_000_000L);
    }

    @Test
    void 不限速就不等() {
        FakeClock clock = new FakeClock();
        Throttle throttle = new Throttle(0, clock);
        for (int i = 0; i < 100; i++) {
            throttle.acquire(1_000);
        }
        assertThat(clock.slept).isEmpty();
        assertThatThrownBy(() -> new Throttle(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    private static final class FakeClock implements Throttle.Sleeper {

        private long now = 1_000;
        private final List<Long> slept = new ArrayList<>();

        @Override
        public long nanoTime() {
            return now;
        }

        @Override
        public void sleepNanos(long nanos) {
            slept.add(nanos);
            now += nanos;
        }
    }

    // ------------------------------------------------------------ 标识段和选项

    @Test
    void 造数的标识段和种子_测试_真实数据都不重叠() {
        // 种子企业 9,200,001 起；自动化测试 9,500,000 至 9,599,999
        assertThat(GenIds.ENTERPRISE_MAX).isLessThan(9_200_001L);
        assertThat(GenIds.WAREHOUSE_MAX).isLessThan(9_200_001L);
        // 真实的标识是雪花：毫秒数左移 22 位，上线第一秒就超过 40 亿
        long firstSecondSnowflake = 1_000L << 22;
        assertThat(GenIds.eventIdMax()).isLessThan(firstSecondSnowflake);
        assertThat(GenIds.memberIdMax()).isLessThan(firstSecondSnowflake);
        assertThat(GenIds.aliasIdMax()).isLessThan(firstSecondSnowflake);
        // 种子的购买主体是 9,300,001 起，事件是 9,400,001 起；造数的归并关系、事件、别名标识都在 8 千万以上
        assertThat(GenIds.memberIdMin()).isGreaterThan(9_599_999L);
        assertThat(GenIds.eventIdMin()).isGreaterThan(9_599_999L);
        assertThat(GenIds.aliasIdMin()).isGreaterThan(9_599_999L);

        assertThat(GenIds.creditCode(8_000_001L)).isEqualTo("XXGEN00000" + "08000001").hasSize(18);
        assertThat(GenIds.eventId(8_000_001L, 4)).isEqualTo(800_000_104L);
        assertThat(GenIds.memberId(8_123_456L, 0)).isEqualTo(81_234_560L);
        assertThat(GenIds.aliasId(8_000_030L, 2)).isEqualTo(800_003_002L);
        assertThatThrownBy(() -> GenIds.eventId(8_000_001L, 100)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GenIds.memberId(8_000_001L, 10)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 每批不超过一千行_线程数和限速有范围() {
        assertThat(LoadOptions.DEFAULT).isEqualTo(new LoadOptions(500, 1, 0));
        assertThat(new LoadOptions(1_000, 16, 5_000).batchRows()).isEqualTo(1_000);
        assertThatThrownBy(() -> new LoadOptions(1_001, 1, 0)).hasMessageContaining("1 到 1000");
        assertThatThrownBy(() -> new LoadOptions(0, 1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LoadOptions(500, 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LoadOptions(500, 17, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LoadOptions(500, 1, -1)).isInstanceOf(IllegalArgumentException.class);
    }
}
