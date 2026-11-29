package com.sdp.enterprise;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.context.PortalSide;
import com.sdp.ports.identity.stub.StubSeedAccounts;
import com.sdp.ports.identity.stub.StubSeedAccounts.SeedAccount;
import com.sdp.ports.identity.stub.StubSeedAccounts.SeedEnterprise;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * 种子脚本 deploy/seed/tidb/10-enterprise.sql 和登录替身的种子账号（StubSeedAccounts）一致：
 * 企业表里的身份以脚本为准，登录态里的身份以种子账号为准，两边对不上，登录进去就会看到“企业不存在”。
 */
class EnterpriseSeedScriptTest {

    private static final SeedScript SCRIPT = SeedScript.load();

    private static boolean has(SeedEnterprise enterprise, PortalSide side) {
        return StubSeedAccounts.all().stream().filter(seed -> enterprise.equals(seed.enterprise()))
                .anyMatch(seed -> seed.rolesBySide().containsKey(side));
    }

    private static Map<Long, Map<String, String>> byId(String table, String idColumn) {
        return SCRIPT.rows(table).stream()
                .collect(Collectors.toMap(row -> Long.parseLong(row.get(idColumn)), row -> row));
    }

    @Test
    void 有身份的种子企业都有档案_名称和身份与种子账号一致_没有身份的没有行_也没有多出来的企业() {
        Map<Long, Map<String, String>> profiles = byId("enterprise", "enterprise_id");
        Set<Long> expected = new HashSet<>();
        for (SeedEnterprise enterprise : StubSeedAccounts.enterprises()) {
            boolean upstream = has(enterprise, PortalSide.UPSTREAM);
            boolean downstream = has(enterprise, PortalSide.DOWNSTREAM);
            if (!upstream && !downstream) {
                assertThat(profiles).as("%s 没有开通任何身份，不该有档案", enterprise.name())
                        .doesNotContainKey(enterprise.enterpriseId());
                continue;
            }
            expected.add(enterprise.enterpriseId());
            Map<String, String> row = profiles.get(enterprise.enterpriseId());
            assertThat(row).as("%s 要有档案", enterprise.name()).isNotNull();
            assertThat(row.get("name")).isEqualTo(enterprise.name());
            assertThat(row.get("upstream_identity")).as("%s 的上游身份", enterprise.name())
                    .isEqualTo(upstream ? "1" : "0");
            assertThat(row.get("downstream_identity")).as("%s 的下游身份", enterprise.name())
                    .isEqualTo(downstream ? "1" : "0");
        }
        assertThat(profiles.keySet()).isEqualTo(expected);
        assertThat(expected).as("种子账号里有上游、下游、双身份的企业").hasSizeGreaterThanOrEqualTo(3);
    }

    @Test
    void 档案的每一列都是代码认得的值_统一社会信用代码是编的_互不相同() {
        List<Map<String, String>> rows = SCRIPT.rows("enterprise");
        for (Map<String, String> row : rows) {
            EnterpriseType.valueOf(row.get("enterprise_type"));
            if (row.get("source") != null) {
                EnterpriseSource.valueOf(row.get("source"));
            }
            assertThat(row.get("name")).contains("虚构");
            assertThat(row.get("credit_code")).matches("XXSEED[0-9]{12}").endsWith(row.get("enterprise_id"));
            assertThat(row.get("profile_version")).isEqualTo("1");
        }
        assertThat(rows.stream().map(row -> row.get("credit_code")).distinct()).hasSameSizeAs(rows);
    }

    @Test
    void 有下游身份的企业都有板块状态_没有下游身份的没有_状态和事件对得上() {
        Map<Long, Map<String, String>> statuses = byId("enterprise_downstream_status", "enterprise_id");
        Set<Long> downstream = StubSeedAccounts.enterprises().stream()
                .filter(enterprise -> has(enterprise, PortalSide.DOWNSTREAM)).map(SeedEnterprise::enterpriseId)
                .collect(Collectors.toSet());
        assertThat(statuses.keySet()).isEqualTo(downstream);

        List<Map<String, String>> events = SCRIPT.rows("enterprise_status_event");
        for (Map<String, String> status : statuses.values()) {
            com.sdp.enterprise.status.SectorStatus.valueOf(status.get("status"));
            List<Map<String, String>> own = events.stream()
                    .filter(event -> event.get("enterprise_id").equals(status.get("enterprise_id"))).toList();
            assertThat(own).as("每变一次状态一条事件，版本号从 1 连到现在的版本号")
                    .extracting(event -> event.get("status_version"))
                    .containsExactlyElementsOf(java.util.stream.IntStream
                            .rangeClosed(1, Integer.parseInt(status.get("status_version")))
                            .mapToObj(String::valueOf).toList());
            assertThat(own.get(own.size() - 1).get("to_status")).isEqualTo(status.get("status"));
            assertThat(own).as("种子事件都是已经发出的，环境起来以后不补发").allSatisfy(event -> {
                assertThat(event.get("dispatch_state")).isEqualTo("1");
                assertThat(event.get("dispatched_at")).isNotNull();
                com.sdp.enterprise.status.SectorTransition.valueOf(event.get("transition"));
            });
        }
        assertThat(events).extracting(event -> event.get("enterprise_id")).allMatch(
                id -> downstream.contains(Long.parseLong(id)));
        assertThat(events.stream().map(event -> event.get("event_id")).distinct()).hasSameSizeAs(events);
    }

    @Test
    void 有上游身份的企业都有一个购买主体_没有上游身份的没有_名称同企业() {
        Map<Long, Map<String, String>> buyers = byId("buyer", "principal_enterprise_id");
        Map<Long, Map<String, String>> profiles = byId("enterprise", "enterprise_id");
        Set<Long> upstream = StubSeedAccounts.enterprises().stream()
                .filter(enterprise -> has(enterprise, PortalSide.UPSTREAM)).map(SeedEnterprise::enterpriseId)
                .collect(Collectors.toSet());
        assertThat(buyers.keySet()).isEqualTo(upstream);
        buyers.forEach((enterpriseId, buyer) -> {
            assertThat(buyer.get("name")).isEqualTo(profiles.get(enterpriseId).get("name"));
            assertThat(buyer.get("buyer_type")).isEqualTo("SINGLE");
            assertThat(buyer.get("status")).isEqualTo("ACTIVE");
            assertThat(Long.parseLong(buyer.get("buyer_id"))).isEqualTo(enterpriseId + 100_000);
        });
    }

    @Test
    void 脚本只往这四张表里插行_可以重复执行_不删不改别的() {
        assertThat(SCRIPT.tables()).containsExactly("enterprise", "enterprise_downstream_status",
                "enterprise_status_event", "buyer");
        assertThat(SCRIPT.statements()).hasSize(4).allSatisfy(statement -> {
            assertThat(statement).startsWith("INSERT");
            assertThat(statement.contains("INSERT IGNORE") || statement.contains("ON DUPLICATE KEY UPDATE"))
                    .as("重复执行不能报主键重复").isTrue();
            assertThat(statement).doesNotContainIgnoringCase("DELETE").doesNotContainIgnoringCase("TRUNCATE")
                    .doesNotContainIgnoringCase("DROP ").doesNotContain("sdp_biz.");
        });
    }

    @Test
    void 种子企业不在迁移脚本里() {
        for (String script : List.of("V50__enterprise.sql", "V51__enterprise_downstream_status.sql",
                "V52__enterprise_status_event.sql", "V53__buyer.sql", "V54__buyer_member.sql")) {
            assertThat(RepoFiles.read("deploy/migration/tidb/biz/" + script)).doesNotContain("INSERT")
                    .doesNotContain("9200");
        }
        for (SeedAccount seed : StubSeedAccounts.all()) {
            if (seed.enterprise() != null) {
                assertThat(seed.enterprise().enterpriseId()).isBetween(9_200_001L, 9_299_999L);
            }
        }
    }
}
