package com.sdp.datagen.domain;

import static com.sdp.datagen.core.GenTestSupport.value;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.datagen.core.GenContext;
import com.sdp.datagen.core.GenIds;
import com.sdp.datagen.core.GenTestSupport;
import com.sdp.datagen.core.ReferenceData.City;
import com.sdp.datagen.core.TablePlan;
import com.sdp.datagen.core.TableSpec;
import com.sdp.datagen.domain.warehouse.WarehouseGenerator;
import com.sdp.datagen.domain.warehouse.WarehouseGenerator.Kind;
import com.sdp.datagen.scale.ScaleProfile;
import com.sdp.datagen.scale.ScaleTier;
import com.sdp.masterdata.region.WarehouseDuplicates;
import com.sdp.masterdata.region.WarehouseNames;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * 标准仓库和它们的名称、别名造出来的行：数量对得上，过得了表上的唯一键，和主数据模块自己写出来的一样
 * （编码、归一、疑似重复、合并以后词表的样子）。不连数据库。
 */
class WarehouseGeneratorTest {

    private static final TableSpec WAREHOUSE = WarehouseGenerator.WAREHOUSE;
    private static final TableSpec ALIAS = WarehouseGenerator.ALIAS;

    private final WarehouseGenerator generator = new WarehouseGenerator();

    @ParameterizedTest
    @EnumSource(ScaleTier.class)
    void 每张表造出来的行数和计划的一样(ScaleTier tier) {
        ScaleProfile profile = ScaleProfile.of(tier);
        Map<TableSpec, List<Object[]>> rows = GenTestSupport.generateAll(generator, GenTestSupport.context(profile, 1));
        List<TablePlan> plan = generator.plan(profile);
        assertThat(rows.get(WAREHOUSE)).hasSize((int) plan.get(0).rows());
        assertThat(rows.get(ALIAS)).hasSize((int) plan.get(1).rows());
    }

    @Test
    void 三档的仓库数_下游企业数的一成半_至少二十个() {
        assertThat(WarehouseGenerator.warehouses(ScaleProfile.of(ScaleTier.S))).isEqualTo(30);
        assertThat(WarehouseGenerator.warehouses(ScaleProfile.of(ScaleTier.M))).isEqualTo(300);
        assertThat(WarehouseGenerator.warehouses(ScaleProfile.of(ScaleTier.L))).isEqualTo(3_000);
        assertThat(WarehouseGenerator.warehouses(ScaleProfile.custom("T", 40, 2, 3))).isEqualTo(20);
    }

    @Test
    void S档_五个城市每个六个仓库_各种仓库的个数() {
        GenContext context = GenTestSupport.context(ScaleProfile.of(ScaleTier.S), GenContext.DEFAULT_SEED);
        WarehouseGenerator.Layout layout = WarehouseGenerator.layout(context);
        assertThat(layout.warehouses()).isEqualTo(30);
        assertThat(layout.cities()).hasSize(5).isSubsetOf(GenTestSupport.CITIES)
                .isSortedAccordingTo((a, b) -> a.cityCode().compareTo(b.cityCode()));

        Map<Kind, Integer> kinds = new EnumMap<>(Kind.class);
        for (int w = 0; w < layout.warehouses(); w++) {
            kinds.merge(layout.kindOf(w), 1, Integer::sum);
        }
        // 每个城市的第一个仓库 5 个；其余 25 个按 85%、5%、7%、3% 分
        assertThat(kinds).containsExactly(Map.entry(Kind.ANCHOR, 5), Map.entry(Kind.PLAIN, 21),
                Map.entry(Kind.DUPLICATE, 1), Map.entry(Kind.DISABLED, 2), Map.entry(Kind.MERGED, 1));

        List<Object[]> warehouses = GenTestSupport.generateAll(generator, context).get(WAREHOUSE);
        Map<String, Long> byStatus = warehouses.stream().collect(Collectors.groupingBy(
                r -> (String) value(WAREHOUSE, r, "status"), TreeMap::new, Collectors.counting()));
        assertThat(byStatus).containsExactly(Map.entry("DISABLED", 2L), Map.entry("ENABLED", 27L),
                Map.entry("MERGED", 1L));
        Map<Object, Long> perCity = warehouses.stream().collect(Collectors.groupingBy(
                r -> value(WAREHOUSE, r, "city_code"), Collectors.counting()));
        assertThat(perCity.values()).containsOnly(6L);
    }

    @ParameterizedTest
    @EnumSource(ScaleTier.class)
    void 仓库的行过得了唯一键_和主数据模块自己写出来的一样(ScaleTier tier) {
        GenContext context = GenTestSupport.context(ScaleProfile.of(tier), 11);
        Map<TableSpec, List<Object[]>> rows = GenTestSupport.generateAll(generator, context);
        Map<String, City> cities = GenTestSupport.CITIES.stream().collect(Collectors.toMap(City::cityCode, c -> c));
        Map<Long, Object[]> byId = new HashMap<>();
        Set<Object> codes = new HashSet<>();
        Map<String, List<Integer>> seqOfCity = new HashMap<>();
        LocalDateTime asOf = context.asOfStart();

        for (Object[] row : rows.get(WAREHOUSE)) {
            long id = (Long) value(WAREHOUSE, row, "warehouse_id");
            assertThat(id).isBetween(GenIds.WAREHOUSE_MIN, GenIds.WAREHOUSE_MAX);
            assertThat(byId.put(id, row)).as("仓库标识不重复").isNull();

            String cityCode = (String) value(WAREHOUSE, row, "city_code");
            int seq = (Integer) value(WAREHOUSE, row, "city_seq");
            City city = cities.get(cityCode);
            assertThat(city).as("仓库挂在库里有的地级行政区下面").isNotNull();
            assertThat(value(WAREHOUSE, row, "province_code")).isEqualTo(city.provinceCode());
            assertThat(value(WAREHOUSE, row, "district_code")).isNull();
            // 编码规则：WH-地级代码-三位市内序号
            String code = (String) value(WAREHOUSE, row, "warehouse_code");
            assertThat(code).matches("WH-\\d{6}-\\d{3}").isEqualTo(String.format("WH-%s-%03d", cityCode, seq));
            assertThat(codes.add(code)).as("仓库编码不重复").isTrue();
            seqOfCity.computeIfAbsent(cityCode, k -> new ArrayList<>()).add(seq);

            String name = (String) value(WAREHOUSE, row, "name");
            String address = (String) value(WAREHOUSE, row, "address");
            assertThat(name).startsWith("造数").hasSizeLessThanOrEqualTo(64);
            assertThat(address).contains("造数").hasSizeLessThanOrEqualTo(200);
            assertThat(value(WAREHOUSE, row, "address_norm")).isEqualTo(WarehouseNames.normalizeAddress(address));
            assertThat((LocalDateTime) value(WAREHOUSE, row, "created_at")).isBefore(asOf);
            assertThat((LocalDateTime) value(WAREHOUSE, row, "updated_at")).isBefore(asOf)
                    .isAfterOrEqualTo((LocalDateTime) value(WAREHOUSE, row, "created_at"));
        }
        // 唯一键 (city_code, city_seq)：每个城市的序号从 1 起连着排，没有重复、没有空档
        seqOfCity.forEach((city, seqs) -> {
            List<Integer> expected = new ArrayList<>();
            for (int i = 1; i <= seqs.size(); i++) {
                expected.add(i);
            }
            assertThat(seqs).as("%s 的市内序号", city).containsExactlyInAnyOrderElementsOf(expected);
        });

        int duplicates = 0;
        int merged = 0;
        for (Object[] row : rows.get(WAREHOUSE)) {
            long id = (Long) value(WAREHOUSE, row, "warehouse_id");
            String status = (String) value(WAREHOUSE, row, "status");
            Long dupOf = (Long) value(WAREHOUSE, row, "dup_of_id");
            Long mergedInto = (Long) value(WAREHOUSE, row, "merged_into_id");
            assertThat(mergedInto != null).as("只有已合并的仓库指向目标").isEqualTo(status.equals("MERGED"));
            if (mergedInto != null) {
                merged++;
                Object[] target = byId.get(mergedInto);
                assertThat(mergedInto).isNotEqualTo(id);
                assertThat(value(WAREHOUSE, target, "status")).as("合并到启用的仓库").isEqualTo("ENABLED");
                assertThat(value(WAREHOUSE, target, "city_code")).as("只能合并到同一个城市的仓库")
                        .isEqualTo(value(WAREHOUSE, row, "city_code"));
                assertThat(dupOf).as("合并以后疑似重复的标记清掉").isNull();
            }
            if (!status.equals("ENABLED")) {
                assertThat(dupOf).as("只有启用的仓库才比疑似重复").isNull();
                continue;
            }
            // 用主数据模块自己的判断办法再算一遍：和比它先建（标识比它小）的同市启用仓库比
            List<WarehouseDuplicates.Candidate> earlier = rows.get(WAREHOUSE).stream()
                    .filter(other -> value(WAREHOUSE, other, "city_code").equals(value(WAREHOUSE, row, "city_code"))
                            && "ENABLED".equals(value(WAREHOUSE, other, "status"))
                            && (Long) value(WAREHOUSE, other, "warehouse_id") < id)
                    .map(other -> new WarehouseDuplicates.Candidate((Long) value(WAREHOUSE, other, "warehouse_id"),
                            (String) value(WAREHOUSE, other, "address_norm")))
                    .toList();
            assertThat(WarehouseDuplicates.find(id, (String) value(WAREHOUSE, row, "address_norm"), earlier)
                    .orElse(null)).as("仓库 %d 的疑似重复标记", id).isEqualTo(dupOf);
            if (dupOf != null) {
                duplicates++;
            }
        }
        assertThat(duplicates).as("有疑似重复的仓库").isPositive();
        assertThat(merged).as("有已合并的仓库").isPositive();
    }

    @ParameterizedTest
    @EnumSource(ScaleTier.class)
    void 名称和别名_同一个城市里归一以后不重复_合并的仓库的词都改指目标(ScaleTier tier) {
        GenContext context = GenTestSupport.context(ScaleProfile.of(tier), 11);
        Map<TableSpec, List<Object[]>> rows = GenTestSupport.generateAll(generator, context);
        Map<Long, Object[]> warehouses = new HashMap<>();
        rows.get(WAREHOUSE).forEach(row -> warehouses.put((Long) value(WAREHOUSE, row, "warehouse_id"), row));
        Set<Object> aliasIds = new HashSet<>();
        Set<String> cityNorms = new HashSet<>();
        Map<Long, Integer> namesOf = new HashMap<>();
        Set<String> sources = new HashSet<>();

        for (Object[] word : rows.get(ALIAS)) {
            long aliasId = (Long) value(ALIAS, word, "alias_id");
            assertThat(aliasId).isBetween(GenIds.aliasIdMin(), GenIds.aliasIdMax());
            assertThat(aliasIds.add(aliasId)).isTrue();
            String text = (String) value(ALIAS, word, "alias");
            String norm = (String) value(ALIAS, word, "alias_norm");
            assertThat(text).hasSizeLessThanOrEqualTo(64);
            assertThat(norm).isEqualTo(WarehouseNames.normalize(text)).doesNotContain(" ")
                    .isEqualTo(norm.toLowerCase(java.util.Locale.ROOT));
            // 唯一键 (city_code, alias_norm)
            assertThat(cityNorms.add(value(ALIAS, word, "city_code") + "|" + norm))
                    .as("同一个城市里“%s”只指向一个仓库", text).isTrue();

            long warehouseId = (Long) value(ALIAS, word, "warehouse_id");
            Object[] warehouse = warehouses.get(warehouseId);
            assertThat(warehouse).as("词指向的仓库存在").isNotNull();
            assertThat(value(WAREHOUSE, warehouse, "status")).as("没有词指向已合并的仓库").isNotEqualTo("MERGED");
            assertThat(value(ALIAS, word, "city_code")).isEqualTo(value(WAREHOUSE, warehouse, "city_code"));

            String kind = (String) value(ALIAS, word, "kind");
            String source = (String) value(ALIAS, word, "source");
            sources.add(source);
            // 这个词原来是哪个仓库的（标识里带着）
            long originalWarehouseId = aliasId / 100;
            if (originalWarehouseId != warehouseId) {
                assertThat(value(WAREHOUSE, warehouses.get(originalWarehouseId), "merged_into_id"))
                        .isEqualTo(warehouseId);
                assertThat(kind).isEqualTo("ALIAS");
                assertThat(source).isEqualTo("MERGE");
            } else if (kind.equals("NAME")) {
                assertThat(source).isEqualTo("STANDARD");
                assertThat(text).isEqualTo(value(WAREHOUSE, warehouse, "name"));
                namesOf.merge(warehouseId, 1, Integer::sum);
            } else {
                assertThat(kind).isEqualTo("ALIAS");
                assertThat(source).isEqualTo("MANUAL");
            }
        }
        // 每个没有合并掉的仓库正好一个标准名称
        warehouses.forEach((id, warehouse) -> assertThat(namesOf.getOrDefault(id, 0)).as("仓库 %d 的标准名称个数", id)
                .isEqualTo("MERGED".equals(value(WAREHOUSE, warehouse, "status")) ? 0 : 1));
        assertThat(sources).containsExactlyInAnyOrder("STANDARD", "MANUAL", "MERGE");
    }

    @Test
    void 光看名字不知道是哪里的城市_名称前面带上省级的名称_地址够长() {
        // 只给“市辖区”“县”“自治区直辖县级行政区划”这三个城市
        List<City> vague = GenTestSupport.CITIES.stream().filter(c -> !c.label().equals(c.name())).toList();
        assertThat(vague).extracting(City::label).containsExactly("甲市市辖区", "戊市县", "庚自治区自治区直辖县级行政区划");
        GenContext context = new GenContext(ScaleProfile.of(ScaleTier.S), 1, GenTestSupport.AS_OF, () -> vague);
        List<Object[]> warehouses = GenTestSupport.generateAll(generator, context).get(WAREHOUSE);
        assertThat(warehouses).hasSize(30).allSatisfy(row -> {
            assertThat((String) value(WAREHOUSE, row, "name")).containsAnyOf("甲市", "戊市", "庚自治区");
            // 疑似重复的判断要求归一以后的地址至少 8 个字符
            assertThat(((String) value(WAREHOUSE, row, "address_norm")).length()).isGreaterThanOrEqualTo(8);
        });
        assertThat(warehouses.stream().filter(row -> value(WAREHOUSE, row, "dup_of_id") != null)).isNotEmpty();
    }

    @Test
    void 库里没有启用的地级行政区_或者太少放不下_说清楚() {
        GenContext empty = new GenContext(ScaleProfile.of(ScaleTier.S), 1, GenTestSupport.AS_OF, List::of);
        assertThatThrownBy(() -> GenTestSupport.generateAll(generator, empty))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("没有启用的地级行政区");

        // L 档 3,000 个仓库放在两个城市里，一个城市 1,500 个，市内序号超过三位数
        GenContext tooFew = new GenContext(ScaleProfile.of(ScaleTier.L), 1, GenTestSupport.AS_OF,
                () -> GenTestSupport.CITIES.subList(0, 2));
        assertThatThrownBy(() -> GenTestSupport.generateAll(generator, tooFew))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("放不下");
    }
}
