package com.sdp.datagen;

import com.sdp.datagen.core.DomainGenerator;
import com.sdp.datagen.core.PlannedDomain;
import com.sdp.datagen.core.TablePlan;
import com.sdp.datagen.domain.buyer.BuyerGenerator;
import com.sdp.datagen.domain.enterprise.EnterpriseGenerator;
import com.sdp.datagen.domain.warehouse.WarehouseGenerator;
import com.sdp.datagen.scale.ScaleAssumptions;
import java.util.List;

/**
 * 生成器的清单：现在能造的域，和表还没建、只登记了行数的域。新写的生成器登记在这里。
 */
public final class Domains {

    private static final String NOT_IN_SECTION_1 = "performance.md 第 1 节没有给能算出它的假设，没有算";

    private Domains() {
    }

    /**
     * 现在能造的域。顺序就是灌入的顺序：被别的域引用的排在前面（购买主体引用企业）。清理按相反的顺序。
     */
    public static List<DomainGenerator> generators() {
        return List.of(new EnterpriseGenerator(), new BuyerGenerator(), new WarehouseGenerator());
    }

    /**
     * 还造不了的域：表或者接口契约还没有，只按规模模型登记了要造多少行、在等哪个任务。
     * 哪个任务把表做出来了，就把这里对应的一项换成真正的生成器，登记到 {@link #generators()} 里。
     */
    public static List<PlannedDomain> planned() {
        return List.of(
                new PlannedDomain("masterdata", "品类、统计维度、材质和品牌", "T-M1-01、T-M1-02、T-M1-03",
                        profile -> List.of(TablePlan.unknown("品类树、品名、统计维度取值、材质、品牌", NOT_IN_SECTION_1))),
                new PlannedDomain("app-key", "下游企业的应用和密钥", "T-M2-01",
                        profile -> List.of(TablePlan.unknown("应用和密钥", NOT_IN_SECTION_1))),
                new PlannedDomain("material-mapping", "企业物料映射", "T-M2-09",
                        profile -> List.of(TablePlan.rows("企业物料映射", profile.materialMappings(),
                                "第 1 节：基线 4,000 万条；按下游企业数折算（自定），每家 "
                                        + ScaleAssumptions.BASELINE_MATERIAL_MAPPINGS
                                                / ScaleAssumptions.BASELINE_DOWNSTREAM + " 条"))),
                new PlannedDomain("sales", "销售明细", "T-M2-06、T-M2-07",
                        profile -> List.of(TablePlan.rows("销售明细", profile.salesRows(),
                                "第 1 节的单家日均乘家数乘天数，每天 " + profile.salesRowsPerDay() + " 行"))),
                new PlannedDomain("inventory", "库存明细", "T-M2-08",
                        profile -> List.of(TablePlan.rows("库存明细", profile.inventoryRows(),
                                "第 1 节的单家日均乘家数乘天数，每天 " + profile.inventoryRowsPerDay() + " 行"))),
                new PlannedDomain("upload", "上传报文（走上传接口灌入）", "T-M2-01、T-M2-02（网关的接口契约）、T-M2-06、T-M2-08",
                        profile -> List.of(
                                TablePlan.batches("销售上传报文", profile.salesUploadBatches(),
                                        "自定：每家每天报一次，按第 2.1 节单次不超过 "
                                                + ScaleAssumptions.UPLOAD_BATCH_MAX_ROWS + " 行拆开，至少这么多批"),
                                TablePlan.batches("库存上传报文", profile.inventoryUploadBatches(), "同上"))),
                new PlannedDomain("pool", "数据池、成员和名额日台账", "T-M3-06、T-M3-07",
                        profile -> List.of(
                                TablePlan.rows("数据池", profile.pools(), "第 4 节"),
                                TablePlan.unknown("数据池成员", "第 1 节没有写每个数据池有多少成员"
                                        + "（第 5.3 节只说测试时要有 20、200、2,000 三种成员数的数据池），没有算"),
                                TablePlan.rows("名额日台账", profile.quotaLedgerRows(),
                                        "第 1 节：基线每天 10 万行；按数据池数折算（自定），每个数据池每天 "
                                                + ScaleAssumptions.BASELINE_QUOTA_LEDGER_ROWS_PER_DAY
                                                        / ScaleAssumptions.BASELINE_POOLS + " 行"))),
                new PlannedDomain("fact", "企业日粒度事实", "T-M4-01、T-M4-02",
                        profile -> List.of(TablePlan.rows("企业日粒度事实", profile.factRows(),
                                "第 1 节：基线每天 950 万行；按下游企业数折算（自定），每家每天 "
                                        + ScaleAssumptions.BASELINE_FACT_ROWS_PER_DAY
                                                / ScaleAssumptions.BASELINE_DOWNSTREAM + " 行"))));
    }
}
