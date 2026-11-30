package com.sdp.datagen.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.sdp.common.app.SdpDatabase;
import com.sdp.datagen.core.GenTestSupport.MemoryStore;
import com.sdp.datagen.scale.ScaleProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * 灌入和清理的流程：分批、断点续造、重复执行、并发、行数核对、清理的顺序。不连数据库，落库的那一半放在内存里。
 */
class LoadAndCleanRunnerTest {

    private static final ScaleProfile PROFILE = ScaleProfile.custom("T", 40, 2, 3);
    private static final TableSpec PARENT = TableSpec.of(SdpDatabase.BIZ, "parent", "id", "text");
    private static final TableSpec CHILD = TableSpec.of(SdpDatabase.BIZ, "child", "id", "parent_id");
    private static final TableSpec OTHER = TableSpec.of(SdpDatabase.BIZ, "other", "id");

    /** 假的生成器：10 个单元，每个单元 250 行 parent、500 行 child。可以指定在哪个单元上失败。 */
    private static final class FakeGenerator implements DomainGenerator {

        static final int UNITS = 10;
        static final int PARENTS_PER_UNIT = 250;

        final Set<Integer> failingUnits = ConcurrentHashMap.newKeySet();
        final AtomicInteger generated = new AtomicInteger();
        long plannedParents = (long) UNITS * PARENTS_PER_UNIT;

        @Override
        public String name() {
            return "fake";
        }

        @Override
        public String title() {
            return "假的域";
        }

        @Override
        public List<TableSpec> tables() {
            return List.of(PARENT, CHILD);
        }

        @Override
        public List<TablePlan> plan(ScaleProfile profile) {
            return List.of(TablePlan.of(PARENT, plannedParents, "测试"),
                    TablePlan.of(CHILD, (long) UNITS * PARENTS_PER_UNIT * 2, "测试"));
        }

        @Override
        public int units(GenContext context) {
            return UNITS;
        }

        @Override
        public void generate(GenContext context, int unit, RowSink sink) {
            if (failingUnits.contains(unit)) {
                throw new IllegalStateException("第 " + unit + " 个单元故意失败");
            }
            List<Object[]> parents = new ArrayList<>();
            List<Object[]> children = new ArrayList<>();
            for (int i = 0; i < PARENTS_PER_UNIT; i++) {
                long id = (long) unit * PARENTS_PER_UNIT + i;
                parents.add(new Object[] {id, "p" + context.random().below("fake", id, 0, 1_000)});
                children.add(new Object[] {id * 2, id});
                children.add(new Object[] {id * 2 + 1, id});
            }
            sink.write(PARENT, parents);
            sink.write(CHILD, children);
            generated.incrementAndGet();
        }
    }

    private static class SecondGenerator implements DomainGenerator {

        @Override
        public String name() {
            return "second";
        }

        @Override
        public String title() {
            return "第二个域";
        }

        @Override
        public List<TableSpec> tables() {
            return List.of(OTHER);
        }

        @Override
        public List<TablePlan> plan(ScaleProfile profile) {
            return List.of(TablePlan.of(OTHER, 3, "测试"));
        }

        @Override
        public int units(GenContext context) {
            return 1;
        }

        @Override
        public void generate(GenContext context, int unit, RowSink sink) {
            sink.write(OTHER, List.of(new Object[] {1L}, new Object[] {2L}, new Object[] {3L}));
        }
    }

    private static Checkpoint newCheckpoint() {
        return new Checkpoint("T", 1, GenTestSupport.AS_OF);
    }

    @Test
    void 全部造完_行数和计划一致_每批不超过设定的行数_断点记全了() {
        FakeGenerator generator = new FakeGenerator();
        MemoryStore store = new MemoryStore();
        Checkpoint checkpoint = newCheckpoint();
        AtomicInteger saves = new AtomicInteger();

        LoadRunner.Result result = new LoadRunner(List.of(generator, new SecondGenerator()), store.asStores(),
                new LoadOptions(100, 1, 0)).run(GenTestSupport.context(PROFILE, 1), checkpoint,
                        saved -> saves.incrementAndGet());

        assertThat(result.consistent()).isTrue();
        assertThat(result.tables()).extracting(t -> t.table().name(), LoadRunner.TableResult::planned,
                LoadRunner.TableResult::submitted, LoadRunner.TableResult::inDatabase).containsExactly(
                        tuple("parent", 2_500L, 2_500L, 2_500L),
                        tuple("child", 5_000L, 5_000L, 5_000L),
                        tuple("other", 3L, 3L, 3L));
        assertThat(result.unitsRun()).isEqualTo(11);
        assertThat(result.unitsSkipped()).isZero();
        assertThat(result.submittedRows()).isEqualTo(7_503L);
        assertThat(store.batchSizes).allMatch(size -> size <= 100).contains(100, 50, 3);
        assertThat(checkpoint.doneUnits("fake")).isEqualTo(10);
        assertThat(checkpoint.doneUnits("second")).isEqualTo(1);
        assertThat(saves.get()).as("每个域做完至少存一次断点").isGreaterThanOrEqualTo(2);
    }

    @Test
    void 造到一半失败_断点记着造完的单元_再执行只补没造完的() {
        FakeGenerator generator = new FakeGenerator();
        generator.failingUnits.add(6);
        MemoryStore store = new MemoryStore();
        Checkpoint checkpoint = newCheckpoint();
        List<Checkpoint> saved = new ArrayList<>();
        LoadRunner runner = new LoadRunner(List.of(generator), store.asStores(), new LoadOptions(500, 1, 0));

        assertThatThrownBy(() -> runner.run(GenTestSupport.context(PROFILE, 1), checkpoint, saved::add))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("故意失败");
        assertThat(saved).as("失败的时候断点也存了").isNotEmpty();
        assertThat(checkpoint.doneUnits("fake")).isEqualTo(6);
        assertThat(checkpoint.isDone("fake", 5)).isTrue();
        assertThat(checkpoint.isDone("fake", 6)).isFalse();
        assertThat(store.countGenerated(PARENT)).isEqualTo(6 * 250L);

        generator.failingUnits.clear();
        generator.generated.set(0);
        LoadRunner.Result result = runner.run(GenTestSupport.context(PROFILE, 1), checkpoint, saved::add);
        assertThat(generator.generated.get()).as("只造了没造完的 4 个单元").isEqualTo(4);
        assertThat(result.unitsRun()).isEqualTo(4);
        assertThat(result.unitsSkipped()).isEqualTo(6);
        assertThat(result.consistent()).isTrue();
        assertThat(store.countGenerated(PARENT)).isEqualTo(2_500L);
        assertThat(store.countGenerated(CHILD)).isEqualTo(5_000L);
    }

    @Test
    void 全部造完以后再执行_什么都不会多_断点丢了重来一遍也一样() {
        FakeGenerator generator = new FakeGenerator();
        MemoryStore store = new MemoryStore();
        Checkpoint checkpoint = newCheckpoint();
        LoadRunner runner = new LoadRunner(List.of(generator), store.asStores(), LoadOptions.DEFAULT);
        runner.run(GenTestSupport.context(PROFILE, 1), checkpoint, saved -> { });
        List<String> before = GenTestSupport.text(new ArrayList<>(store.tables.get(PARENT).values()));

        // 断点还在：一个单元都不用造
        generator.generated.set(0);
        LoadRunner.Result again = runner.run(GenTestSupport.context(PROFILE, 1), checkpoint, saved -> { });
        assertThat(generator.generated.get()).isZero();
        assertThat(again.unitsSkipped()).isEqualTo(10);
        assertThat(again.submittedRows()).isZero();
        assertThat(again.consistent()).isTrue();

        // 断点丢了：全部重新造一遍，写的是同一批主键，已经有的行被跳过，库里一行不多、内容不变
        LoadRunner.Result redo = runner.run(GenTestSupport.context(PROFILE, 1), newCheckpoint(), saved -> { });
        assertThat(redo.unitsRun()).isEqualTo(10);
        assertThat(redo.submittedRows()).isEqualTo(7_500L);
        assertThat(redo.consistent()).isTrue();
        assertThat(store.countGenerated(PARENT)).isEqualTo(2_500L);
        assertThat(GenTestSupport.text(new ArrayList<>(store.tables.get(PARENT).values()))).isEqualTo(before);
    }

    @Test
    void 几个线程一起造_结果和一个线程造的一样() {
        MemoryStore single = new MemoryStore();
        new LoadRunner(List.of(new FakeGenerator()), single.asStores(), new LoadOptions(200, 1, 0))
                .run(GenTestSupport.context(PROFILE, 1), newCheckpoint(), saved -> { });
        MemoryStore parallel = new MemoryStore();
        Checkpoint checkpoint = newCheckpoint();
        LoadRunner.Result result = new LoadRunner(List.of(new FakeGenerator()), parallel.asStores(),
                new LoadOptions(200, 4, 0)).run(GenTestSupport.context(PROFILE, 1), checkpoint, saved -> { });

        assertThat(result.consistent()).isTrue();
        assertThat(checkpoint.doneUnits("fake")).isEqualTo(10);
        for (TableSpec table : List.of(PARENT, CHILD)) {
            assertThat(GenTestSupport.text(new ArrayList<>(parallel.tables.get(table).values())))
                    .containsExactlyInAnyOrderElementsOf(
                            GenTestSupport.text(new ArrayList<>(single.tables.get(table).values())));
        }
    }

    @Test
    void 几个线程一起造时有一个单元失败_造完的记下来_错误报出来() {
        FakeGenerator generator = new FakeGenerator();
        generator.failingUnits.add(3);
        Checkpoint checkpoint = newCheckpoint();
        MemoryStore store = new MemoryStore();
        LoadRunner runner = new LoadRunner(List.of(generator), store.asStores(), new LoadOptions(500, 4, 0));

        assertThatThrownBy(() -> runner.run(GenTestSupport.context(PROFILE, 1), checkpoint, saved -> { }))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("故意失败");
        assertThat(checkpoint.isDone("fake", 3)).isFalse();
        assertThat(store.countGenerated(PARENT)).isEqualTo(checkpoint.doneUnits("fake") * 250L);

        generator.failingUnits.clear();
        assertThat(runner.run(GenTestSupport.context(PROFILE, 1), checkpoint, saved -> { }).consistent()).isTrue();
        assertThat(store.countGenerated(PARENT)).isEqualTo(2_500L);
    }

    @Test
    void 库里的行数和计划的对不上_报出来() {
        FakeGenerator generator = new FakeGenerator();
        generator.plannedParents = 2_501;
        LoadRunner.Result result = new LoadRunner(List.of(generator), new MemoryStore().asStores(),
                LoadOptions.DEFAULT).run(GenTestSupport.context(PROFILE, 1), newCheckpoint(), saved -> { });
        assertThat(result.consistent()).isFalse();
        assertThat(result.tables().get(0).consistent()).isFalse();
        assertThat(result.tables().get(1).consistent()).isTrue();
    }

    @Test
    void 生成器写了没有声明的表_拦住() {
        DomainGenerator sloppy = new SecondGenerator() {
            @Override
            public void generate(GenContext context, int unit, RowSink sink) {
                sink.write(PARENT, List.<Object[]>of(new Object[] {1L, "x"}));
            }
        };
        assertThatThrownBy(() -> new LoadRunner(List.of(sloppy), new MemoryStore().asStores(), LoadOptions.DEFAULT)
                .run(GenTestSupport.context(PROFILE, 1), newCheckpoint(), saved -> { }))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("没有声明");
    }

    @Test
    void 清理_按相反的顺序一批一批删_删到一行不剩() {
        MemoryStore store = new MemoryStore();
        List<DomainGenerator> generators = List.of(new FakeGenerator(), new SecondGenerator());
        new LoadRunner(generators, store.asStores(), LoadOptions.DEFAULT).run(GenTestSupport.context(PROFILE, 1),
                newCheckpoint(), saved -> { });

        CleanRunner.Result result = new CleanRunner(generators, store.asStores(), new LoadOptions(300, 1, 0)).run();

        // 灌入的顺序是 parent、child、other；清理倒过来，引用别人的先删
        assertThat(store.deleteOrder).containsExactly("other", "child", "parent");
        assertThat(result.tables()).extracting(t -> t.table().name(), CleanRunner.TableResult::deleted,
                CleanRunner.TableResult::remaining).containsExactly(
                        tuple("other", 3L, 0L),
                        tuple("child", 5_000L, 0L),
                        tuple("parent", 2_500L, 0L));
        assertThat(result.deletedRows()).isEqualTo(7_503L);
        assertThat(result.clean()).isTrue();

        // 已经干净了再清一次，什么都不做，也不报错
        CleanRunner.Result again = new CleanRunner(generators, store.asStores(), LoadOptions.DEFAULT).run();
        assertThat(again.deletedRows()).isZero();
        assertThat(again.clean()).isTrue();
    }
}
