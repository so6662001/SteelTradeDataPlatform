package com.sdp.datagen;

import com.sdp.common.app.SdpDatabase;
import com.sdp.datagen.core.Checkpoint;
import com.sdp.datagen.core.CleanRunner;
import com.sdp.datagen.core.DomainGenerator;
import com.sdp.datagen.core.GenContext;
import com.sdp.datagen.core.GenStore;
import com.sdp.datagen.core.LoadOptions;
import com.sdp.datagen.core.LoadRunner;
import com.sdp.datagen.core.TableSpec;
import com.sdp.datagen.persistence.biz.BizGenDatabase;
import com.sdp.datagen.persistence.biz.BizGenTables;
import com.sdp.datagen.scale.ScaleProfile;
import com.sdp.datagen.scale.ScaleTier;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 造数工具的命令行入口。平时不直接调它，用 deploy/datagen.sh（它负责打包、从测试环境的配置里取地址和密码）。
 *
 * <pre>
 * plan [S|M|L]...            只算不写：每一档每个域要造多少行。不连数据库
 * load S|M|L [选项]          灌入这一档现在能造的数据；断了以后原样再执行一次会接着造
 * clean [选项]               把造数工具造的数据清掉
 * status                     库里现在有多少造数的行、断点文件记着什么
 * </pre>
 *
 * <p>退出码：0 成功；1 执行失败，或者做完以后库里的行数和计划的对不上；2 用法不对，或者被拦住了（M、L 档没有加开关）。
 */
public final class DatagenCli {

    /** 交易库的地址，主机名:端口。和各应用用的是同一个环境变量。 */
    static final String ENV_TIDB_ADDRESS = "SDP_TIDB_ADDRESS";
    /** 业务后台服务的交易库账号（sdp_biz）的密码。 */
    static final String ENV_BIZ_PASSWORD = "SDP_DATAGEN_BIZ_PASSWORD";
    /** 断点文件放哪。 */
    static final String ENV_CHECKPOINT = "SDP_DATAGEN_CHECKPOINT";

    static final String FLAG_NOT_SHARED = "--not-shared-env";
    static final int EXIT_OK = 0;
    static final int EXIT_FAILED = 1;
    static final int EXIT_USAGE = 2;

    private static final Logger LOG = LoggerFactory.getLogger("datagen");
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final String DEFAULT_CHECKPOINT = "datagen-checkpoint.properties";

    private static final List<String> USAGE = List.of(
            "用法：",
            "  plan [S|M|L]...     只算不写：每一档每个域要造多少行（不写档位就是三档都算）。不连数据库",
            "  load S|M|L [选项]   灌入这一档现在能造的数据。断了以后原样再执行一次会接着造；全部造完再执行一次什么都不会多",
            "  clean [选项]        把造数工具造的数据清掉（只清它自己的标识段，种子数据和测试数据不动）",
            "  status              库里现在有多少造数的行、断点文件记着什么",
            "",
            "load 的选项：",
            "  --seed 数字             种子，默认 " + GenContext.DEFAULT_SEED + "。档位、种子、基准日期都一样，造出来的数据就一模一样",
            "  --as-of 年-月-日        基准日期，默认今天（东八区）。数据就像是这一天看到的样子，所有时间都在它之前",
            "  " + FLAG_NOT_SHARED + "        M、L 两档必须加：表示连的不是共用的测试环境。共用环境只许灌 S 档",
            "load 和 clean 都有的选项：",
            "  --batch-rows 数字       每批（一条语句、一个事务）多少行，1 到 " + LoadOptions.MAX_BATCH_ROWS + "，默认 "
                    + LoadOptions.DEFAULT_BATCH_ROWS,
            "  --threads 数字          几个线程同时写，1 到 " + LoadOptions.MAX_THREADS + "，默认 1（clean 不用它）",
            "  --rows-per-second 数字  每秒最多写（删）多少行，默认 0 不限",
            "",
            "环境变量：",
            "  " + ENV_TIDB_ADDRESS + "            交易库的地址，主机名:端口",
            "  " + ENV_BIZ_PASSWORD + "    业务后台服务的交易库账号（" + BizGenDatabase.ACCOUNT + "）的密码",
            "  " + ENV_CHECKPOINT + "      断点文件放哪，默认当前目录下的 " + DEFAULT_CHECKPOINT);

    private final Map<String, String> environment;
    private final BizGenTables bizTables;
    private final List<DomainGenerator> generators = Domains.generators();

    DatagenCli(Map<String, String> environment) {
        this(environment, BizGenTables.DEFAULT);
    }

    /** 表名可以换只是为了集成测试用临时表。 */
    DatagenCli(Map<String, String> environment, BizGenTables bizTables) {
        this.environment = environment;
        this.bizTables = bizTables;
    }

    public static void main(String[] args) {
        System.exit(new DatagenCli(System.getenv()).run(args));
    }

    int run(String... args) {
        try {
            if (args.length == 0) {
                USAGE.forEach(LOG::info);
                return EXIT_USAGE;
            }
            List<String> rest = List.of(args).subList(1, args.length);
            return switch (args[0]) {
                case "plan" -> plan(rest);
                case "load" -> load(rest);
                case "clean" -> clean(rest);
                case "status" -> status(rest);
                case "help", "-h", "--help" -> {
                    USAGE.forEach(LOG::info);
                    yield EXIT_OK;
                }
                default -> throw new UsageException("不认识的命令：" + args[0]);
            };
        } catch (UsageException e) {
            LOG.error("错误：{}", e.getMessage());
            LOG.error("用法见 help");
            return EXIT_USAGE;
        } catch (RuntimeException e) {
            LOG.error("错误：执行失败：{}", e.getMessage(), e);
            return EXIT_FAILED;
        }
    }

    // ------------------------------------------------------------ plan

    private int plan(List<String> args) {
        List<ScaleTier> tiers = new ArrayList<>();
        for (String arg : args) {
            tiers.add(tier(arg));
        }
        if (tiers.isEmpty()) {
            tiers = List.of(ScaleTier.values());
        }
        for (ScaleTier tier : tiers) {
            PlanReport.of(tier).lines().forEach(LOG::info);
            LOG.info("");
        }
        return EXIT_OK;
    }

    // ------------------------------------------------------------ load

    private int load(List<String> args) {
        if (args.isEmpty()) {
            throw new UsageException("load 后面要写档位：S、M 或 L");
        }
        ScaleTier tier = tier(args.get(0));
        Options options = Options.parse(args.subList(1, args.size()), true);
        if (tier != ScaleTier.S && !options.notShared) {
            throw new UsageException(tier + " 档不许灌进共用的测试环境：那里的 TiKV 内存上限只有 3 GB，数据一多就会被撑爆，"
                    + "别人的测试也跟着失败。只想看要造多少行，用 plan " + tier + "。确认连的是自己单独的压测环境，加上 "
                    + FLAG_NOT_SHARED + " 再执行");
        }
        ScaleProfile profile = ScaleProfile.of(tier);
        Path checkpointFile = checkpointFile();
        try (BizGenDatabase biz = connect(options.load)) {
            Function<SdpDatabase, GenStore> stores = stores(biz);
            Checkpoint checkpoint = resume(profile, options, checkpointFile, stores);
            GenContext context = new GenContext(profile, checkpoint.seed(), checkpoint.asOf(), biz.reference());
            LOG.info("灌入 {} 档：种子 {}，基准日期 {}，每批 {} 行，{} 个线程，{}", profile.name(), context.seed(),
                    context.asOf(), options.load.batchRows(), options.load.threads(),
                    options.load.rowsPerSecond() == 0 ? "不限速" : "每秒最多 " + options.load.rowsPerSecond() + " 行");
            LoadRunner.Result result;
            try {
                result = new LoadRunner(generators, stores, options.load).run(context, checkpoint,
                        saved -> saved.write(checkpointFile));
            } catch (RuntimeException e) {
                LOG.error("错误：造到一半失败了，已经造完的单元记在 {} 里。问题解决以后原样再执行一次，会接着造", checkpointFile);
                throw e;
            }
            for (LoadRunner.TableResult table : result.tables()) {
                LOG.info(String.format(Locale.ROOT, "  %-40s 计划 %,10d 行，库里 %,10d 行%s", table.table().qualifiedName(),
                        table.planned(), table.inDatabase(), table.consistent() ? "" : "  <-- 对不上"));
            }
            double seconds = result.elapsed().toMillis() / 1000.0;
            LOG.info(String.format(Locale.ROOT, "这一次造了 %d 个单元（跳过已经造完的 %d 个），交给数据库 %,d 行，用时 %.1f 秒",
                    result.unitsRun(), result.unitsSkipped(), result.submittedRows(), seconds));
            if (!result.consistent()) {
                LOG.error("错误：库里的行数和计划的对不上。常见的原因：有人手工删改过造数的行；或者造数用的标识、仓库的市内序号"
                        + "被别的数据占了，那几行被跳过了。先执行 clean 清掉，再重新 load");
                return EXIT_FAILED;
            }
            LOG.info("{} 档现在能造的数据都在库里了，行数和计划的一致", profile.name());
            return EXIT_OK;
        }
    }

    /**
     * 决定这一次用什么种子和基准日期：有断点就接着上一次的，没有就开一个新的。
     * 库里的数据和断点对不上的几种情况在这里拦住，免得两批不同的数据混在一起。
     */
    private Checkpoint resume(ScaleProfile profile, Options options, Path checkpointFile,
            Function<SdpDatabase, GenStore> stores) {
        long existingRows = generatedRows(stores);
        Optional<Checkpoint> found = Checkpoint.read(checkpointFile);
        if (found.isPresent() && existingRows == 0) {
            // 环境重建过（deploy/env.sh reset）：库是空的，上一次的断点已经没有意义
            LOG.info("断点文件 {} 还在，但库里已经没有造数的行（环境重建过），从头开始造", checkpointFile);
            Checkpoint.delete(checkpointFile);
            found = Optional.empty();
        }
        if (found.isEmpty()) {
            if (existingRows > 0) {
                throw new UsageException("库里已经有 " + existingRows + " 行造数的数据，但找不到断点文件 " + checkpointFile
                        + "，不知道它们是哪一档、用什么种子和基准日期造的。先执行 clean 清掉，再重新 load");
            }
            return new Checkpoint(profile.name(), options.seed == null ? GenContext.DEFAULT_SEED : options.seed,
                    options.asOf == null ? LocalDate.now(ZONE) : options.asOf);
        }
        Checkpoint checkpoint = found.get();
        if (!checkpoint.profile().equals(profile.name())) {
            throw new UsageException("库里的造数数据是 " + checkpoint.profile() + " 档的（断点文件 " + checkpointFile
                    + "）。要换成 " + profile.name() + " 档，先执行 clean 清掉");
        }
        if (options.seed != null && options.seed != checkpoint.seed()
                || options.asOf != null && !options.asOf.equals(checkpoint.asOf())) {
            throw new UsageException("库里的造数数据是用种子 " + checkpoint.seed() + "、基准日期 " + checkpoint.asOf()
                    + " 造的，和这一次指定的不一样。要换，先执行 clean 清掉；要接着造，就不要指定种子和基准日期");
        }
        return checkpoint;
    }

    // ------------------------------------------------------------ clean、status

    private int clean(List<String> args) {
        Options options = Options.parse(args, false);
        Path checkpointFile = checkpointFile();
        try (BizGenDatabase biz = connect(options.load)) {
            CleanRunner.Result result = new CleanRunner(generators, stores(biz), options.load).run();
            double seconds = result.elapsed().toMillis() / 1000.0;
            LOG.info(String.format(Locale.ROOT, "一共删了 %,d 行，用时 %.1f 秒", result.deletedRows(), seconds));
            if (!result.clean()) {
                LOG.error("错误：还有造数的行没有清掉，见上面“还剩”不是 0 的表");
                return EXIT_FAILED;
            }
            Checkpoint.delete(checkpointFile);
            LOG.info("造数工具造的数据清干净了，断点文件也删了");
            return EXIT_OK;
        }
    }

    private int status(List<String> args) {
        if (!args.isEmpty()) {
            throw new UsageException("status 不带参数");
        }
        Path checkpointFile = checkpointFile();
        try (BizGenDatabase biz = connect(LoadOptions.DEFAULT)) {
            Function<SdpDatabase, GenStore> stores = stores(biz);
            for (DomainGenerator generator : generators) {
                for (TableSpec table : generator.tables()) {
                    LOG.info(String.format(Locale.ROOT, "  %-40s 造数的行 %,10d", table.qualifiedName(),
                            stores.apply(table.database()).countGenerated(table)));
                }
            }
        }
        Optional<Checkpoint> checkpoint = Checkpoint.read(checkpointFile);
        if (checkpoint.isEmpty()) {
            LOG.info("没有断点文件（{}）", checkpointFile);
        } else {
            Checkpoint found = checkpoint.get();
            LOG.info("断点文件 {}：{} 档，种子 {}，基准日期 {}", checkpointFile, found.profile(), found.seed(),
                    found.asOf());
            for (DomainGenerator generator : generators) {
                LOG.info("  {}（{}）已经造完 {} 个单元", generator.title(), generator.name(),
                        found.doneUnits(generator.name()));
            }
        }
        return EXIT_OK;
    }

    // ------------------------------------------------------------ 公用

    private long generatedRows(Function<SdpDatabase, GenStore> stores) {
        long rows = 0;
        for (DomainGenerator generator : generators) {
            for (TableSpec table : generator.tables()) {
                rows += stores.apply(table.database()).countGenerated(table);
            }
        }
        return rows;
    }

    private BizGenDatabase connect(LoadOptions options) {
        return new BizGenDatabase(require(ENV_TIDB_ADDRESS), require(ENV_BIZ_PASSWORD), options.threads(),
                options.batchRows(), bizTables);
    }

    /** 每个库落库的那一半。现在只有业务库里有能造的表；明细库、数据池结果库、事实库的表做出来以后在这里接上。 */
    private static Function<SdpDatabase, GenStore> stores(BizGenDatabase biz) {
        return database -> {
            if (database == SdpDatabase.BIZ) {
                return biz.store();
            }
            throw new IllegalStateException("造数工具还没有接上" + database.displayName());
        };
    }

    private Path checkpointFile() {
        String configured = environment.get(ENV_CHECKPOINT);
        return Path.of(configured == null || configured.isBlank() ? DEFAULT_CHECKPOINT : configured);
    }

    private String require(String name) {
        String value = environment.get(name);
        if (value == null || value.isBlank()) {
            throw new UsageException("没有设置环境变量 " + name + "。用 deploy/datagen.sh 执行的话它会自己设置");
        }
        return value;
    }

    private static ScaleTier tier(String text) {
        try {
            return ScaleTier.valueOf(text.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new UsageException("档位只能是 S、M、L：" + text);
        }
    }

    /** 用法不对。 */
    static final class UsageException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        UsageException(String message) {
            super(message);
        }
    }

    /** load 和 clean 的选项。 */
    private static final class Options {

        private LoadOptions load = LoadOptions.DEFAULT;
        private Long seed;
        private LocalDate asOf;
        private boolean notShared;

        private static Options parse(List<String> args, boolean forLoad) {
            Options options = new Options();
            Map<String, String> values = new HashMap<>();
            for (int i = 0; i < args.size(); i++) {
                String arg = args.get(i);
                boolean known = switch (arg) {
                    case "--batch-rows", "--rows-per-second" -> true;
                    case "--threads", "--seed", "--as-of", FLAG_NOT_SHARED -> forLoad;
                    default -> false;
                };
                if (!known) {
                    throw new UsageException("不认识的选项：" + arg);
                }
                if (arg.equals(FLAG_NOT_SHARED)) {
                    options.notShared = true;
                } else if (i + 1 >= args.size()) {
                    throw new UsageException(arg + " 后面要写值");
                } else {
                    values.put(arg, args.get(++i));
                }
            }
            try {
                options.load = new LoadOptions(
                        toInt(number(values, "--batch-rows", LoadOptions.DEFAULT_BATCH_ROWS)),
                        toInt(number(values, "--threads", 1)), number(values, "--rows-per-second", 0));
            } catch (IllegalArgumentException e) {
                throw new UsageException(e.getMessage());
            }
            if (values.containsKey("--seed")) {
                options.seed = number(values, "--seed", 0);
            }
            if (values.containsKey("--as-of")) {
                try {
                    options.asOf = LocalDate.parse(values.get("--as-of"));
                } catch (DateTimeParseException e) {
                    throw new UsageException("--as-of 要写成 年-月-日，例如 2026-11-30：" + values.get("--as-of"));
                }
            }
            return options;
        }

        /** 超出 int 范围的数压到边界上，后面的范围检查会报出来。 */
        private static int toInt(long value) {
            return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, value));
        }

        private static long number(Map<String, String> values, String name, long defaultValue) {
            String text = values.get(name);
            if (text == null) {
                return defaultValue;
            }
            try {
                return Long.parseLong(text);
            } catch (NumberFormatException e) {
                throw new UsageException(name + " 后面要写数字：" + text);
            }
        }
    }
}
