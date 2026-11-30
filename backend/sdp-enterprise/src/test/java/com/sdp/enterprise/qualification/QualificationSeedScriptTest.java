package com.sdp.enterprise.qualification;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.auth.Role;
import com.sdp.common.context.PortalSide;
import com.sdp.enterprise.SeedScript;
import com.sdp.ports.identity.stub.StubSeedAccounts;
import com.sdp.ports.identity.stub.StubSeedAccounts.SeedAccount;
import com.sdp.ports.identity.stub.StubSeedAccounts.SeedEnterprise;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * 种子脚本 deploy/seed/tidb/40-mill-qualification.sql 和登录替身的种子账号（StubSeedAccounts）一致：
 * 会话里上游的资格状态现在读资格表，替身给各家的状态是页面、端到端用例照着写的，两边对不上，登录进去看到的就变了。
 * 不连数据库，只读脚本。
 */
class QualificationSeedScriptTest {

    private static final SeedScript SCRIPT = SeedScript.loadFrom(QualificationSeedScenario.SCRIPT);

    /** 会话里的资格状态编码（原型的写法）对应资格表里的哪个状态。 */
    static QualificationStatus statusOf(String sessionCode) {
        return switch (sessionCode) {
            case "none" -> QualificationStatus.NONE;
            case "wait1" -> QualificationStatus.PENDING_FIRST;
            case "more" -> QualificationStatus.SUPPLEMENT;
            case "wait2" -> QualificationStatus.PENDING_SECOND;
            case "rejected" -> QualificationStatus.REJECTED;
            case "ok" -> QualificationStatus.APPROVED;
            case "paused" -> QualificationStatus.SUSPENDED;
            case "expired" -> QualificationStatus.EXPIRED;
            case "revoked" -> QualificationStatus.REVOKED;
            default -> throw new IllegalArgumentException("不认识的资格状态编码：" + sessionCode);
        };
    }

    private static Map<Long, Map<String, String>> qualifications() {
        return SCRIPT.rows("mill_qualification").stream()
                .collect(Collectors.toMap(row -> Long.parseLong(row.get("enterprise_id")), row -> row));
    }

    private static SeedAccount account(String name) {
        return StubSeedAccounts.find(name).orElseThrow();
    }

    @Test
    void 上游种子企业各家的资格状态_有没有钢材_和登录替身给的一致_没申请过的没有行() {
        Map<Long, Map<String, String>> rows = qualifications();
        Set<Long> expected = new HashSet<>();
        for (SeedEnterprise seed : StubSeedAccounts.enterprises()) {
            if (seed.upstreamProfile() == null) {
                assertThat(rows).as("%s 不是上游企业，不该有资格", seed.name()).doesNotContainKey(seed.enterpriseId());
                continue;
            }
            QualificationStatus status = statusOf(seed.upstreamProfile().qualStatus());
            Map<String, String> row = rows.get(seed.enterpriseId());
            if (status == QualificationStatus.NONE) {
                assertThat(row).as("%s 没有申请过，不该有行", seed.name()).isNull();
                continue;
            }
            expected.add(seed.enterpriseId());
            assertThat(row).as("%s 要有资格的行", seed.name()).isNotNull();
            assertThat(row.get("status")).as(seed.name()).isEqualTo(status.name());
            assertThat(row.get("enterprise_name")).isEqualTo(seed.name());
            assertThat(row.get("has_steel")).as("%s 有没有钢材资格", seed.name())
                    .isEqualTo(seed.upstreamProfile().hasSteelQual() ? "1" : "0");
            boolean steelCategory = SCRIPT.rows("qualification_category").stream()
                    .filter(category -> category.get("qualification_id").equals(row.get("qualification_id")))
                    .anyMatch(category -> category.get("steel").equals("1")
                            && category.get("status").equals("ACTIVE"));
            assertThat(steelCategory).as("%s 登记的资格大类里有没有钢材", seed.name())
                    .isEqualTo(seed.upstreamProfile().hasSteelQual());
            if (status == QualificationStatus.APPROVED) {
                assertThat(LocalDate.parse(row.get("valid_to"))).as("%s 的有效期至要远，测试环境里不要自己到期", seed.name())
                        .isAfter(LocalDate.of(2030, 12, 31));
            } else {
                assertThat(row.get("valid_to")).isNull();
            }
        }
        assertThat(rows.keySet()).isEqualTo(expected);
        assertThat(rows.values().stream().map(row -> row.get("status")).distinct())
                .as("已通过、待初审、已驳回三种状态都有").containsExactlyInAnyOrder("APPROVED", "PENDING_FIRST", "REJECTED");
    }

    @Test
    void 每张表都是已有的行不动_标识在种子专用的范围里_别的表里的行都挂在种子企业名下() {
        assertThat(SCRIPT.statements()).allMatch(statement -> statement.startsWith("INSERT IGNORE INTO "));
        assertThat(SCRIPT.tables()).containsExactlyElementsOf(QualificationSeedScenario.TABLES.keySet());

        Set<String> enterprises = qualifications().keySet().stream().map(String::valueOf).collect(Collectors.toSet());
        Set<String> applications = new HashSet<>();
        for (Map<String, String> row : SCRIPT.rows("qualification_application")) {
            applications.add(row.get("application_id"));
            assertThat(enterprises).contains(row.get("enterprise_id"));
        }
        for (String table : List.of("qualification_application_brand", "qualification_material",
                "qualification_category", "qualification_review")) {
            assertThat(SCRIPT.rows(table)).as(table).isNotEmpty()
                    .allMatch(row -> enterprises.contains(row.get("enterprise_id")));
        }
        for (String table : List.of("qualification_application_category", "qualification_application_material")) {
            assertThat(SCRIPT.rows(table)).as(table).isNotEmpty()
                    .allMatch(row -> applications.contains(row.get("application_id")));
        }
        Map<String, String> idColumns = Map.of("mill_qualification", "qualification_id",
                "qualification_application", "application_id", "qualification_application_brand", "brand_id",
                "qualification_material", "material_id", "qualification_review", "record_id");
        Set<Long> ids = new HashSet<>();
        idColumns.forEach((table, column) -> SCRIPT.rows(table).forEach(row -> {
            long id = Long.parseLong(row.get(column));
            assertThat(id).as(table + "." + column).isBetween(QualificationSeedScenario.FIRST_ID, 9_419_999L);
            assertThat(ids.add(id)).as("标识 %s 只用一次", id).isTrue();
        }));
    }

    @Test
    void 提交人是各家的企业管理员种子账号_初审和复核是两个不同的运营种子账号() {
        SeedAccount first = account("op_operator");
        SeedAccount second = account("op_super");
        for (Map<String, String> row : SCRIPT.rows("qualification_application")) {
            long enterpriseId = Long.parseLong(row.get("enterprise_id"));
            SeedAccount admin = StubSeedAccounts.all().stream()
                    .filter(seed -> seed.enterprise() != null && seed.enterprise().enterpriseId() == enterpriseId
                            && seed.rolesBySide().getOrDefault(PortalSide.UPSTREAM, Set.of())
                                    .contains(Role.UP_ADMIN.code()))
                    .findFirst().orElseThrow();
            assertThat(row.get("submitted_by")).isEqualTo(Long.toString(admin.userId()));
            assertThat(row.get("submitted_by_name")).isEqualTo(admin.userName());
            ApplicationStatus status = ApplicationStatus.valueOf(row.get("status"));
            if (status == ApplicationStatus.PENDING_FIRST) {
                assertThat(row.get("first_reviewer_id")).isNull();
                continue;
            }
            assertThat(row.get("first_reviewer_id")).isEqualTo(Long.toString(first.userId()));
            assertThat(row.get("first_reviewer_name")).isEqualTo(first.userName());
            if (status == ApplicationStatus.APPROVED) {
                assertThat(row.get("second_reviewer_id")).isEqualTo(Long.toString(second.userId()));
                assertThat(row.get("second_reviewer_name")).isEqualTo(second.userName());
            } else {
                assertThat(row.get("second_reviewer_id")).isNull();
            }
        }
    }
}
