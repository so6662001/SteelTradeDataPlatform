package com.sdp.datagen.core;

import com.sdp.common.app.SdpDatabase;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 清理：把造数工具造的行删掉。按和灌入相反的顺序一张表一张表地删（引用别人的表先删），
 * 每张表一批一批地删到删不出来为止。只认造数工具自己的标识段，和库里是哪一档、有没有断点文件都没关系。
 */
public final class CleanRunner {

    private static final Logger LOG = LoggerFactory.getLogger(CleanRunner.class);

    /**
     * @param deleted   删了多少行
     * @param remaining 删完以后库里造数的行还有多少，应当是 0
     */
    public record TableResult(TableSpec table, long deleted, long remaining) {
    }

    public record Result(List<TableResult> tables, Duration elapsed) {

        public long deletedRows() {
            return tables.stream().mapToLong(TableResult::deleted).sum();
        }

        /** 每张表都清干净了。 */
        public boolean clean() {
            return tables.stream().allMatch(table -> table.remaining() == 0);
        }
    }

    private final List<DomainGenerator> generators;
    private final Function<SdpDatabase, GenStore> stores;
    private final LoadOptions options;

    public CleanRunner(List<DomainGenerator> generators, Function<SdpDatabase, GenStore> stores, LoadOptions options) {
        this.generators = List.copyOf(generators);
        this.stores = stores;
        this.options = options;
    }

    public Result run() {
        long startedAt = System.nanoTime();
        Throttle throttle = new Throttle(options.rowsPerSecond());
        List<TableResult> results = new ArrayList<>();
        for (int g = generators.size() - 1; g >= 0; g--) {
            DomainGenerator generator = generators.get(g);
            List<TableSpec> tables = generator.tables();
            for (int t = tables.size() - 1; t >= 0; t--) {
                TableSpec table = tables.get(t);
                GenStore store = stores.apply(table.database());
                long deleted = 0;
                while (true) {
                    throttle.acquire(options.batchRows());
                    int count = store.deleteGenerated(table, options.batchRows());
                    if (count == 0) {
                        break;
                    }
                    deleted += count;
                }
                long remaining = store.countGenerated(table);
                LOG.info("{}：删了 {} 行，还剩 {} 行", table.qualifiedName(), deleted, remaining);
                results.add(new TableResult(table, deleted, remaining));
            }
        }
        return new Result(results, Duration.ofNanos(System.nanoTime() - startedAt));
    }
}
