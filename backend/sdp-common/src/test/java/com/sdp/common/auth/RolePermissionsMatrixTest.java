package com.sdp.common.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.context.PortalSide;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * 代码里的权限矩阵（{@link RolePermissions}）和 PRD 01 第 3.4 节逐格核对。
 *
 * <p>直接读 docs/prd/01-product-overview.md 里的三张表：表头的角色、每一行的功能、每一格的写法都要一样。
 * PRD 里格子后面的星号表示“PRD 细化”，照做，比较时去掉星号。
 */
class RolePermissionsMatrixTest {

    /** PRD 里的一张表：表头（不含第一列“功能”）和各行。 */
    private record PrdTable(List<String> roleNames, List<String> titles, List<List<String>> cells) {
    }

    private static final Map<PortalSide, String> HEADINGS = new LinkedHashMap<>();

    static {
        HEADINGS.put(PortalSide.UPSTREAM, "**上游厂家端**");
        HEADINGS.put(PortalSide.DOWNSTREAM, "**下游钢贸端**");
        HEADINGS.put(PortalSide.PLATFORM, "**平台运营后台**");
    }

    private static Map<PortalSide, PrdTable> prd;

    @BeforeAll
    static void readPrd() {
        String text = RepoFiles.read("docs/prd/01-product-overview.md");
        int start = text.indexOf("### 3.4 角色与功能权限矩阵");
        int end = text.indexOf("\n## 4.", start);
        assertThat(start).as("PRD 01 里要有 3.4 节").isPositive();
        assertThat(end).isGreaterThan(start);
        List<String> lines = Arrays.asList(text.substring(start, end).split("\n"));
        prd = new LinkedHashMap<>();
        HEADINGS.forEach((side, heading) -> prd.put(side, parseTable(lines, heading)));
    }

    private static PrdTable parseTable(List<String> lines, String heading) {
        int at = lines.indexOf(heading);
        assertThat(at).as("3.4 节里要有 %s 这张表", heading).isNotNegative();
        List<List<String>> rows = new ArrayList<>();
        for (int i = at + 1; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.isEmpty() && rows.isEmpty()) {
                continue;
            }
            if (!line.startsWith("|")) {
                break;
            }
            rows.add(splitRow(line));
        }
        assertThat(rows.size()).as("%s 这张表至少有表头、分隔行和一行功能", heading).isGreaterThan(2);
        List<String> header = rows.get(0);
        assertThat(header.get(0)).isEqualTo("功能");
        List<String> titles = new ArrayList<>();
        List<List<String>> cells = new ArrayList<>();
        for (List<String> row : rows.subList(2, rows.size())) {
            assertThat(row).as("%s 的每一行列数要和表头一样：%s", heading, row).hasSameSizeAs(header);
            titles.add(row.get(0));
            cells.add(row.subList(1, row.size()));
        }
        return new PrdTable(header.subList(1, header.size()), titles, cells);
    }

    private static List<String> splitRow(String line) {
        String inner = line.substring(1, line.endsWith("|") ? line.length() - 1 : line.length());
        List<String> cells = new ArrayList<>();
        for (String cell : inner.split("\\|", -1)) {
            cells.add(cell.trim());
        }
        return cells;
    }

    @ParameterizedTest
    @EnumSource(PortalSide.class)
    void 表头的角色和代码里的角色一样_顺序也一样(PortalSide side) {
        assertThat(RolePermissions.rolesOf(side)).extracting(Role::displayName)
                .containsExactlyElementsOf(prd.get(side).roleNames());
        assertThat(RolePermissions.rolesOf(side)).allMatch(role -> role.side() == side);
    }

    @ParameterizedTest
    @EnumSource(PortalSide.class)
    void 每一行功能和代码里的功能一样_不多不少_顺序也一样(PortalSide side) {
        assertThat(RolePermissions.featuresOf(side)).extracting(Feature::title)
                .containsExactlyElementsOf(prd.get(side).titles());
    }

    @ParameterizedTest
    @EnumSource(PortalSide.class)
    void 每一格和PRD一样(PortalSide side) {
        PrdTable table = prd.get(side);
        List<Role> roles = RolePermissions.rolesOf(side);
        List<Feature> features = RolePermissions.featuresOf(side);
        List<String> differences = new ArrayList<>();
        for (int row = 0; row < features.size(); row++) {
            for (int column = 0; column < roles.size(); column++) {
                String expected = stripStar(table.cells().get(row).get(column));
                String actual = RolePermissions.grant(roles.get(column), features.get(row)).prdText();
                if (!expected.equals(actual)) {
                    differences.add(features.get(row).title() + " × " + roles.get(column).code()
                            + "：PRD 是“" + expected + "”，代码是“" + actual + "”");
                }
            }
        }
        assertThat(differences).as("权限矩阵和 PRD 01 第 3.4 节不一致的格子").isEmpty();
    }

    @Test
    void 三张表一共52行功能255格_15个角色() {
        int rows = 0;
        int cells = 0;
        int roles = 0;
        for (PrdTable table : prd.values()) {
            rows += table.titles().size();
            cells += table.titles().size() * table.roleNames().size();
            roles += table.roleNames().size();
        }
        assertThat(rows).isEqualTo(52).isEqualTo(Feature.values().length);
        assertThat(cells).isEqualTo(255);
        assertThat(roles).isEqualTo(15).isEqualTo(Role.values().length);
    }

    @Test
    void PRD里出现的格子写法都认得() {
        // 防止 PRD 加了新的写法（例如新的括号限定），而比较时被当成普通文字放过
        for (PrdTable table : prd.values()) {
            for (List<String> row : table.cells()) {
                for (String cell : row) {
                    assertThat(stripStar(cell)).as("格子“%s”", cell)
                            .matches("|○|●|经授权|●（[^（）]+）");
                }
            }
        }
    }

    @Test
    void 角色和功能不在同一端时是空白() {
        for (Role role : Role.values()) {
            for (Feature feature : Feature.values()) {
                if (role.side() != feature.side()) {
                    assertThat(RolePermissions.grant(role, feature)).isSameAs(Grant.NONE);
                }
            }
        }
    }

    private static String stripStar(String cell) {
        return cell.endsWith("*") ? cell.substring(0, cell.length() - 1).trim() : cell;
    }
}
