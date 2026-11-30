package com.sdp.datagen.domain.warehouse;

import com.sdp.common.app.SdpDatabase;
import com.sdp.datagen.core.Allocation;
import com.sdp.datagen.core.DomainGenerator;
import com.sdp.datagen.core.GenContext;
import com.sdp.datagen.core.GenIds;
import com.sdp.datagen.core.GenRandom;
import com.sdp.datagen.core.ReferenceData.City;
import com.sdp.datagen.core.RowSink;
import com.sdp.datagen.core.TablePlan;
import com.sdp.datagen.core.TableSpec;
import com.sdp.datagen.scale.Apportion;
import com.sdp.datagen.scale.ScaleProfile;
import com.sdp.masterdata.region.WarehouseAlias;
import com.sdp.masterdata.region.WarehouseNames;
import com.sdp.masterdata.region.WarehouseStatus;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 标准仓库和它们的名称、别名。仓库挂在库里已有的、启用的地级行政区下面（只读行政区划，不造也不改）。
 *
 * <p>performance.md 第 1 节没有写标准仓库有多少，这里的数是造数工具自己定的〔自行决定〕：
 * 仓库数取下游企业数的 15%，至少 20 个（S 档 30 个，M 档 300 个，L 档 3,000 个）；平均每个城市 6 个仓库；
 * 每个城市的第一个仓库一定是启用的，其余的里面 85% 是普通的启用仓库、5% 启用但疑似和第一个仓库重复、
 * 7% 停用、3% 已经合并到第一个仓库；每个仓库有一个标准名称，另有 0 到 2 个别名。
 *
 * <p>造出来的行和主数据模块自己写出来的一样：
 * <ul>
 *   <li>仓库编码是 WH-地级代码-三位市内序号，市内序号从 1 起连着排；</li>
 *   <li>归一以后的名称、地址用主数据模块的 {@link WarehouseNames} 算；</li>
 *   <li>疑似重复：地址是同市第一个仓库的地址后面多了几个字，和主数据模块的判断办法一致，标记指向第一个仓库；</li>
 *   <li>已合并的仓库：状态是已合并、指向目标仓库，它的名称和别名都改指目标仓库、变成“合并迁入”的别名。</li>
 * </ul>
 *
 * <p>选哪些城市由种子和库里现有的行政区划一起决定：行政区划变了（比如同步了新的一期），选出来的城市会不一样。
 */
public final class WarehouseGenerator implements DomainGenerator {

    public static final TableSpec WAREHOUSE = TableSpec.of(SdpDatabase.BIZ, "md_warehouse", "warehouse_id",
            "warehouse_code", "name", "province_code", "city_code", "district_code", "city_seq", "address",
            "address_norm", "status", "dup_of_id", "merged_into_id", "created_by", "created_at", "updated_by",
            "updated_at");
    public static final TableSpec ALIAS = TableSpec.of(SdpDatabase.BIZ, "md_warehouse_alias", "alias_id",
            "warehouse_id", "city_code", "alias", "alias_norm", "kind", "source", "created_by", "created_at");

    static final int WAREHOUSE_PERMILLE_OF_DOWNSTREAM = 150;
    static final int MIN_WAREHOUSES = 20;
    static final int WAREHOUSES_PER_CITY = 6;
    /** 仓库编码里的市内序号是三位数。 */
    static final int MAX_CITY_SEQ = 999;
    /** 每个单元多少个仓库。 */
    static final int UNIT_SIZE = 500;

    /** 一个仓库是哪一种。 */
    public enum Kind {
        /** 所在城市的第一个仓库，一定启用。疑似重复和合并都指向它 */
        ANCHOR(0),
        PLAIN(850),
        /** 启用，地址和第一个仓库基本一样 */
        DUPLICATE(50),
        DISABLED(70),
        /** 已经合并到第一个仓库 */
        MERGED(30);

        private final int permille;

        Kind(int permille) {
            this.permille = permille;
        }
    }

    /** 这一次造的仓库怎么排：造多少个、落在哪些城市、每个仓库是哪一种。 */
    public static final class Layout {

        private final int warehouses;
        private final List<City> cities;
        private final Allocation kinds;

        private Layout(GenContext context) {
            this.warehouses = WarehouseGenerator.warehouses(context.profile());
            List<City> all = context.cities();
            if (all.isEmpty()) {
                throw new IllegalStateException("库里没有启用的地级行政区，标准仓库没有地方挂。先把迁移执行完（行政区划的初始数据在迁移里）");
            }
            int cityCount = Math.min(all.size(), Math.max(1, warehouses / WAREHOUSES_PER_CITY));
            if ((warehouses + cityCount - 1) / cityCount > MAX_CITY_SEQ) {
                throw new IllegalStateException("启用的地级行政区只有 " + all.size() + " 个，放不下 " + warehouses
                        + " 个仓库（一个城市最多 " + MAX_CITY_SEQ + " 个）");
            }
            GenRandom random = context.random();
            // 按一个由种子定的顺序挑城市，挑出来以后按代码排好
            this.cities = all.stream()
                    .sorted(Comparator.comparingLong((City city) -> random.bits("warehouse.city",
                            Long.parseLong(city.cityCode()), 0)).thenComparing(City::cityCode))
                    .limit(cityCount).sorted(Comparator.comparing(City::cityCode)).toList();
            Kind[] values = Kind.values();
            int[] weights = new int[values.length];
            for (int i = 0; i < values.length; i++) {
                weights[i] = values[i].permille;
            }
            this.kinds = Allocation.of(Apportion.split(warehouses - cityCount, weights),
                    random.bits("warehouse.kind", 0, 0));
        }

        public int warehouses() {
            return warehouses;
        }

        /** 仓库落在哪些城市，按代码从小到大。 */
        public List<City> cities() {
            return cities;
        }

        public City cityOf(int w) {
            return cities.get(w % cities.size());
        }

        /** 第 w 个仓库在它所在城市里的序号，从 1 起。 */
        public int citySeqOf(int w) {
            return w / cities.size() + 1;
        }

        public Kind kindOf(int w) {
            return w < cities.size() ? Kind.ANCHOR : Kind.values()[kinds.classOf(w - cities.size())];
        }

        /** 第 w 个仓库所在城市的第一个仓库是第几个。 */
        public int anchorOf(int w) {
            return w % cities.size();
        }
    }

    @Override
    public String name() {
        return "warehouse";
    }

    @Override
    public String title() {
        return "标准仓库";
    }

    @Override
    public List<TableSpec> tables() {
        return List.of(WAREHOUSE, ALIAS);
    }

    @Override
    public List<TablePlan> plan(ScaleProfile profile) {
        int warehouses = warehouses(profile);
        long words = 0;
        for (int w = 0; w < warehouses; w++) {
            words += 1 + aliasCount(w);
        }
        return List.of(
                TablePlan.of(WAREHOUSE, warehouses, "自定：下游企业数的 15%，至少 " + MIN_WAREHOUSES + " 个（第 1 节没有写）"),
                TablePlan.of(ALIAS, words, "自定：每个仓库一个标准名称，另有 0 到 2 个别名"));
    }

    @Override
    public int units(GenContext context) {
        return (warehouses(context.profile()) + UNIT_SIZE - 1) / UNIT_SIZE;
    }

    @Override
    public void generate(GenContext context, int unit, RowSink sink) {
        Layout layout = layout(context);
        int from = unit * UNIT_SIZE;
        int to = Math.min(layout.warehouses(), from + UNIT_SIZE);
        List<Object[]> warehouses = new ArrayList<>();
        List<Object[]> words = new ArrayList<>();
        GenRandom random = context.random();
        for (int w = from; w < to; w++) {
            City city = layout.cityOf(w);
            Kind kind = layout.kindOf(w);
            int seq = layout.citySeqOf(w);
            long warehouseId = warehouseId(w);
            long anchorId = warehouseId(layout.anchorOf(w));
            String name = name(city, seq);
            String address = kind == Kind.DUPLICATE ? address(city, layout.anchorOf(w)) + "东门" : address(city, w);
            WarehouseStatus status = switch (kind) {
                case DISABLED -> WarehouseStatus.DISABLED;
                case MERGED -> WarehouseStatus.MERGED;
                default -> WarehouseStatus.ENABLED;
            };
            LocalDateTime createdAt = context.windowStart().atStartOfDay()
                    .minusDays(random.between("warehouse.createdAt", w, 0, 10, 300)).plusHours(9)
                    .plusMinutes(random.below("warehouse.createdAt", w, 1, 480));
            boolean changed = kind == Kind.DISABLED || kind == Kind.MERGED;
            LocalDateTime updatedAt = !changed ? createdAt
                    : context.asOfStart().minusDays(random.between("warehouse.updatedAt", w, 0, 1, 9)).plusHours(14);
            warehouses.add(new Object[] {warehouseId, String.format("WH-%s-%03d", city.cityCode(), seq), name,
                    city.provinceCode(), city.cityCode(), null, seq, address,
                    WarehouseNames.normalizeAddress(address), status.name(),
                    kind == Kind.DUPLICATE ? anchorId : null, kind == Kind.MERGED ? anchorId : null,
                    GenIds.OPERATOR_A, createdAt, changed ? GenIds.OPERATOR_B : GenIds.OPERATOR_A, updatedAt});

            List<String> texts = new ArrayList<>();
            texts.add(name);
            int aliases = aliasCount(w);
            if (aliases >= 1) {
                texts.add(city.label() + GenIds.NAME_PREFIX + seq + "库");
            }
            if (aliases >= 2) {
                texts.add("ZS" + city.label() + " " + seq + " 仓");
            }
            for (int k = 0; k < texts.size(); k++) {
                String text = texts.get(k);
                boolean standardName = k == 0 && kind != Kind.MERGED;
                WarehouseAlias.Source source = kind == Kind.MERGED ? WarehouseAlias.Source.MERGE
                        : k == 0 ? WarehouseAlias.Source.STANDARD : WarehouseAlias.Source.MANUAL;
                words.add(new Object[] {GenIds.aliasId(warehouseId, k), kind == Kind.MERGED ? anchorId : warehouseId,
                        city.cityCode(), text, WarehouseNames.normalize(text),
                        (standardName ? WarehouseAlias.Kind.NAME : WarehouseAlias.Kind.ALIAS).name(), source.name(),
                        GenIds.OPERATOR_A, createdAt});
            }
        }
        sink.write(WAREHOUSE, warehouses);
        sink.write(ALIAS, words);
    }

    public static Layout layout(GenContext context) {
        return new Layout(context);
    }

    /** 这一档规模造多少个标准仓库。 */
    public static int warehouses(ScaleProfile profile) {
        return Math.max(MIN_WAREHOUSES,
                Math.round(profile.downstreamEnterprises() * WAREHOUSE_PERMILLE_OF_DOWNSTREAM / 1000f));
    }

    /** 第 w 个仓库（从 0 起）的标识。 */
    public static long warehouseId(int w) {
        long id = GenIds.WAREHOUSE_MIN + w;
        if (id > GenIds.WAREHOUSE_MAX) {
            throw new IllegalArgumentException("仓库太多，超出了造数仓库的标识段");
        }
        return id;
    }

    /** 第 w 个仓库除了标准名称以外有几个别名。 */
    static int aliasCount(int w) {
        return w % 3;
    }

    private static String name(City city, int seq) {
        return GenIds.NAME_PREFIX + city.label() + String.format("%02d", seq) + "号库";
    }

    /** 地址以“号”结尾：1 号不是 10 号的开头，不同仓库的地址不会互相被判成疑似重复。 */
    private static String address(City city, int w) {
        return city.fullName() + GenIds.NAME_PREFIX + "大道" + (w + 1) + "号";
    }
}
