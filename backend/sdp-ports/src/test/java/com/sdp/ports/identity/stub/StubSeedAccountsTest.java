package com.sdp.ports.identity.stub;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.auth.LoginAccount;
import com.sdp.common.auth.Role;
import com.sdp.common.context.PortalSide;
import com.sdp.ports.identity.stub.StubSeedAccounts.SeedAccount;
import com.sdp.ports.identity.stub.StubSeedAccounts.SeedEnterprise;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * 种子账号的覆盖面，以及和给人看的清单 deploy/seed-accounts.txt 一致。
 */
class StubSeedAccountsTest {

    private static Path repoRoot() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null) {
            if (Files.isDirectory(dir.resolve("deploy")) && Files.isDirectory(dir.resolve("backend"))) {
                return dir;
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("找不到仓库的根目录");
    }

    private static List<SeedAccount> withQualStatus(String status, boolean hasSteel) {
        return StubSeedAccounts.all().stream()
                .filter(seed -> seed.enterprise() != null && seed.enterprise().upstreamProfile() != null)
                .filter(seed -> seed.rolesBySide().containsKey(PortalSide.UPSTREAM))
                .filter(seed -> seed.enterprise().upstreamProfile().qualStatus().equals(status)
                        && seed.enterprise().upstreamProfile().hasSteelQual() == hasSteel)
                .toList();
    }

    @Test
    void 给人看的清单和种子数据一致() throws IOException {
        List<String> table = Files.readAllLines(repoRoot().resolve("deploy/seed-accounts.txt"), StandardCharsets.UTF_8)
                .stream().filter(line -> !line.isBlank() && !line.startsWith("#")).toList();
        assertThat(table).as("deploy/seed-accounts.txt 里的表格要和 StubSeedAccounts.renderTable() 一样")
                .containsExactlyElementsOf(StubSeedAccounts.renderTable());
        assertThat(table.get(0)).isEqualTo("账号 | 姓名 | 企业 | 端 | 角色 | 说明");
        assertThat(table).hasSize(StubSeedAccounts.all().size() + 1);
    }

    @Test
    void 十五个角色每个至少有一个只带这一个角色的账号() {
        Set<Role> covered = EnumSet.noneOf(Role.class);
        for (SeedAccount seed : StubSeedAccounts.all()) {
            Set<String> codes = seed.rolesBySide().values().stream().flatMap(Set::stream)
                    .collect(Collectors.toSet());
            if (codes.size() == 1) {
                covered.add(Role.fromCode(codes.iterator().next()).orElseThrow());
            }
        }
        assertThat(covered).containsExactlyInAnyOrder(Role.values());
    }

    @Test
    void 角色编码都认得_并且放在它所属的端下面() {
        for (SeedAccount seed : StubSeedAccounts.all()) {
            seed.rolesBySide().forEach((side, codes) -> {
                for (String code : codes) {
                    assertThat(Role.fromCode(code)).as("%s 的 %s", seed.account(), code).isPresent();
                    assertThat(Role.fromCode(code).orElseThrow().side()).isEqualTo(side);
                }
            });
        }
    }

    @Test
    void 有一个同时有上游和下游身份的企业_也有这家企业里只有一种身份的人() {
        List<SeedAccount> dual = StubSeedAccounts.all().stream()
                .filter(seed -> seed.rolesBySide().keySet()
                        .equals(EnumSet.of(PortalSide.UPSTREAM, PortalSide.DOWNSTREAM))).toList();
        assertThat(dual).isNotEmpty();
        SeedEnterprise enterprise = dual.get(0).enterprise();
        assertThat(StubSeedAccounts.all()).anyMatch(seed -> enterprise.equals(seed.enterprise())
                && seed.rolesBySide().keySet().equals(EnumSet.of(PortalSide.DOWNSTREAM)));
    }

    @Test
    void 上游企业覆盖资格已通过有钢材_已通过没有钢材_未申请_审核中_已驳回() {
        assertThat(withQualStatus("ok", true)).isNotEmpty();
        assertThat(withQualStatus("ok", false)).isNotEmpty();
        assertThat(withQualStatus("none", false)).isNotEmpty();
        assertThat(withQualStatus("wait1", false)).isNotEmpty();
        assertThat(withQualStatus("rejected", false)).isNotEmpty();
        // 资格没有通过的企业不会有钢材资格；价格闸口默认关闭，种子里没有打开的
        for (SeedEnterprise enterprise : StubSeedAccounts.enterprises()) {
            if (enterprise.upstreamProfile() != null) {
                assertThat(enterprise.upstreamProfile().priceGateOpen()).as(enterprise.name()).isFalse();
                if (!enterprise.upstreamProfile().qualStatus().equals("ok")) {
                    assertThat(enterprise.upstreamProfile().hasSteelQual()).as(enterprise.name()).isFalse();
                }
            }
        }
    }

    @Test
    void 上游身份的企业都有资格状态_没有上游身份的企业没有() {
        for (SeedAccount seed : StubSeedAccounts.all()) {
            if (seed.rolesBySide().containsKey(PortalSide.UPSTREAM)) {
                assertThat(seed.enterprise().upstreamProfile()).as(seed.account()).isNotNull();
            }
        }
    }

    @Test
    void 平台运营人员不属于企业_有运营人员的账号() {
        List<SeedAccount> platform = StubSeedAccounts.all().stream()
                .filter(seed -> seed.rolesBySide().containsKey(PortalSide.PLATFORM)).toList();
        assertThat(platform).isNotEmpty().allMatch(seed -> seed.enterprise() == null);
        assertThat(platform).anyMatch(seed -> seed.rolesBySide().get(PortalSide.PLATFORM)
                .equals(Set.of(Role.OP_OPERATOR.code())));
        assertThat(StubSeedAccounts.all()).filteredOn(seed -> seed.enterprise() == null)
                .allMatch(seed -> seed.rolesBySide().keySet().equals(EnumSet.of(PortalSide.PLATFORM)));
    }

    @Test
    void 账号和标识不重复_每个种子都能变成合法的登录账号() {
        Set<String> accounts = new HashSet<>();
        Set<Long> userIds = new HashSet<>();
        for (SeedAccount seed : StubSeedAccounts.all()) {
            assertThat(accounts.add(seed.account())).as("账号 %s 重复", seed.account()).isTrue();
            assertThat(userIds.add(seed.userId())).as("用户标识 %s 重复", seed.userId()).isTrue();
            assertThat(seed.account()).matches("[a-z0-9_]{1,64}");
            LoginAccount account = seed.toLoginAccount();
            assertThat(account.account()).isEqualTo(seed.account());
            assertThat(StubSeedAccounts.find(seed.account())).contains(seed);
        }
        assertThat(StubSeedAccounts.enterprises()).extracting(SeedEnterprise::enterpriseId).doesNotHaveDuplicates();
        assertThat(StubSeedAccounts.enterprises()).extracting(SeedEnterprise::name).doesNotHaveDuplicates();
        assertThat(StubSeedAccounts.find("nobody")).isEmpty();
        assertThat(StubSeedAccounts.find(null)).isEmpty();
    }

    @Test
    void 企业名和人名一看就是虚构的_标识在留给种子的范围里() {
        for (SeedEnterprise enterprise : StubSeedAccounts.enterprises()) {
            assertThat(enterprise.name()).startsWith("虚构");
            assertThat(enterprise.shortName()).startsWith("虚构");
            assertThat(enterprise.enterpriseId()).isBetween(9_200_001L, 9_299_999L);
        }
        for (SeedAccount seed : StubSeedAccounts.all()) {
            assertThat(seed.userName()).startsWith("虚构");
            assertThat(seed.userId()).isBetween(9_100_001L, 9_199_999L);
        }
        assertThat(StubSeedAccounts.PLATFORM_DEPARTMENT).startsWith("虚构");
    }

    @Test
    void 有用来看拒绝效果的账号_互斥角色的_没有任何身份的() {
        assertThat(StubSeedAccounts.find("op_conflict").orElseThrow().rolesBySide().get(PortalSide.PLATFORM))
                .containsExactlyInAnyOrder("OP_OPERATOR", "OP_AUDITOR");
        assertThat(StubSeedAccounts.find("no_identity").orElseThrow().rolesBySide()).isEmpty();
    }
}
