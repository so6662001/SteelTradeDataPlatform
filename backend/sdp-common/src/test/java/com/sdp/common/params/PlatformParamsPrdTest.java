package com.sdp.common.params;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.auth.AccessLevel;
import com.sdp.common.auth.Feature;
import com.sdp.common.auth.FeatureAction;
import com.sdp.common.auth.RolePermissions;
import com.sdp.common.context.PortalSide;
import com.sdp.common.params.ParamDefinition.RangeSource;
import com.sdp.common.params.PlatformParams.Unregistered;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 登记的平台参数逐条对着 PRD 08 第 7 节“参数总表”的原文核对：每一行要么登记了、要么列在没登记的清单里；
 * 登记的每一条的出处、默认值、取值范围、暂定标记都和原文对得上。PRD 改了而这里没跟着改，测试会失败。
 */
class PlatformParamsPrdTest {

    /** 一个小节：标题下面、表格上面的说明，和表格的各行（每行是各格的文字）。 */
    private record Section(String intro, List<List<String>> rows) {

        List<String> row(String firstCell) {
            return rows.stream().filter(row -> row.get(0).equals(firstCell)).findFirst().orElse(null);
        }
    }

    private static final Pattern NUMBER = Pattern.compile("\\d+(\\.\\d+)?");

    private static Map<String, Section> sections;

    @BeforeAll
    static void readPrd() {
        String prd = ParamRepoFiles.read("docs/prd/08-business-rules.md");
        int start = prd.indexOf("\n## 7. 参数总表");
        int end = prd.indexOf("\n## 8. ", start);
        assertThat(start).as("PRD 08 应当有第 7 节“参数总表”").isPositive();
        assertThat(end).isGreaterThan(start);
        sections = new LinkedHashMap<>();
        String number = null;
        StringBuilder intro = new StringBuilder();
        List<List<String>> rows = new ArrayList<>();
        for (String line : prd.substring(start, end).split("\n")) {
            if (line.startsWith("### ")) {
                if (number != null) {
                    sections.put(number, new Section(intro.toString(), rows));
                }
                number = line.substring(4).split(" ")[0];
                intro = new StringBuilder();
                rows = new ArrayList<>();
            } else if (number != null && line.startsWith("|")) {
                List<String> cells = new ArrayList<>();
                for (String cell : line.substring(1, line.lastIndexOf('|')).split("\\|", -1)) {
                    cells.add(cell.strip());
                }
                // 表头和分隔行不算
                if (!cells.get(0).equals("参数") && !cells.get(0).startsWith("---")) {
                    rows.add(cells);
                }
            } else if (number != null && rows.isEmpty()) {
                intro.append(line).append('\n');
            }
        }
        sections.put(number, new Section(intro.toString(), rows));
    }

    @Test
    void 第7节有七个小节_和参数分组一一对应() {
        assertThat(sections.keySet()).containsExactly("7.1", "7.2", "7.3", "7.4", "7.5", "7.6", "7.7");
        Set<String> ofGroups = new LinkedHashSet<>();
        for (ParamGroup group : ParamGroup.values()) {
            ofGroups.add(group.prdSection());
        }
        assertThat(ofGroups).containsExactlyElementsOf(sections.keySet());
    }

    @Test
    void 参数总表的每一行_要么登记了_要么列在没登记的清单里并写明留给哪个任务() {
        int total = 0;
        for (Map.Entry<String, Section> section : sections.entrySet()) {
            for (List<String> row : section.getValue().rows()) {
                total++;
                String name = row.get(0);
                boolean registered = PlatformParams.all().stream().anyMatch(definition ->
                        definition.group().prdSection().equals(section.getKey()) && definition.prdRow().equals(name));
                boolean listed = PlatformParams.unregistered().stream().anyMatch(item ->
                        item.section().equals(section.getKey()) && item.row().equals(name));
                assertThat(registered ^ listed)
                        .as("PRD " + section.getKey() + " 的“" + name + "”应当登记成参数，或者（只能二选一）列在 unregistered() 里")
                        .isTrue();
            }
        }
        // PRD 这一节现在一共 68 行：56 行登记成了 60 个参数（有的行拆成两个），12 行没登记
        assertThat(total).isEqualTo(68);
        assertThat(PlatformParams.all()).hasSize(60);
        assertThat(PlatformParams.unregistered()).hasSize(12);
    }

    @Test
    void 没登记的每一条_在PRD里确有其行_写了原因和留给哪个任务() {
        for (Unregistered item : PlatformParams.unregistered()) {
            assertThat(sections.get(item.section()).row(item.row()))
                    .as("PRD " + item.section() + " 应当有“" + item.row() + "”这一行").isNotNull();
            assertThat(item.reason()).as(item.row()).isNotBlank();
            assertThat(item.leftTo()).as(item.row()).matches("T-M\\d-\\d{2}");
        }
    }

    @Test
    void 登记的每一条_出处在PRD里_引用的原文一字不差() {
        for (ParamDefinition definition : PlatformParams.all()) {
            List<String> row = sections.get(definition.group().prdSection()).row(definition.prdRow());
            assertThat(row).as(definition.code() + " 的出处“" + definition.prdRow() + "”应当在 PRD "
                    + definition.group().prdSection() + " 里").isNotNull();
            assertThat(String.join(" | ", row.subList(1, row.size())))
                    .as(definition.code() + " 引用的原文").contains(definition.prdText());
        }
    }

    @Test
    void 登记的每一条_默认值就是PRD的建议值() {
        // 这几条的默认值不是原文里的数字本身，是换了单位以后的数：原文、换算写在这里
        // 最后一条不是换单位：PRD 只写了“可配置”没有给值，默认值取自原型轮换弹窗的默认 7 天（T-M2-01）
        Map<String, String> converted = Map.of(
                "price.reviewCycleMonths", "每季度",
                "other.auditLogRetentionMonths", "建议业务审计日志 3 年",
                "ingest.granularitySwitchPerMonth", "每月最多一次",
                "ingest.keyRotationParallelDays", "可配置");
        assertThat(PlatformParams.PRICE_REVIEW_CYCLE_MONTHS.defaultValue()).isEqualTo("3");
        assertThat(PlatformParams.OTHER_AUDIT_LOG_RETENTION_MONTHS.defaultValue()).isEqualTo("36");
        assertThat(PlatformParams.INGEST_GRANULARITY_SWITCH_PER_MONTH.defaultValue()).isEqualTo("1");
        assertThat(PlatformParams.INGEST_KEY_ROTATION_PARALLEL_DAYS.defaultValue()).isEqualTo("7");

        for (ParamDefinition definition : PlatformParams.all()) {
            String text = definition.prdText();
            String value = definition.defaultValue();
            if (converted.containsKey(definition.code())) {
                assertThat(text).as(definition.code()).contains(converted.get(definition.code()));
                continue;
            }
            switch (definition.type()) {
                case INTEGER, DECIMAL -> assertThat(numbers(text))
                        .as(definition.code() + " 的默认值 " + value + " 应当是原文“" + text + "”里的数").contains(value);
                case TIME -> assertThat(text).as(definition.code()).contains(value);
                case INT_LIST -> assertThat(numbers(text)).as(definition.code() + " 的默认值应当是原文“" + text + "”里的各个数")
                        .containsAll(List.of(value.split(",")));
                case CHOICE -> assertThat(definition.label(value))
                        .as(definition.code() + " 的默认选项应当就是原文").isEqualTo(text);
                default -> throw new AssertionError("没有覆盖的类型：" + definition.type());
            }
        }
    }

    @Test
    void 几个最要紧的默认值_直接写出来再核一遍() {
        assertThat(PlatformParams.DISCLOSURE_N_MIN.defaultValue()).isEqualTo("20");
        assertThat(PlatformParams.DISCLOSURE_K.defaultValue()).isEqualTo("5");
        assertThat(PlatformParams.DISCLOSURE_DOMINANCE_1.defaultValue()).isEqualTo("50");
        assertThat(PlatformParams.DISCLOSURE_DOMINANCE_2.defaultValue()).isEqualTo("80");
        assertThat(PlatformParams.DISCLOSURE_CONTRIBUTOR_BANDS.defaultValue()).isEqualTo("5,10,20,50");
        assertThat(PlatformParams.DISCLOSURE_MIN_CHANGE_BATCH.defaultValue()).isEqualTo("10");
        assertThat(PlatformParams.PRICE_K.defaultValue()).isEqualTo("8");
        assertThat(PlatformParams.PRICE_DOMINANCE_1.defaultValue()).isEqualTo("50");
        assertThat(PlatformParams.PRICE_DOMINANCE_2.defaultValue()).isEqualTo("80");
        assertThat(PlatformParams.PRICE_OTHER_BRAND_MIN_BRANDS.defaultValue()).isEqualTo("3");
        assertThat(PlatformParams.PRICE_COVERAGE_BANDS.defaultValue()).isEqualTo("30,60");
        assertThat(PlatformParams.COMPLIANCE_TIMELINESS_THRESHOLD.defaultValue()).isEqualTo("80");
        assertThat(PlatformParams.COMPLIANCE_CUTOFF_TIME.defaultValue()).isEqualTo("06:00");
        assertThat(PlatformParams.TRADE_MIN_PURCHASE_QTY.defaultValue()).isEqualTo("20");
        assertThat(PlatformParams.TRADE_REPLACE_RATIO_MAX.defaultValue()).isEqualTo("20");
        assertThat(PlatformParams.TRADE_RENEWAL_REMINDER_DAYS.defaultValue()).isEqualTo("30,7,1");
        assertThat(PlatformParams.INGEST_BATCH_MAX_ROWS.defaultValue()).isEqualTo("1000");
        assertThat(PlatformParams.INGEST_BATCH_MAX_MEGABYTES.defaultValue()).isEqualTo("5");
    }

    @Test
    void 取值范围标成来自PRD的_上下界就是PRD建议范围里的数() {
        int fromPrd = 0;
        for (ParamDefinition definition : PlatformParams.all()) {
            if (definition.rangeSource() != RangeSource.PRD) {
                continue;
            }
            fromPrd++;
            List<String> row = sections.get(definition.group().prdSection()).row(definition.prdRow());
            if (definition == PlatformParams.OTHER_AUDIT_LOG_RETENTION_MONTHS) {
                // 原文只给了下限：不少于 6 个月
                assertThat(row.get(1)).contains("不少于 " + definition.min() + " 个月");
                continue;
            }
            // 第 7.3 节的第二格是“建议范围”
            assertThat(definition.group()).as(definition.code()).isEqualTo(ParamGroup.COMPLIANCE);
            String range = row.get(1);
            if (definition.type() == ParamValueType.TIME) {
                assertThat(range).as(definition.code()).contains(definition.min()).contains(definition.max());
            } else {
                assertThat(numbers(range)).as(definition.code() + " 的范围应当是“" + range + "”")
                        .containsExactly(definition.min(), definition.max());
            }
        }
        assertThat(fromPrd).as("PRD 给了建议范围的参数个数").isEqualTo(7);
    }

    @Test
    void 每一条的默认值都在自己的取值范围里_并且是整理过的写法() {
        for (ParamDefinition definition : PlatformParams.all()) {
            assertThat(definition.normalize(definition.defaultValue())).as(definition.code())
                    .isEqualTo(definition.defaultValue());
            assertThat(definition.label(definition.defaultValue())).as(definition.code()).isNotBlank();
        }
    }

    @Test
    void PRD标了待确认或示例的_登记成暂定值_并记下待确认事项的编号() {
        Pattern issue = Pattern.compile("(?<![A-Z])[DN]-\\d+");
        for (ParamDefinition definition : PlatformParams.all()) {
            Section section = sections.get(definition.group().prdSection());
            String rowText = String.join(" | ", section.row(definition.prdRow()));
            boolean sectionOpen = section.intro().contains("待确认");
            boolean rowOpen = rowText.contains("待确认") || rowText.contains("示例")
                    || issue.matcher(rowText).find();
            // 小节整个标着待确认、这一行的取值后面紧跟着写了〔已确认〕的，按这一行的：它的值已经定了。
            // 只认“取值〔已确认…”这种写法；格子里后面的说明文字提到别的事已确认的不算
            boolean rowConfirmed = section.row(definition.prdRow()).stream()
                    .anyMatch(cell -> cell.matches("(?s)[^〔（]*〔已确认.*"));
            assertThat(definition.tentative())
                    .as(definition.code() + " 是不是暂定值应当和 PRD 一致（小节：" + sectionOpen + "，这一行：" + rowOpen
                            + "，这一行写明已确认：" + rowConfirmed + "）")
                    .isEqualTo((sectionOpen && !rowConfirmed) || rowOpen);
            if (definition.openIssue() != null) {
                assertThat(section.intro() + rowText).as(definition.code() + " 记的待确认事项编号")
                        .contains(definition.openIssue());
            }
        }
    }

    @Test
    void 披露和价格参数_须双人复核_生效前公告_下一发布批次生效() {
        assertThat(sections.get("7.1").intro()).contains("修改须双人复核，生效前公告并通知全部下游");
        for (ParamDefinition definition : PlatformParams.ofGroup(ParamGroup.DISCLOSURE)) {
            assertThat(definition.reviewRequired()).as(definition.code()).isTrue();
            assertThat(definition.announce()).as(definition.code()).isTrue();
            assertThat(definition.effect()).as(definition.code()).isEqualTo(ParamEffect.NEXT_PUBLISH_BATCH);
            assertThat(definition.feature()).as(definition.code()).isEqualTo(Feature.OP_PRIVACY_PARAMS);
        }
        for (ParamDefinition definition : PlatformParams.ofGroup(ParamGroup.PRICE)) {
            assertThat(definition.reviewRequired()).as(definition.code()).isTrue();
            assertThat(definition.feature()).as(definition.code()).isEqualTo(Feature.OP_PRIVACY_PARAMS);
        }
        assertThat(sections.get("7.3").intro()).contains("修改须双人复核");
        for (ParamDefinition definition : PlatformParams.ofGroup(ParamGroup.COMPLIANCE)) {
            assertThat(definition.reviewRequired()).as(definition.code()).isTrue();
            assertThat(definition.feature()).as(definition.code()).isEqualTo(Feature.OP_COMPLIANCE_PARAMS);
        }
    }

    @Test
    void 须复核的参数_权限矩阵里至少有两个角色能操作_不然没有人能复核() {
        for (ParamDefinition definition : PlatformParams.all()) {
            long operators = RolePermissions.rolesOf(PortalSide.PLATFORM).stream()
                    .filter(role -> RolePermissions.permits(List.of(role), definition.feature(), AccessLevel.OPERATE,
                            FeatureAction.ANY))
                    .count();
            assertThat(operators).as(definition.code() + " 归 " + definition.feature() + " 管，能操作的平台角色数")
                    .isGreaterThanOrEqualTo(definition.reviewRequired() ? 2 : 1);
        }
    }

    @Test
    void 参数之间的约束_默认值自己先满足() {
        assertThat(PlatformParams.constraints()).hasSize(5);
        for (ParamConstraint constraint : PlatformParams.constraints()) {
            assertThat(constraint.holds(constraint.lower(), constraint.lower().defaultValue(),
                    constraint.upper().defaultValue())).as(constraint.message()).isTrue();
        }
        // PRD 7.2：k_价“不得低于 k”
        assertThat(sections.get("7.2").row("k_价").get(1)).contains("不得低于 k");
    }

    @Test
    void 编码不重复_格式是分组加名字_按编码找得到() {
        Set<String> codes = new LinkedHashSet<>();
        for (ParamDefinition definition : PlatformParams.all()) {
            assertThat(codes.add(definition.code())).as(definition.code() + " 重复").isTrue();
            assertThat(definition.code()).matches("[a-z][A-Za-z]*\\.[a-z][A-Za-z0-9]*");
            assertThat(definition.code().length()).isLessThanOrEqualTo(64);
            assertThat(definition.name().length()).as(definition.code()).isLessThanOrEqualTo(128);
            assertThat(PlatformParams.find(definition.code())).contains(definition);
        }
        assertThat(PlatformParams.find("disclosure.nope")).isEmpty();
        assertThat(PlatformParams.find(null)).isEmpty();
    }

    private static List<String> numbers(String text) {
        List<String> numbers = new ArrayList<>();
        Matcher matcher = NUMBER.matcher(text);
        while (matcher.find()) {
            numbers.add(matcher.group());
        }
        return numbers;
    }
}
