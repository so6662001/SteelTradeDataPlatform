package com.sdp.masterdata.dict.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.dict.DictAssembler;
import com.sdp.masterdata.dict.DictCache;
import com.sdp.masterdata.dict.DictCacheInvalidator;
import com.sdp.masterdata.dict.DictCaller;
import com.sdp.masterdata.dict.DictContent;
import com.sdp.masterdata.dict.DictErrorCode;
import com.sdp.masterdata.dict.DictJson;
import com.sdp.masterdata.dict.DictQueryService;
import com.sdp.masterdata.dict.DictResult;
import com.sdp.masterdata.dict.DictSharedCache;
import com.sdp.masterdata.dict.redis.RedisDictSharedCache;
import com.sdp.masterdata.dict.redis.RedisIt;
import com.sdp.masterdata.material.MaterialChangeLogEntry;
import com.sdp.masterdata.material.MaterialEvent;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

/**
 * 字典的多级缓存连真的 Redis 和真的业务库：两个实例（各有各的进程内缓存、各有各的 Redis 连接）共用一个 Redis，
 * 看变更生效以后两边怎么用上新版本。业务库的表是照迁移脚本建的临时表（it_dic_rds_ 开头），Redis 的键都在 it:dic:rds: 下面，
 * 跑完都删掉。
 *
 * <p>“信任期过了”在这里用两种配置表示，不靠等时间：信任期一小时的实例只有听到失效通知才会去核对版本号；
 * 信任期为零的实例每次查都核对，相当于每次查都刚好过了信任期。
 */
@SdpIntegrationTest
class DictCacheRedisIT {

    private static final Duration SHARED_TTL = Duration.ofMinutes(2);
    private static final DictCaller CALLER = new DictCaller(9_625_101L, DictCaller.Env.SANDBOX, "IT_T_M1_06");

    private static DictItDb db;
    private static RedisDictSharedCache redisA;
    private static RedisDictSharedCache redisB;
    private static final List<String> PREFIXES = new ArrayList<>();

    private String prefix;
    /** 变更在它上面生效的实例：信任期一小时，只有失效通知能让它去核对。 */
    private DictCache instanceA;
    /** 别的实例：每次查都核对版本号。 */
    private DictCache instanceB;
    private AnnotationConfigApplicationContext contextA;

    @BeforeAll
    static void create() {
        db = new DictItDb("rds");
        db.create();
        redisA = new RedisDictSharedCache(RedisIt.settings());
        redisB = new RedisDictSharedCache(RedisIt.settings());
    }

    @AfterAll
    static void drop() {
        try {
            for (String used : PREFIXES) {
                RedisIt.deleteAll(redisA, used);
            }
            assertThat(RedisIt.keys(redisA, RedisIt.LINE_PREFIX + "rds:")).as("跑完没有留下键").isEmpty();
        } finally {
            redisA.close();
            redisB.close();
            db.close();
        }
    }

    @BeforeEach
    void start() {
        db.restore();
        prefix = RedisIt.prefix("rds");
        PREFIXES.add(prefix);
        instanceA = cache(db.assembler(), redisA, Duration.ofHours(1));
        instanceB = cache(db.assembler(), redisB, Duration.ZERO);
        contextA = new AnnotationConfigApplicationContext();
        contextA.registerBean(DictCacheInvalidator.class, () -> new DictCacheInvalidator(instanceA));
        contextA.refresh();
    }

    @AfterEach
    void stop() {
        contextA.close();
    }

    private DictCache cache(DictAssembler assembler, DictSharedCache shared, Duration localTrust) {
        return new DictCache(assembler, shared, new DictCache.Settings(localTrust, Duration.ofSeconds(60), SHARED_TTL,
                4_000_000, Duration.ofSeconds(5), prefix));
    }

    private String key(DictType type, String version) {
        return prefix + "data:" + DictJson.FORMAT_REVISION + ":" + type.code() + ":" + version;
    }

    private static void disableGrade(String code) {
        db.biz.update("UPDATE " + db.t("md_material_grade") + " SET status = 'DISABLED' WHERE grade_code = ?", code);
    }

    /** 一个只认得版本号表的出处：它要是去读内容的表（表名是不存在的），马上报错。 */
    private static DictAssembler versionOnlyAssembler() {
        String none = "it_dic_rds_no_such_table";
        JdbcDictSourceStore.Names real = db.names();
        return new DictAssembler(new JdbcDictSourceStore(db.biz, new JdbcDictSourceStore.Names(real.version(),
                real.sync(), none, none, none, none, none, none, none, none, none, none, none, none, none, none, none,
                none, none, none, none, none, none)), db.bizTransaction);
    }

    // ---------------------------------------------------------------- 命中

    @Test
    void 第一个实例读库以后存进_Redis_键里带格式修订号和版本号_有到期时间() {
        DictContent content = instanceA.get(DictType.MATERIAL);

        assertThat(content.version()).isEqualTo("2026.11.01");
        assertThat(instanceA.stats().dbLoads()).isEqualTo(1);
        assertThat(instanceA.stats().sharedMisses()).isEqualTo(1);
        assertThat(instanceA.stats().sharedPuts()).isEqualTo(1);
        assertThat(RedisIt.keys(redisA, prefix)).containsExactly(prefix + "data:1:material:2026.11.01")
                .containsExactly(key(DictType.MATERIAL, "2026.11.01"));
        assertThat(RedisIt.pttl(redisA, key(DictType.MATERIAL, "2026.11.01")))
                .isBetween(SHARED_TTL.toMillis() - 30_000, SHARED_TTL.toMillis());
        assertThat(new DictJson().read(DictType.MATERIAL, "2026.11.01",
                redisA.get(key(DictType.MATERIAL, "2026.11.01")).orElseThrow())).contains(content);
    }

    @Test
    void 别的实例从_Redis_取_不读内容的表() {
        DictContent fromA = instanceA.get(DictType.MATERIAL);
        DictCache versionOnly = cache(versionOnlyAssembler(), redisB, Duration.ZERO);

        DictContent fromB = versionOnly.get(DictType.MATERIAL);

        assertThat(fromB).isEqualTo(fromA);
        assertThat(versionOnly.stats().sharedHits()).isEqualTo(1);
        assertThat(versionOnly.stats().dbLoads()).isZero();
        assertThat(versionOnly.get(DictType.MATERIAL)).as("版本号没变，接着用手里的").isSameAs(fromB);
        assertThat(versionOnly.stats().versionMatches()).isEqualTo(1);
        assertThat(versionOnly.stats().sharedHits()).isEqualTo(1);
    }

    @Test
    void 上一条的对照_Redis_里没有的时候_只认得版本号表的实例是读不出内容的() {
        DictCache versionOnly = cache(versionOnlyAssembler(), redisB, Duration.ZERO);

        assertThatThrownBy(() -> versionOnly.get(DictType.MATERIAL)).hasMessageContaining("it_dic_rds_no_such_table");
        assertThat(versionOnly.stats().sharedMisses()).isEqualTo(1);
        assertThat(versionOnly.stats().dbLoads()).isEqualTo(1);
    }

    @Test
    void 信任期里连版本号都不查_Redis_也不碰() {
        DictContent first = instanceA.get(DictType.BANDS);
        DictCache.Stats before = instanceA.stats();
        RedisIt.deleteAll(redisA, prefix);

        for (int i = 0; i < 100; i++) {
            assertThat(instanceA.get(DictType.BANDS)).isSameAs(first);
        }

        DictCache.Stats after = instanceA.stats();
        assertThat(after.localHits() - before.localHits()).isEqualTo(100);
        assertThat(after.versionChecks()).isEqualTo(before.versionChecks());
        assertThat(after.sharedMisses()).isEqualTo(before.sharedMisses());
        assertThat(RedisIt.keys(redisA, prefix)).as("没有人往回存").isEmpty();
    }

    @ParameterizedTest
    @EnumSource(DictType.class)
    void 九种字典都能经_Redis_从一个实例到另一个实例_内容一样(DictType type) {
        DictContent fromA = instanceA.get(type);

        DictContent fromB = instanceB.get(type);

        assertThat(fromB.items()).isNotEmpty();
        assertThat(fromB).isEqualTo(fromA);
        assertThat(instanceB.stats().sharedHits()).isEqualTo(1);
        assertThat(instanceB.stats().dbLoads()).isZero();
        assertThat(RedisIt.keys(redisA, prefix)).containsExactly(key(type, fromA.version()));
    }

    // ---------------------------------------------------------------- 失效、版本不一致

    @Test
    void SQ_16_变更生效_本实例听到事件马上用上新版本_别的实例核对版本号以后从_Redis_取() {
        DictContent old = instanceA.get(DictType.MATERIAL);
        assertThat(instanceB.get(DictType.MATERIAL)).isEqualTo(old);
        DictCache versionOnlyB = cache(versionOnlyAssembler(), redisB, Duration.ZERO);
        assertThat(versionOnlyB.get(DictType.MATERIAL)).isEqualTo(old);

        // 变更在实例 A 上生效：内容和版本号在业务库的一个事务里提交
        db.activate(List.of(DictType.MATERIAL), () -> disableGrade("Q235B"));
        String current = db.store.version(DictType.MATERIAL);
        assertThat(current).isNotEqualTo(old.version());

        assertThat(instanceA.get(DictType.MATERIAL)).as("没有通知：信任期一小时的实例还在用旧的").isSameAs(old);

        // 提交以后模块发的领域事件，经 Spring 的事件机制到了失效器
        contextA.publishEvent(new MaterialEvent.GradeChanged(720005, "Q235B", MaterialChangeLogEntry.Action.UPDATE));

        DictContent fresh = instanceA.get(DictType.MATERIAL);
        assertThat(fresh.version()).isEqualTo(current);
        assertThat(fresh.items()).hasSize(old.items().size() - 1);
        assertThat(new DictJson().write(fresh)).doesNotContain("\"Q235B\"");
        assertThat(instanceA.stats().dbLoads()).as("A 读了两次库：冷启动一次，新版本一次").isEqualTo(2);
        assertThat(RedisIt.keys(redisA, prefix)).as("新旧两个版本各一个键，旧的等它自己到期")
                .containsExactlyInAnyOrder(key(DictType.MATERIAL, old.version()), key(DictType.MATERIAL, current));

        // 别的实例：下一次核对版本号时发现变了，按新版本号到 Redis 里取，不读内容的表
        assertThat(versionOnlyB.get(DictType.MATERIAL)).isEqualTo(fresh);
        assertThat(versionOnlyB.stats().sharedHits()).isEqualTo(2);
        assertThat(versionOnlyB.stats().dbLoads()).isZero();
        assertThat(instanceB.get(DictType.MATERIAL)).isEqualTo(fresh);
        assertThat(instanceB.stats().dbLoads()).isZero();
    }

    @Test
    void 变更在别的应用上生效_没有任何通知_核对版本号的实例照样用上新版本并存进_Redis() {
        DictContent old = instanceB.get(DictType.CATEGORY);

        db.activate(List.of(DictType.CATEGORY), () -> db.biz.update("UPDATE " + db.t("md_category")
                + " SET accepted = 0 WHERE category_code = 'STAINLESS_STEEL'"));

        DictContent fresh = instanceB.get(DictType.CATEGORY);
        assertThat(fresh.version()).isNotEqualTo(old.version());
        assertThat(fresh.items()).hasSize(old.items().size() - 1);
        assertThat(instanceB.stats().dbLoads()).isEqualTo(2);
        assertThat(redisA.get(key(DictType.CATEGORY, fresh.version()))).isPresent();
    }

    @Test
    void 只涨了一种字典的版本号_别的字典不重读() {
        instanceB.get(DictType.MATERIAL);
        instanceB.get(DictType.MILL);

        db.activate(List.of(DictType.MATERIAL), () -> disableGrade("Q235B"));
        instanceB.get(DictType.MATERIAL);
        instanceB.get(DictType.MILL);

        assertThat(instanceB.stats().dbLoads()).as("材质两次，品牌一次").isEqualTo(3);
        assertThat(RedisIt.keys(redisA, prefix)).hasSize(3);
    }

    @Test
    void 内容改了但事务回滚_版本号没变_缓存不动() {
        DictContent old = instanceB.get(DictType.MATERIAL);

        assertThatThrownBy(() -> db.activate(List.of(DictType.MATERIAL), () -> {
            disableGrade("Q235B");
            throw new IllegalStateException("IT_T_M1_06 回滚");
        })).hasMessage("IT_T_M1_06 回滚");
        contextA.publishEvent(new MaterialEvent.GradeChanged(720005, "Q235B", MaterialChangeLogEntry.Action.UPDATE));

        assertThat(instanceB.get(DictType.MATERIAL)).isSameAs(old);
        assertThat(instanceA.get(DictType.MATERIAL)).isEqualTo(old);
        assertThat(RedisIt.keys(redisA, prefix)).containsExactly(key(DictType.MATERIAL, old.version()));
    }

    @Test
    void 地区同步了一批_版本记录没有人涨_缓存照样用上新内容() {
        DictContent old = instanceB.get(DictType.REGION);
        assertThat(old.version()).isEqualTo("2026.11.01-r1");

        // 行政区划同步生效：同步批次和内容在一个事务里（RegionSyncService），这里照做
        db.bizTransaction.executeWithoutResult(status -> {
            db.biz.update("UPDATE " + db.t("md_region") + " SET name = 'IT_T_M1_06 改名' WHERE region_code = '320500'");
            db.biz.update("INSERT INTO " + db.t("md_region_sync") + " (sync_id, sync_seq, version, origin, "
                    + "source_note, added_count, renamed_count, moved_count, disabled_count, reenabled_count, "
                    + "operator_id, operator_name, applied_at) VALUES (9625000000011, 2, '2026', 'IMPORT', "
                    + "'IT_T_M1_06', 0, 1, 0, 0, 0, 9625101, 'IT_T_M1_06', NOW(3))");
        });

        DictContent fresh = instanceB.get(DictType.REGION);
        assertThat(fresh.version()).isEqualTo("2026.11.01-r2");
        assertThat(new DictJson().write(fresh)).contains("IT_T_M1_06 改名");
        assertThat(RedisIt.keys(redisA, prefix)).containsExactlyInAnyOrder(key(DictType.REGION, "2026.11.01-r1"),
                key(DictType.REGION, "2026.11.01-r2"));
    }

    @Test
    void Redis_里的内容对不上_类型不对_版本不对_读不懂_都不认_读库以后用对的盖掉() {
        DictContent material = db.assembler().load(DictType.MATERIAL);
        DictContent mill = db.assembler().load(DictType.MILL);
        DictJson json = new DictJson();
        String materialKey = key(DictType.MATERIAL, material.version());
        List<String> wrong = List.of(json.write(mill),
                json.write(new DictContent(DictType.MATERIAL, "2025.01.01", material.items())), "{\"type\":\"mater",
                "", json.write(material).replace("\"aliases\"", "\"alias\""));

        for (String text : wrong) {
            RedisIt.setRaw(redisA, materialKey, text, Duration.ofMinutes(1));
            DictCache fresh = cache(db.assembler(), redisB, Duration.ZERO);

            assertThat(fresh.get(DictType.MATERIAL)).as(text.length() > 30 ? text.substring(0, 30) : text)
                    .isEqualTo(material);
            assertThat(fresh.stats().sharedRejected()).isEqualTo(1);
            assertThat(fresh.stats().dbLoads()).isEqualTo(1);
            assertThat(redisA.get(materialKey)).as("盖成对的了").contains(json.write(material));
        }
    }

    // ---------------------------------------------------------------- Redis 用不了

    @Test
    void Redis_连不上_字典照样查得到_歇一会儿不去碰它() {
        try (RedisDictSharedCache dead = new RedisDictSharedCache(new RedisDictSharedCache.Settings(RedisIt.host(), 1,
                null, RedisIt.password(), 0, Duration.ofMillis(300)))) {
            DictCache alone = cache(db.assembler(), dead, Duration.ZERO);

            DictContent material = alone.get(DictType.MATERIAL);
            DictContent mill = alone.get(DictType.MILL);

            assertThat(material).isEqualTo(db.assembler().load(DictType.MATERIAL));
            assertThat(mill.items()).hasSize(9);
            assertThat(alone.stats().sharedFailures()).as("只试了一次").isEqualTo(1);
            assertThat(alone.stats().sharedBypassed()).as("后面的取和存都没有去碰").isEqualTo(3);
            assertThat(alone.stats().dbLoads()).isEqualTo(2);

            db.activate(List.of(DictType.MATERIAL), () -> disableGrade("Q235B"));
            assertThat(alone.get(DictType.MATERIAL).items()).as("没有 Redis，版本号变了照样用上新的")
                    .hasSize(material.items().size() - 1);
        }
        assertThat(RedisIt.keys(redisA, prefix)).isEmpty();
    }

    @Test
    void Redis_密码不对_字典照样查得到() {
        try (RedisDictSharedCache wrong = new RedisDictSharedCache(new RedisDictSharedCache.Settings(RedisIt.host(),
                RedisIt.port(), null, "wrong-" + "password", 0, Duration.ofSeconds(2)))) {
            DictCache alone = cache(db.assembler(), wrong, Duration.ZERO);

            assertThat(alone.get(DictType.UNITS).items()).isNotEmpty();
            assertThat(alone.stats().sharedFailures()).isEqualTo(1);
            assertThat(alone.stats().dbLoads()).isEqualTo(1);
        }
        assertThat(RedisIt.keys(redisA, prefix)).isEmpty();
    }

    @Test
    void 内容超过上限的不往_Redis_里存_别的照存() {
        DictCache small = new DictCache(db.assembler(), redisA, new DictCache.Settings(Duration.ZERO,
                Duration.ofSeconds(60), SHARED_TTL, 5_000, Duration.ofSeconds(5), prefix));

        small.get(DictType.REGION);
        small.get(DictType.UNITS);

        assertThat(small.stats().sharedSkipped()).isEqualTo(1);
        assertThat(RedisIt.keys(redisA, prefix)).containsExactly(key(DictType.UNITS, "2026.11.01"));
    }

    // ---------------------------------------------------------------- 从入口看

    @Test
    void US_D09_ERP_带着版本号来查_没变不给内容_变更生效以后给新的() {
        DictQueryService serviceB = new DictQueryService(instanceB);
        DictResult first = serviceB.query(CALLER, "material", null);
        assertThat(first.changed()).isTrue();
        assertThat(first.items()).hasSize(23);
        assertThat(serviceB.query(CALLER, "material", first.version()))
                .isEqualTo(new DictResult("material", first.version(), false, List.of()));

        db.activate(List.of(DictType.MATERIAL), () -> disableGrade("Q235B"));

        DictResult second = serviceB.query(CALLER, "material", first.version());
        assertThat(second.changed()).isTrue();
        assertThat(second.version()).isNotEqualTo(first.version());
        assertThat(second.items()).hasSize(22);
        assertThat(serviceB.query(CALLER, "material", second.version()).changed()).isFalse();
    }

    @Test
    void DQ_20_分段字典发了新版本_带旧版本号的被拒绝_3007_重新拉取以后通过() {
        DictQueryService serviceB = new DictQueryService(instanceB);
        String pulled = serviceB.query(CALLER, "bands", null).version();
        serviceB.requireBandVersion(pulled);

        db.activate(List.of(DictType.BANDS), () -> db.biz.update("UPDATE " + db.t("md_dim_band_scheme")
                + " SET status = 'RETIRED' WHERE product_id = 700101"));

        assertThatThrownBy(() -> serviceB.requireBandVersion(pulled)).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(DictErrorCode.BAND_VERSION_EXPIRED));
        assertThat(serviceB.checkBandVersion(pulled).currentVersion()).isNotEqualTo(pulled);
        DictResult again = serviceB.query(CALLER, "bands", pulled);
        assertThat(again.changed()).isTrue();
        assertThat(again.items()).hasSize(19);
        serviceB.requireBandVersion(again.version());
    }
}
