package com.sdp.enterprise.qualification;

import static com.sdp.enterprise.EnterpriseTestKit.as;

import com.sdp.common.auth.Role;
import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.PortalSide;
import com.sdp.common.id.IdGenerator;
import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.qualification.FirstReviewCommand.BrandLink;
import com.sdp.enterprise.qualification.FirstReviewCommand.CategoryConclusion;
import com.sdp.enterprise.qualification.FirstReviewCommand.MaterialCheck;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredBrand;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredCategory;
import com.sdp.enterprise.qualification.QualificationSubmission.DeclaredMaterial;
import com.sdp.ports.certification.CertificationStatus;
import com.sdp.ports.identity.stub.StubSeedAccounts;
import com.sdp.ports.identity.stub.StubSeedAccounts.SeedAccount;
import com.sdp.ports.identity.stub.StubSeedAccounts.SeedEnterprise;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 种子企业的厂家资格是怎么来的：用种子账号把申请、初审、复核真的走一遍（时钟和标识固定），再把写进八张表的行原样导成
 * deploy/seed/tidb/40-mill-qualification.sql。这样种子的每一行都是本模块的代码自己写出来的样子，各个接口读它不会对不上。
 *
 * <p>各家走到哪一步，要和登录替身（StubSeedAccounts）给各家的资格状态一致：
 * 虚构甲钢铁（9200001）已通过、有钢材大类；虚构乙五金（9200002）已通过、只有非钢材大类；虚构丙建材（9200003）没有申请过，
 * 一行都没有；虚构丁机电（9200004）提交了、待初审；虚构戊化工（9200005）初审驳回；虚构辛实业（9200021）已通过、有钢材大类。
 *
 * <p>改了这里（或者改了资格模块写表的方式）以后，QualificationSeedScriptIT 会说脚本和生成的不一样，
 * 并把新生成的全文写到 target/40-mill-qualification.generated.sql，核对以后拿它替换脚本。
 */
final class QualificationSeedScenario {

    /** 种子脚本，相对仓库根目录。 */
    static final String SCRIPT = "deploy/seed/tidb/40-mill-qualification.sql";

    /** 种子行的标识从这里起连号（资格、申请、材料、品牌行、记录共用一串），在种子数据专用的范围里。 */
    static final long FIRST_ID = 9_410_001L;

    /** 种子里已通过的资格的有效期至。故意给得远：测试环境里的种子资格不要过一阵自己到期。 */
    static final LocalDate VALID_TO = LocalDate.of(2031, 12, 31);

    static final long JIA = 9_200_001L;
    static final long YI = 9_200_002L;
    static final long BING = 9_200_003L;
    static final long DING = 9_200_004L;
    static final long WU = 9_200_005L;
    static final long XIN = 9_200_021L;

    /** 脚本往里写的八张表（材料清单的配置是迁移给的，不在里面），和各自的主键。先写被别的表指着的。 */
    static final Map<String, String> TABLES = new LinkedHashMap<>();

    static {
        TABLES.put("mill_qualification", "qualification_id");
        TABLES.put("qualification_application", "application_id");
        TABLES.put("qualification_application_category", "application_id, submit_seq, category_code");
        TABLES.put("qualification_application_brand", "brand_id");
        TABLES.put("qualification_material", "material_id");
        TABLES.put("qualification_application_material", "application_id, submit_seq, material_id");
        TABLES.put("qualification_category", "qualification_id, category_code");
        TABLES.put("qualification_review", "record_id");
    }

    private static final byte[] PDF = "%PDF-1.4\n% 种子数据：虚构的证明材料，不是真的文件\n".getBytes(StandardCharsets.UTF_8);
    private static final DateTimeFormatter MILLIS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private static final String HEADER = """
            -- 种子数据：替身种子企业的厂家资格（T-M1-08，OQ-145）。
            --
            -- 只给测试环境用，不是迁移脚本，生产环境不执行。企业和 10-enterprise.sql 是同一批虚构的企业。
            -- 各家的资格走到哪一步，和登录替身（backend/sdp-ports 的 StubSeedAccounts，清单在 deploy/seed-accounts.txt）一致：
            --   9200001 虚构甲钢铁：已通过，资格大类是建筑钢材、热轧板卷（有钢材）
            --   9200002 虚构乙五金：已通过，资格大类是配套辅材（没有钢材）
            --   9200003 虚构丙建材：没有申请过，这里一行都没有
            --   9200004 虚构丁机电：提交了申请，待初审
            --   9200005 虚构戊化工：初审驳回
            --   9200021 虚构辛实业：已通过，资格大类是管材（有钢材）
            --
            -- 这个脚本是生成的，不要手改：backend/sdp-enterprise 的测试 QualificationSeedScenario 用种子账号把申请、初审、
            -- 复核真的走一遍（时钟和标识固定），把写进八张表的行原样导出来；QualificationSeedScriptIT 保证脚本和生成的一致，
            -- QualificationSeedScriptTest 保证各家的状态和登录替身一致。要改种子就改那个类，再照测试的提示替换这个文件。
            --
            -- 用法（库名在命令行里给，脚本里的表名不带库名）：
            --   cd deploy && bash -c '. ./lib.sh; load_env; tidb_root sdp_biz < seed/tidb/40-mill-qualification.sql'
            -- 要在迁移（V130 至 V139 建表）和 10-enterprise.sql 之后执行。
            --
            -- 可以重复执行：每张表都是已经有行的不动，测试时改过的状态（比如把一家暂停了）不会被冲掉；少了的行补回来。
            --
            -- 约定：
            --   标识从 9410001 起连号（资格、申请、材料、品牌行、审核记录共用一串），在种子数据专用的范围里；
            --   提交人是各家的企业管理员种子账号，初审是 op_operator（9100031），复核是 op_super（9100036）；
            --   已通过的三家有效期至 2031-12-31，故意给得远，测试环境里不会过一阵自己到期；
            --   证明材料只有表里的行，对象存储里没有对应的文件（种子脚本放不了文件），页面上列得出来、打不开；
            --   申报的品牌名带“虚构”二字，和 30-mill-brand.sql 里照原型抄的品牌不是一回事，品牌字典里没有它们。
            """;

    private final QualificationFixture fx;

    private QualificationSeedScenario(QualificationFixture fx) {
        this.fx = fx;
    }

    /** 从 {@link #FIRST_ID} 起连号的标识。 */
    static IdGenerator ids() {
        AtomicLong next = new AtomicLong(FIRST_ID);
        return next::getAndIncrement;
    }

    /** 在这套装配上把各家的流程走一遍。表要是空的（材料清单的初始内容要在）。 */
    static void run(QualificationFixture fx) {
        QualificationSeedScenario scenario = new QualificationSeedScenario(fx);
        for (SeedEnterprise enterprise : StubSeedAccounts.enterprises()) {
            fx.certification.put(enterprise.enterpriseId(), enterprise.name(),
                    "XXSEED00000" + enterprise.enterpriseId(), CertificationStatus.CERTIFIED);
        }
        scenario.approved(JIA, "2026-01-06 09:20", "2026-01-07 14:00", "2026-01-08 10:30", "虚构甲钢",
                new Declared("CONSTRUCTION_STEEL", "建筑钢材", 700101L, 700102L, 700103L),
                new Declared("HOT_ROLLED_COIL", "热轧板卷", 700201L));
        scenario.approved(YI, "2026-01-06 10:10", "2026-01-07 15:00", "2026-01-08 11:00", "虚构乙五金",
                new Declared("AUX_MATERIAL", "配套辅材", 700901L, 700902L));
        scenario.at("2026-11-25 14:00");
        scenario.submit(DING, "虚构丁机电", new Declared("AUX_MATERIAL", "配套辅材", 700902L));
        scenario.at("2026-11-10 09:20");
        long rejected = scenario.submit(WU, "虚构戊化工", new Declared("AUX_MATERIAL", "配套辅材", 700901L));
        scenario.at("2026-11-12 15:00");
        as(operator("op_operator"), () -> fx.reviews.firstReview(rejected,
                new FirstReviewCommand(ReviewResult.REJECT, "营业执照的经营范围里没有相应产品的生产、制造或加工，不能认定有自己的生产能力",
                        Map.of(), List.of(), List.of(), List.of(), List.of(), null)));
        scenario.approved(XIN, "2026-01-06 11:10", "2026-01-07 16:00", "2026-01-08 11:30", "虚构辛实业",
                new Declared("PIPE", "管材", 700501L, 700502L));
    }

    /** 把八张表里现在的行导成种子脚本的全文。 */
    static String render(JdbcTemplate jdbc, QualificationItDb db) {
        Map<String, String> actual = tableNames(db);
        StringBuilder script = new StringBuilder(HEADER);
        TABLES.forEach((table, key) -> {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT * FROM " + actual.get(table) + " ORDER BY " + key);
            if (rows.isEmpty()) {
                return;
            }
            script.append("\nINSERT IGNORE INTO ").append(table).append("\n    (")
                    .append(String.join(", ", rows.get(0).keySet())).append(")\nVALUES\n");
            List<String> lines = new ArrayList<>();
            for (Map<String, Object> row : rows) {
                lines.add("    (" + String.join(", ", row.values().stream().map(QualificationSeedScenario::literal)
                        .toList()) + ")");
            }
            script.append(String.join(",\n", lines)).append(";\n");
        });
        return script.toString();
    }

    /** 正式的表名到这套临时表的表名。 */
    static Map<String, String> tableNames(QualificationItDb db) {
        Map<String, String> names = new LinkedHashMap<>();
        names.put("mill_qualification", db.tables().qualification());
        names.put("qualification_application", db.tables().application());
        names.put("qualification_application_category", db.tables().declared());
        names.put("qualification_application_brand", db.tables().brand());
        names.put("qualification_material", db.tables().material());
        names.put("qualification_application_material", db.tables().usage());
        names.put("qualification_category", db.tables().category());
        names.put("qualification_review", db.tables().review());
        return names;
    }

    private static String literal(Object value) {
        if (value == null) {
            return "NULL";
        }
        if (value instanceof Number || value instanceof Boolean) {
            return value instanceof Boolean flag ? (flag ? "1" : "0") : value.toString();
        }
        if (value instanceof LocalDateTime time) {
            return "'" + MILLIS.format(time) + "'";
        }
        if (value instanceof Timestamp time) {
            return "'" + MILLIS.format(time.toLocalDateTime()) + "'";
        }
        String text = value.toString();
        if (text.contains("'") || text.contains("\\") || text.contains("\n") || text.contains(";")) {
            throw new IllegalStateException("种子的值里不要带引号、反斜杠、换行、分号：" + text);
        }
        return "'" + text + "'";
    }

    /** 申报的一个大类：编码、名称（只用来起文件名）、自产品名。 */
    private record Declared(String code, String name, Long... productIds) {
    }

    private void at(String time) {
        LocalDateTime target = LocalDateTime.parse(time.replace(' ', 'T'));
        fx.clock.advance(Duration.between(EnterpriseTime.now(fx.clock), target));
    }

    /** 企业管理员上传材料、提交申请，返回申请标识。时钟停在调用时的那一刻，提交在十分钟以后。 */
    private long submit(long enterpriseId, String brand, Declared... declared) {
        CurrentUser admin = admin(enterpriseId);
        List<DeclaredMaterial> materials = new ArrayList<>();
        materials.add(new DeclaredMaterial(upload(admin, "营业执照.pdf"), QualificationFixture.ITEM_LICENSE, null));
        materials.add(new DeclaredMaterial(upload(admin, "排污许可证.pdf"), QualificationFixture.ITEM_CAPACITY, null));
        materials.add(new DeclaredMaterial(upload(admin, "商标注册证.pdf"), QualificationFixture.ITEM_BRAND, null));
        List<DeclaredCategory> categories = new ArrayList<>();
        List<String> codes = new ArrayList<>();
        for (Declared category : declared) {
            boolean steel = fx.categories.lookup(List.of(category.code())).get(category.code()).steel();
            materials.add(new DeclaredMaterial(
                    upload(admin, (steel ? "产品质量证明书-" : "产品检验报告-") + category.name() + ".pdf"),
                    steel ? QualificationFixture.ITEM_STEEL : QualificationFixture.ITEM_NON_STEEL, category.code()));
            categories.add(new DeclaredCategory(category.code(), List.of(category.productIds())));
            codes.add(category.code());
        }
        fx.clock.advance(Duration.ofMinutes(10));
        QualificationSubmission submission = new QualificationSubmission(categories,
                List.of(new DeclaredBrand(brand, codes, BrandProofType.TRADEMARK_CERTIFICATE, List.of())),
                materials, List.of(), true);
        return QualificationFixture.call(admin, () -> fx.applications.submit(submission)).application()
                .application().applicationId();
    }

    /** 走完申请、初审通过、复核通过。三个时刻：开始上传、初审、复核。 */
    private void approved(long enterpriseId, String uploadAt, String firstAt, String secondAt, String brand,
            Declared... declared) {
        at(uploadAt);
        long applicationId = submit(enterpriseId, brand, declared);
        at(firstAt);
        CurrentUser first = operator("op_operator");
        ApplicationView view = QualificationFixture.call(first, () -> fx.reviews.detail(applicationId)).view();
        Map<ReviewCheck, Boolean> checks = new EnumMap<>(ReviewCheck.class);
        for (ReviewCheck check : ReviewCheck.values()) {
            checks.put(check, true);
        }
        FirstReviewCommand command = new FirstReviewCommand(ReviewResult.PASS,
                "材料齐全，自产品类与申报一致，品牌的商标注册人是本企业", checks,
                view.materials().stream().map(m -> new MaterialCheck(m.materialId(), MaterialVerdict.MATCHED))
                        .toList(),
                view.categories().stream().map(c -> new CategoryConclusion(c.categoryCode(),
                        CategoryDecision.REGISTER, c.declaredProductIds())).toList(),
                view.brands().stream().map(b -> new BrandLink(b.brandId(), true)).toList(), List.of(), VALID_TO);
        as(first, () -> fx.reviews.firstReview(applicationId, command));
        at(secondAt);
        as(operator("op_super"), () -> fx.reviews.secondReview(applicationId, ReviewResult.PASS, "复核无异议"));
    }

    private long upload(CurrentUser admin, String fileName) {
        return QualificationFixture.call(admin, () -> fx.applications.upload(fileName, "application/pdf", PDF))
                .materialId();
    }

    /** 这家种子企业在上游厂家端的企业管理员。 */
    private static CurrentUser admin(long enterpriseId) {
        SeedAccount seed = StubSeedAccounts.all().stream()
                .filter(account -> account.enterprise() != null
                        && account.enterprise().enterpriseId() == enterpriseId
                        && account.rolesBySide().getOrDefault(PortalSide.UPSTREAM, java.util.Set.of())
                                .contains(Role.UP_ADMIN.code()))
                .findFirst().orElseThrow();
        return new CurrentUser(seed.userId(), enterpriseId, PortalSide.UPSTREAM,
                seed.rolesBySide().get(PortalSide.UPSTREAM), seed.account(), seed.userName());
    }

    private static CurrentUser operator(String account) {
        SeedAccount seed = StubSeedAccounts.find(account).orElseThrow();
        return new CurrentUser(seed.userId(), null, PortalSide.PLATFORM, seed.rolesBySide().get(PortalSide.PLATFORM),
                seed.account(), seed.userName());
    }
}
