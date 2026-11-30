package com.sdp.datagen.core;

import com.sdp.common.app.SdpDatabase;
import com.sdp.datagen.scale.ScaleProfile;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 灌数据：按清单里的顺序一个域一个域地造，每个域分成单元，造完一个单元记一个断点。
 * 全部造完以后，一张表一张表地数库里造数的行，和计划的行数对一遍。
 */
public final class LoadRunner {

    private static final Logger LOG = LoggerFactory.getLogger(LoadRunner.class);
    private static final long SAVE_INTERVAL_NANOS = Duration.ofSeconds(2).toNanos();

    /**
     * 一张表的结果。
     *
     * @param planned    计划多少行
     * @param submitted  这一次交给数据库多少行（已经有的行会被数据库跳过，所以重复执行时它比新增的行多）
     * @param inDatabase 做完以后库里造数的行有多少
     */
    public record TableResult(TableSpec table, long planned, long submitted, long inDatabase) {

        public boolean consistent() {
            return planned == inDatabase;
        }
    }

    /**
     * @param unitsRun     这一次造了多少个单元
     * @param unitsSkipped 断点里记着已经造完、这一次跳过的单元
     */
    public record Result(List<TableResult> tables, int unitsRun, int unitsSkipped, Duration elapsed) {

        public long submittedRows() {
            return tables.stream().mapToLong(TableResult::submitted).sum();
        }

        /** 每张表库里的行数都和计划的一样。 */
        public boolean consistent() {
            return tables.stream().allMatch(TableResult::consistent);
        }
    }

    private final List<DomainGenerator> generators;
    private final Function<SdpDatabase, GenStore> stores;
    private final LoadOptions options;

    /**
     * @param generators 要跑的生成器，被依赖的在前
     * @param stores     每个库落库的那一半
     */
    public LoadRunner(List<DomainGenerator> generators, Function<SdpDatabase, GenStore> stores, LoadOptions options) {
        this.generators = List.copyOf(generators);
        this.stores = stores;
        this.options = options;
    }

    /**
     * @param checkpoint 断点；造完一个单元就记进去
     * @param saver      把断点存下来的办法；隔几秒、每个域做完、出错时各调用一次
     */
    public Result run(GenContext context, Checkpoint checkpoint, Consumer<Checkpoint> saver) {
        long startedAt = System.nanoTime();
        Map<TableSpec, AtomicLong> submitted = new LinkedHashMap<>();
        for (DomainGenerator generator : generators) {
            generator.tables().forEach(table -> submitted.put(table, new AtomicLong()));
        }
        Throttle throttle = new Throttle(options.rowsPerSecond());
        RowSink sink = (table, rows) -> {
            AtomicLong counter = submitted.get(table);
            if (counter == null) {
                throw new IllegalStateException("生成器写了一张它没有声明的表：" + table.qualifiedName());
            }
            GenStore store = stores.apply(table.database());
            for (int from = 0; from < rows.size(); from += options.batchRows()) {
                List<Object[]> batch = rows.subList(from, Math.min(rows.size(), from + options.batchRows()));
                throttle.acquire(batch.size());
                store.insert(table, batch);
                counter.addAndGet(batch.size());
            }
        };

        int unitsRun = 0;
        int unitsSkipped = 0;
        for (DomainGenerator generator : generators) {
            int units = generator.units(context);
            List<Integer> pending = new ArrayList<>();
            for (int unit = 0; unit < units; unit++) {
                if (!checkpoint.isDone(generator.name(), unit)) {
                    pending.add(unit);
                }
            }
            LOG.info("{}（{}）：共 {} 个单元，已经造完 {} 个，这一次造 {} 个", generator.title(), generator.name(),
                    units, units - pending.size(), pending.size());
            try {
                runUnits(generator, context, pending, sink, checkpoint, saver);
            } finally {
                saver.accept(checkpoint);
            }
            unitsRun += pending.size();
            unitsSkipped += units - pending.size();
        }

        List<TableResult> tables = new ArrayList<>();
        ScaleProfile profile = context.profile();
        for (DomainGenerator generator : generators) {
            List<TableSpec> specs = generator.tables();
            List<TablePlan> plans = generator.plan(profile);
            for (int i = 0; i < specs.size(); i++) {
                TableSpec table = specs.get(i);
                tables.add(new TableResult(table, plans.get(i).rows(), submitted.get(table).get(),
                        stores.apply(table.database()).countGenerated(table)));
            }
        }
        return new Result(tables, unitsRun, unitsSkipped, Duration.ofNanos(System.nanoTime() - startedAt));
    }

    private void runUnits(DomainGenerator generator, GenContext context, List<Integer> pending, RowSink sink,
            Checkpoint checkpoint, Consumer<Checkpoint> saver) {
        if (pending.isEmpty()) {
            return;
        }
        AtomicLong lastSavedAt = new AtomicLong(System.nanoTime());
        Runnable afterUnit = () -> {
            long now = System.nanoTime();
            long last = lastSavedAt.get();
            if (now - last >= SAVE_INTERVAL_NANOS && lastSavedAt.compareAndSet(last, now)) {
                saver.accept(checkpoint);
            }
        };
        if (options.threads() == 1 || pending.size() == 1) {
            for (int unit : pending) {
                generator.generate(context, unit, sink);
                checkpoint.markDone(generator.name(), unit);
                afterUnit.run();
            }
            return;
        }
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(options.threads(), pending.size()));
        try {
            ExecutorCompletionService<Integer> completion = new ExecutorCompletionService<>(pool);
            // 有一个单元失败了，还没开始的单元就不做了；已经在做的让它做完
            AtomicBoolean failed = new AtomicBoolean();
            for (int unit : pending) {
                completion.submit(() -> {
                    if (failed.get()) {
                        return null;
                    }
                    try {
                        generator.generate(context, unit, sink);
                    } catch (RuntimeException | Error e) {
                        failed.set(true);
                        throw e;
                    }
                    return unit;
                });
            }
            RuntimeException failure = null;
            for (int i = 0; i < pending.size(); i++) {
                try {
                    Integer unit = completion.take().get();
                    if (unit != null) {
                        checkpoint.markDone(generator.name(), unit);
                        afterUnit.run();
                    }
                } catch (ExecutionException e) {
                    if (failure == null) {
                        failure = e.getCause() instanceof RuntimeException runtime ? runtime
                                : new IllegalStateException(e.getCause());
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("造数被打断", e);
                }
            }
            if (failure != null) {
                throw failure;
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
