package com.sdp.common.notify;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.auth.Role;
import com.sdp.common.context.PortalSide;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 代码里登记的通知事件和 PRD 08 第 8 节逐条对照。PRD 的表增了行、删了行、改了字，代码没有跟上，这里就失败：
 * 回来对着 PRD 改 {@link NotifyEvent}，不是改这里的断言。
 */
class NotifyEventPrdTest {

    private static final String PRD = "docs/prd/08-business-rules.md";

    /** PRD 表里的一行。 */
    private record PrdRow(String name, String trigger, String recipients, String refs) {
    }

    private static List<PrdRow> upstream;
    private static List<PrdRow> downstream;
    private static List<PrdRow> platform;
    private static Set<String> pages;

    @BeforeAll
    static void readPrd() throws IOException {
        List<String> lines = Files.readAllLines(repoRoot().resolve(PRD), StandardCharsets.UTF_8);
        upstream = table(lines, "### 8.1 给上游厂家", 4);
        downstream = table(lines, "### 8.2 给下游企业", 4);
        platform = table(lines, "### 8.3 给平台人员", 2);

        pages = new HashSet<>();
        Matcher matcher = Pattern.compile("(?m)^### (PG-[UDO][0-9]{2}) ").matcher(
                Files.readString(repoRoot().resolve("docs/prd/07-page-specs.md"), StandardCharsets.UTF_8));
        while (matcher.find()) {
            pages.add(matcher.group(1));
        }
    }

    private static Path repoRoot() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null && !Files.isDirectory(dir.resolve("docs/prd"))) {
            dir = dir.getParent();
        }
        assertThat(dir).as("找不到仓库根目录").isNotNull();
        return dir;
    }

    /** 读一个小节标题下面的那张表。 */
    private static List<PrdRow> table(List<String> lines, String heading, int columns) {
        int start = lines.indexOf(heading);
        assertThat(start).as(PRD + " 里应当有小节 " + heading).isGreaterThanOrEqualTo(0);
        List<PrdRow> rows = new ArrayList<>();
        boolean inTable = false;
        for (int i = start + 1; i < lines.size(); i++) {
            String line = lines.get(i).strip();
            if (line.startsWith("|")) {
                inTable = true;
                List<String> cells = Arrays.stream(line.substring(1, line.length() - 1).split("\\|"))
                        .map(String::strip).toList();
                assertThat(cells).as(heading + " 的表应当有 " + columns + " 列：" + line).hasSize(columns);
                if (cells.get(0).equals("事件") || cells.get(0).startsWith("---")) {
                    continue;
                }
                rows.add(columns == 4 ? new PrdRow(cells.get(0), cells.get(1), cells.get(2), cells.get(3))
                        : new PrdRow(cells.get(0), "", cells.get(1), ""));
            } else if (inTable) {
                break;
            }
        }
        return rows;
    }

    private static List<NotifyEvent> eventsOf(PortalSide side) {
        return Arrays.stream(NotifyEvent.values()).filter(event -> event.side() == side).toList();
    }

    // ---------------------------------------------------------------- 逐条对照

    @Test
    void 三张表一行一个事件_顺序_事件名_触发_接收角色_需求编号都和PRD一字不差() {
        assertThat(upstream).as("PRD 8.1 的行数").isNotEmpty();
        assertThat(downstream).as("PRD 8.2 的行数").isNotEmpty();
        assertThat(platform).as("PRD 8.3 的行数").isNotEmpty();
        compare("8.1 给上游厂家", upstream, eventsOf(PortalSide.UPSTREAM));
        compare("8.2 给下游企业", downstream, eventsOf(PortalSide.DOWNSTREAM));
        compare("8.3 给平台人员", platform, eventsOf(PortalSide.PLATFORM));
        assertThat(NotifyEvent.values()).hasSize(upstream.size() + downstream.size() + platform.size());
    }

    private static void compare(String section, List<PrdRow> rows, List<NotifyEvent> events) {
        assertThat(events.stream().map(NotifyEvent::prdName).toList())
                .as(section + "：代码里登记的事件要和 PRD 的表一行对一行，顺序也一样")
                .containsExactlyElementsOf(rows.stream().map(PrdRow::name).toList());
        for (int i = 0; i < rows.size(); i++) {
            PrdRow row = rows.get(i);
            NotifyEvent event = events.get(i);
            assertThat(event.prdTrigger()).as(event + " 的触发").isEqualTo(row.trigger());
            assertThat(event.prdRecipients()).as(event + " 的接收角色").isEqualTo(row.recipients());
            assertThat(event.prdRefs()).as(event + " 的需求编号").isEqualTo(row.refs());
        }
    }

    @Test
    void 接收角色_按PRD写的角色名推出来的_和代码里登记的一致() {
        for (NotifyEvent event : NotifyEvent.values()) {
            String text = event.prdRecipients();
            switch (text) {
                case "提交人", "订阅人", "按推送设置" -> {
                    assertThat(event.recipientKind()).as(event + "：" + text + " 由发布方指定")
                            .isEqualTo(NotifyRecipientKind.SPECIFIED_USERS);
                    assertThat(event.roles()).isEmpty();
                }
                case "登记的联系人", "名单中的联系人" -> {
                    assertThat(event.recipientKind()).as(event + "：" + text)
                            .isEqualTo(NotifyRecipientKind.CONTACT);
                    assertThat(event.roles()).isEmpty();
                    assertThat(event.defaultSmsTemplateCode()).as(event + " 要有默认的短信模板编码").isNotBlank();
                }
                // 发给很多家企业的公告：哪些企业由发布方列出，每家企业里发给企业管理员。
                // “已申报提供价格数据的企业”没有写角色，取企业管理员
                case "全部下游的企业管理员", "已签约企业的企业管理员", "已申报提供价格数据的企业" -> {
                    assertThat(event.recipientKind()).isEqualTo(NotifyRecipientKind.ROLES);
                    assertThat(event.roles()).as(event + "：" + text).containsExactly(Role.DN_ADMIN);
                }
                default -> {
                    assertThat(event.recipientKind()).as(event + "：" + text).isEqualTo(NotifyRecipientKind.ROLES);
                    assertThat(event.roles()).as(event + "：" + text).isEqualTo(rolesNamed(event.side(), text));
                }
            }
        }
    }

    /** 把“企业管理员、财务”这样的写法按那一端的角色名找出角色。“法务”不是本板块的角色，没有账号可发，跳过。 */
    private static Set<Role> rolesNamed(PortalSide side, String text) {
        Map<String, Role> byName = Arrays.stream(Role.values()).filter(role -> role.side() == side)
                .collect(Collectors.toMap(Role::displayName, role -> role));
        Set<Role> roles = EnumSet.noneOf(Role.class);
        for (String name : text.split("、")) {
            if (side == PortalSide.PLATFORM && name.equals("法务")) {
                continue;
            }
            assertThat(byName).as("PRD 写的接收角色“" + name + "”应当是" + side + " 的一个角色").containsKey(name);
            roles.add(byName.get(name));
        }
        return roles;
    }

    @Test
    void 接收角色都属于事件那一端() {
        for (NotifyEvent event : NotifyEvent.values()) {
            assertThat(event.roles()).as(event.name()).allSatisfy(role -> assertThat(role.side())
                    .isEqualTo(event.side()));
        }
    }

    // ---------------------------------------------------------------- 编码、页面、模板

    @Test
    void 事件编码_就是枚举名_带着那一端的前缀_不重复() {
        Set<String> codes = new HashSet<>();
        for (NotifyEvent event : NotifyEvent.values()) {
            assertThat(event.code()).isEqualTo(event.name()).matches("[A-Z][A-Z0-9_]{2,63}");
            String prefix = switch (event.side()) {
                case UPSTREAM -> "UP_";
                case DOWNSTREAM -> "DN_";
                case PLATFORM -> "OP_";
            };
            assertThat(event.code()).startsWith(prefix);
            assertThat(codes.add(event.code())).isTrue();
            assertThat(NotifyEvent.fromCode(event.code())).contains(event);
        }
        assertThat(NotifyEvent.fromCode("NO_SUCH_EVENT")).isEmpty();
        assertThat(NotifyEvent.fromCode(null)).isEmpty();
    }

    @Test
    void 点开以后去的页面_是PRD07里那一端的页面() {
        assertThat(pages).as("PRD 07 的页面编号").hasSizeGreaterThan(30);
        for (NotifyEvent event : NotifyEvent.values()) {
            if (event.page().isEmpty()) {
                continue;
            }
            assertThat(pages).as(event + " 的页面").contains(event.page());
            String prefix = switch (event.side()) {
                case UPSTREAM -> "PG-U";
                case DOWNSTREAM -> "PG-D";
                case PLATFORM -> "PG-O";
            };
            assertThat(event.page()).as(event + " 的页面要在接收人那一端").startsWith(prefix);
        }
        for (NotifyEvent event : eventsOf(PortalSide.PLATFORM)) {
            assertThat(event.page()).as(event + "：给平台人员的都有去处").isNotEmpty();
        }
    }

    @Test
    void 默认模板_过得了后台保存模板时的同一套检查_变量都用上了() {
        for (NotifyEvent event : NotifyEvent.values()) {
            assertThat(NotifyContentRules.checkTemplateText(event, event.defaultTitle(),
                    NotifyContentRules.MAX_TITLE_LENGTH)).as(event + " 的默认标题").isEmpty();
            assertThat(NotifyContentRules.checkTemplateText(event, event.defaultBody(),
                    NotifyContentRules.MAX_BODY_LENGTH)).as(event + " 的默认正文").isEmpty();
            assertThat(event.defaultTitle()).as(event + " 的默认标题").doesNotContain("\n");
            Set<String> used = new HashSet<>(NotifyContentRules.placeholders(event.defaultTitle()));
            used.addAll(NotifyContentRules.placeholders(event.defaultBody()));
            assertThat(used).as(event + "：登记的变量在默认模板里都用到了")
                    .containsExactlyInAnyOrderElementsOf(event.variables().stream().map(NotifyVariable::name)
                            .toList());
        }
    }

    @Test
    void 变量_名字不重复_没有数量金额价格这类的() {
        assertThat(Arrays.stream(NotifyVariableType.values()).map(Enum::name))
                .as("变量的类型里没有数量、金额、价格").containsExactlyInAnyOrder("WORD", "NAME", "CODE", "DATE", "DAYS");
        for (NotifyEvent event : NotifyEvent.values()) {
            List<String> names = event.variables().stream().map(NotifyVariable::name).toList();
            assertThat(names).as(event.name()).doesNotHaveDuplicates();
            for (NotifyVariable variable : event.variables()) {
                assertThat(variable.name().toLowerCase()).as(event + " 的变量 " + variable.name())
                        .doesNotContain("price").doesNotContain("amount").doesNotContain("qty")
                        .doesNotContain("quantity").doesNotContain("weight").doesNotContain("customer");
                assertThat(variable.label()).as(event + " 的变量 " + variable.name()).isNotBlank()
                        .doesNotContain("价").doesNotContain("金额").doesNotContain("数量").doesNotContain("销量")
                        .doesNotContain("库存量").doesNotContain("客户");
                if (variable.type() == NotifyVariableType.WORD) {
                    assertThat(variable.allowed()).as(event + " 的变量 " + variable.name() + " 要列出取值")
                            .isNotEmpty().doesNotHaveDuplicates()
                            .allSatisfy(word -> assertThat(NotifyContentRules.looksLikeFigure(word)).isFalse());
                }
            }
        }
    }

    @Test
    void 发给联系人的只有两个事件_用的是固定的短信模板() {
        List<NotifyEvent> contacts = Arrays.stream(NotifyEvent.values())
                .filter(event -> event.recipientKind() == NotifyRecipientKind.CONTACT).toList();
        assertThat(contacts).containsExactly(NotifyEvent.DN_ACCEPTANCE_SCOPE_OPENED, NotifyEvent.DN_INVITE_SMS);
        assertThat(NotifyEvent.DN_INVITE_SMS.defaultSmsTemplateCode()).isEqualTo("SDP_INVITE");
        assertThat(NotifyEvent.DN_ACCEPTANCE_SCOPE_OPENED.defaultSmsTemplateCode())
                .isEqualTo("SDP_ACCEPTANCE_SCOPE_OPENED");
        for (NotifyEvent event : NotifyEvent.values()) {
            if (event.recipientKind() != NotifyRecipientKind.CONTACT) {
                assertThat(event.defaultSmsTemplateCode()).as(event.name()).isEmpty();
            }
        }
    }
}
