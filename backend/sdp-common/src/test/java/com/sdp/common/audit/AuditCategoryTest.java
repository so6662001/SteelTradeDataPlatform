package com.sdp.common.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * 操作类型有没有漏：直接读 PRD 的原文逐项核对，PRD 加了一项而枚举没跟上，这里会失败。
 */
class AuditCategoryTest {

    @Test
    void SEC04列出的每一项都有对应的操作类型_一项不多一项不少() throws IOException {
        String row = rowStartingWith("docs/prd/09-nfr-acceptance-open-issues.md", "| SEC-04 |");
        List<String> listed = items(row, "审计日志覆盖(.+?)；");

        assertThat(listed).hasSize(10).doesNotHaveDuplicates();
        Set<String> labels = Arrays.stream(AuditCategory.values()).filter(AuditCategory::listedInSec04)
                .map(AuditCategory::label).collect(Collectors.toSet());
        assertThat(labels).containsExactlyInAnyOrderElementsOf(listed);
    }

    @Test
    void US_S13验收标准第一条列出的每一项都有对应的操作类型() throws IOException {
        String row = rowStartingWith("docs/prd/02-user-stories.md", "| US-S13 |");
        List<String> listed = items(row, "审计覆盖：(.+?)<br>");

        assertThat(listed).hasSize(11);
        Set<String> labels = Arrays.stream(AuditCategory.values()).map(AuditCategory::label)
                .collect(Collectors.toSet());
        assertThat(labels).containsAll(listed);
        assertThat(listed).contains(AuditCategory.VISIBLE_SCOPE_CHANGE.label());
    }

    @Test
    void 原型审计日志页的操作类型筛选项都有对应的操作类型() throws IOException {
        String page = Files.readString(repoRoot().resolve("docs/prototype/admin/audit.html"), StandardCharsets.UTF_8);
        Matcher matcher = Pattern.compile("opTypes: \\[([^\\]]+)]").matcher(page);
        assertThat(matcher.find()).as("原型里操作类型筛选项的写法变了，要回来核对").isTrue();
        List<String> options = Arrays.stream(matcher.group(1).split(","))
                .map(option -> option.strip().replace("'", "")).toList();
        Set<String> labels = Arrays.stream(AuditCategory.values()).map(AuditCategory::label)
                .collect(Collectors.toSet());

        assertThat(options).hasSize(9);
        for (String option : options) {
            // 原型的“邀请与带动”对应 SEC-04 的“带动关系的建立与解除”
            String label = option.equals("邀请与带动") ? AuditCategory.REFERRAL_RELATION.label() : option;
            assertThat(labels).as("原型的筛选项：" + option).contains(label);
        }
    }

    @Test
    void 每个操作类型至少有一个动作() {
        Set<AuditCategory> used = Arrays.stream(AuditAction.values()).map(AuditAction::category)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(AuditCategory.class)));

        assertThat(used).containsExactlyInAnyOrder(AuditCategory.values());
    }

    @Test
    void 成对的操作两头都有动作() {
        assertThat(AuditAction.REFERRAL_ESTABLISH.category()).isEqualTo(AuditCategory.REFERRAL_RELATION);
        assertThat(AuditAction.REFERRAL_TERMINATE.category()).isEqualTo(AuditCategory.REFERRAL_RELATION);
        assertThat(AuditAction.ROSTER_IMPORT.category()).isEqualTo(AuditCategory.ROSTER_TRANSFER);
        assertThat(AuditAction.ROSTER_EXPORT.category()).isEqualTo(AuditCategory.ROSTER_TRANSFER);
        assertThat(AuditAction.KEY_CREATE.category()).isEqualTo(AuditCategory.KEY_OPERATION);
        assertThat(AuditAction.KEY_ROTATE.category()).isEqualTo(AuditCategory.KEY_OPERATION);
        assertThat(AuditAction.KEY_DISABLE.category()).isEqualTo(AuditCategory.KEY_OPERATION);
    }

    @Test
    void 含价格的查询和导出有单独的动作() {
        assertThat(AuditAction.PRICE_QUERY.category()).isEqualTo(AuditCategory.QUERY);
        assertThat(AuditAction.PRICE_EXPORT.category()).isEqualTo(AuditCategory.EXPORT);
        assertThat(AuditAction.PRICE_QUERY).isNotEqualTo(AuditAction.DATA_QUERY);
        assertThat(AuditAction.PRICE_EXPORT).isNotEqualTo(AuditAction.DATA_EXPORT);
    }

    @Test
    void 名字放得进审计库的列_并且都有中文名() {
        for (AuditCategory category : AuditCategory.values()) {
            assertThat(category.name().length()).as(category.name()).isLessThanOrEqualTo(32);
            assertThat(category.label()).isNotBlank();
        }
        for (AuditAction action : AuditAction.values()) {
            assertThat(action.name().length()).as(action.name()).isLessThanOrEqualTo(48);
            assertThat(action.label()).isNotBlank();
        }
        for (AuditOutcome outcome : AuditOutcome.values()) {
            assertThat(outcome.name().length()).isLessThanOrEqualTo(16);
        }
        for (QueryChannel channel : QueryChannel.values()) {
            assertThat(channel.name().length()).isLessThanOrEqualTo(24);
        }
    }

    private static List<String> items(String row, String regex) {
        Matcher matcher = Pattern.compile(regex).matcher(row);
        assertThat(matcher.find()).as("PRD 这一行的写法变了，要回来核对：" + row).isTrue();
        return Arrays.asList(matcher.group(1).split("、"));
    }

    private static String rowStartingWith(String file, String prefix) throws IOException {
        List<String> rows = Files.readAllLines(repoRoot().resolve(file), StandardCharsets.UTF_8).stream()
                .filter(line -> line.startsWith(prefix)).toList();
        assertThat(rows).as(file + " 里以 " + prefix + " 开头的行").hasSize(1);
        return rows.get(0);
    }

    static Path repoRoot() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null && !Files.isDirectory(dir.resolve("docs/prd"))) {
            dir = dir.getParent();
        }
        assertThat(dir).as("找不到仓库根目录（含 docs/prd 的目录）").isNotNull();
        return dir;
    }
}
