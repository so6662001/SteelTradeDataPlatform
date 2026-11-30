package com.sdp.datagen;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.datagen.core.Checkpoint;
import com.sdp.datagen.core.DomainGenerator;
import com.sdp.datagen.core.GenContext;
import com.sdp.datagen.core.GenTestSupport;
import com.sdp.datagen.core.GenTestSupport.Collected;
import com.sdp.datagen.core.GenTestSupport.MemoryStore;
import com.sdp.datagen.core.LoadOptions;
import com.sdp.datagen.core.LoadRunner;
import com.sdp.datagen.core.TableSpec;
import com.sdp.datagen.domain.buyer.BuyerGenerator;
import com.sdp.datagen.domain.enterprise.EnterpriseGenerator;
import com.sdp.datagen.domain.warehouse.WarehouseGenerator;
import com.sdp.datagen.scale.ScaleProfile;
import com.sdp.datagen.scale.ScaleTier;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * 可重现：档位、种子、基准日期都一样，造出来的数据就一模一样——不管是哪一次执行、单元按什么顺序造、几个线程一起造。
 * 行政区划用测试里固定的八个虚构城市（真的环境里，行政区划也是输入的一部分）。
 */
class ReproducibilityTest {

    private static final List<DomainGenerator> GENERATORS = Domains.generators();

    /** 一次造出来的全部数据：每张表的行变成文字以后排好。标识的位数一样，排出来就是按标识从小到大。 */
    private static Map<String, List<String>> dataset(GenContext context) {
        Map<String, List<String>> tables = new TreeMap<>();
        for (DomainGenerator generator : GENERATORS) {
            GenTestSupport.generateAll(generator, context).forEach((table, rows) -> tables.put(table.qualifiedName(),
                    sorted(rows)));
        }
        return tables;
    }

    private static List<String> sorted(List<Object[]> rows) {
        return rows.stream().map(Arrays::toString).sorted().toList();
    }

    private static String digest(Map<String, List<String>> dataset) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            dataset.forEach((table, rows) -> {
                sha.update(table.getBytes(StandardCharsets.UTF_8));
                rows.forEach(row -> sha.update(row.getBytes(StandardCharsets.UTF_8)));
            });
            return HexFormat.of().formatHex(sha.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @ParameterizedTest
    @EnumSource(ScaleTier.class)
    void 同一档_同一个种子_同一个基准日期_两次造出来的一模一样(ScaleTier tier) {
        ScaleProfile profile = ScaleProfile.of(tier);
        Map<String, List<String>> first = dataset(GenTestSupport.context(profile, 42));
        Map<String, List<String>> second = dataset(GenTestSupport.context(profile, 42));
        assertThat(second).isEqualTo(first);
        assertThat(first).hasSize(7);
    }

    @Test
    void 换一个种子_数据就不一样_但行数和标识不变() {
        ScaleProfile profile = ScaleProfile.of(ScaleTier.S);
        Map<String, List<String>> first = dataset(GenTestSupport.context(profile, 42));
        Map<String, List<String>> other = dataset(GenTestSupport.context(profile, 43));
        first.forEach((table, rows) -> {
            assertThat(other.get(table)).as("%s 的行数", table).hasSameSizeAs(rows);
            assertThat(other.get(table)).as("%s 的内容", table).isNotEqualTo(rows);
        });
    }

    @Test
    void 换一个基准日期_时间跟着挪_别的不变() {
        ScaleProfile profile = ScaleProfile.of(ScaleTier.S);
        LocalDate later = GenTestSupport.AS_OF.plusDays(10);
        Map<TableSpec, List<Object[]>> first = GenTestSupport.generateAll(new EnterpriseGenerator(),
                GenTestSupport.context(profile, 42));
        Map<TableSpec, List<Object[]>> shifted = GenTestSupport.generateAll(new EnterpriseGenerator(),
                GenTestSupport.context(profile, 42, later));
        List<Object[]> a = first.get(EnterpriseGenerator.ENTERPRISE);
        List<Object[]> b = shifted.get(EnterpriseGenerator.ENTERPRISE);
        assertThat(b).hasSameSizeAs(a);
        for (int i = 0; i < a.size(); i++) {
            for (String column : List.of("enterprise_id", "name", "credit_code", "enterprise_type", "source")) {
                assertThat(GenTestSupport.value(EnterpriseGenerator.ENTERPRISE, b.get(i), column))
                        .isEqualTo(GenTestSupport.value(EnterpriseGenerator.ENTERPRISE, a.get(i), column));
            }
            assertThat(GenTestSupport.value(EnterpriseGenerator.ENTERPRISE, b.get(i), "joined_at")).isEqualTo(
                    ((java.time.LocalDateTime) GenTestSupport.value(EnterpriseGenerator.ENTERPRISE, a.get(i),
                            "joined_at")).plusDays(10));
        }
    }

    @Test
    void 单元倒着造_造出来的也一样() {
        GenContext context = GenTestSupport.context(ScaleProfile.of(ScaleTier.M), 42);
        Map<String, List<String>> forward = dataset(context);
        Map<String, List<String>> backward = new TreeMap<>();
        for (DomainGenerator generator : GENERATORS) {
            Collected collected = new Collected();
            for (int unit = generator.units(context) - 1; unit >= 0; unit--) {
                generator.generate(context, unit, collected);
            }
            collected.rows.forEach((table, rows) -> backward.put(table.qualifiedName(), sorted(rows)));
        }
        assertThat(backward).isEqualTo(forward);
    }

    @Test
    void 分几次接着造_几个线程一起造_落到库里的和一口气造的一样() {
        GenContext context = GenTestSupport.context(ScaleProfile.of(ScaleTier.M), 42);
        Map<String, List<String>> expected = dataset(context);

        // 四个线程一起造
        MemoryStore parallel = memoryStore();
        Checkpoint checkpoint = new Checkpoint("M", 42, GenTestSupport.AS_OF);
        LoadRunner.Result result = new LoadRunner(GENERATORS, parallel.asStores(), new LoadOptions(300, 4, 0))
                .run(context, checkpoint, saved -> { });
        assertThat(result.tables()).allMatch(LoadRunner.TableResult::consistent);
        assertThat(stored(parallel)).isEqualTo(expected);
        assertThat(parallel.batchSizes).allMatch(size -> size <= 300);

        // 断点里记着一半的单元已经造完：只造剩下的一半；再把断点清空从头造一遍，库里的行一行不多
        MemoryStore resumed = memoryStore();
        Checkpoint half = new Checkpoint("M", 42, GenTestSupport.AS_OF);
        List<String> skipped = new ArrayList<>();
        for (DomainGenerator generator : GENERATORS) {
            for (int unit = 0; unit < generator.units(context); unit += 2) {
                half.markDone(generator.name(), unit);
                skipped.add(generator.name() + unit);
            }
        }
        LoadRunner runner = new LoadRunner(GENERATORS, resumed.asStores(), LoadOptions.DEFAULT);
        LoadRunner.Result partial = runner.run(context, half, saved -> { });
        assertThat(partial.unitsSkipped()).isEqualTo(skipped.size());
        assertThat(partial.consistent()).as("跳过的那一半没有造，行数对不上").isFalse();
        LoadRunner.Result full = runner.run(context, new Checkpoint("M", 42, GenTestSupport.AS_OF), saved -> { });
        assertThat(full.consistent()).isTrue();
        assertThat(stored(resumed)).isEqualTo(expected);
    }

    /** 企业状态事件的主键是企业标识加版本号两列，其他表都是第一列。 */
    private static MemoryStore memoryStore() {
        return new MemoryStore(table -> table.equals(EnterpriseGenerator.EVENT) ? 2 : 1);
    }

    private static Map<String, List<String>> stored(MemoryStore store) {
        Map<String, List<String>> tables = new TreeMap<>();
        store.tables.forEach((table, rows) -> tables.put(table.qualifiedName(), sorted(List.copyOf(rows.values()))));
        return tables;
    }

    /**
     * 钉住：S 档、默认种子、2026-11-30 造出来的数据不能悄悄变。算法、分布、名称的写法一改这里就会失败——
     * 确实要改的时候，把这里的数跟着改，并在汇报里写明“以前造的数据复现不出来了”。
     */
    @Test
    void S档默认种子造出来的数据钉住() {
        GenContext context = GenTestSupport.context(ScaleProfile.of(ScaleTier.S), GenContext.DEFAULT_SEED);
        Map<String, List<String>> dataset = dataset(context);
        SoftAssertions.assertSoftly(soft -> {
            // 第一家企业：又是厂家又有下游身份的那一家
            soft.assertThat(dataset.get(EnterpriseGenerator.ENTERPRISE.qualifiedName()).get(0))
                    .isEqualTo("[8000001, 造数厂家0001钢铁有限公司, XXGEN0000008000001, 1, 1, MANUFACTURER, MILL_REFERRAL, "
                            + "2026-08-02T12:20, 2026-08-02T11:20, 2026-08-02T12:20, 1, 2026-08-02T12:20, "
                            + "2026-08-02T12:20]");
            // 第一条归并关系：关联钢厂 8000006 归并到集团 8000002 名下，已经生效
            soft.assertThat(dataset.get(BuyerGenerator.MEMBER.qualifiedName()).get(0))
                    .isEqualTo("[80000060, 8000002, 8000006, AFFILIATED_MILL, EQUITY, 造数：集团归并关系, ACTIVE, 1, "
                            + "8900001, 2026-11-08T11:34, 8900002, 2026-11-09T13:34, null, null, null, "
                            + "2026-11-09T13:34]");
            // 第七个仓库：地址比同市第一个仓库多了“东门”，标成疑似和它重复
            soft.assertThat(dataset.get(WarehouseGenerator.WAREHOUSE.qualifiedName()).get(6))
                    .isEqualTo("[8000007, WH-320500-002, 造数乙南市02号库, 320000, 320500, null, 2, 乙省乙南市造数大道2号东门, "
                            + "乙省乙南市造数大道2号东门, ENABLED, 8000002, null, 8900001, 2026-03-29T13:07, 8900001, "
                            + "2026-03-29T13:07]");
            // 七张表 935 行全部内容的摘要
            soft.assertThat(dataset.values().stream().mapToInt(List::size).sum()).isEqualTo(935);
            soft.assertThat(digest(dataset))
                    .isEqualTo("d4f65b116890f23abe572e6f87e44ba0cd3da46fd9a30b960316b30241a1d1e7");
        });
    }
}
