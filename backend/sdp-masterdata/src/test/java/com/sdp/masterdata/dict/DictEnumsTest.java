package com.sdp.masterdata.dict;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.masterdata.dict.DictItems.EnumItem;
import com.sdp.masterdata.dict.DictItems.EnumValue;
import com.sdp.testsupport.env.SdpTestEnv;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class DictEnumsTest {

    /** 原型“接口文档”页“枚举取值”表里的一行：['字段', '取值；取值；……']。 */
    private static final Pattern ROW = Pattern.compile("\\['(\\w+)', '([^']*)'\\]");
    /** 英文编码加中文说明的取值，例如“UPSERT 新增或更新”。 */
    private static final Pattern CODED = Pattern.compile("([A-Z][A-Z_]+) (.+)");

    @Test
    void 字段和取值照原型接口文档页的枚举取值表() throws IOException {
        Map<String, List<EnumValue>> prototype = prototypeEnums();
        Map<String, List<EnumValue>> ours = new LinkedHashMap<>();
        DictEnums.items().forEach(item -> ours.put(item.field(), item.values()));

        assertThat(prototype).as("原型里读到的枚举").hasSize(11);
        assertThat(ours).isEqualTo(prototype);
    }

    @Test
    void 指纹只跟内容有关_内容变一个字它就变() {
        assertThat(DictEnums.fingerprint()).matches("[0-9a-f]{8}")
                .isEqualTo(DictEnums.fingerprintOf(DictEnums.items()));

        List<EnumItem> changed = new ArrayList<>(DictEnums.items());
        EnumItem first = changed.get(0);
        List<EnumValue> values = new ArrayList<>(first.values());
        values.add(new EnumValue("NEW", "新加的"));
        changed.set(0, new EnumItem(first.field(), values));
        assertThat(DictEnums.fingerprintOf(changed)).isNotEqualTo(DictEnums.fingerprint());

        List<EnumItem> relabeled = new ArrayList<>(DictEnums.items());
        relabeled.set(0, new EnumItem(first.field(),
                List.of(new EnumValue(first.values().get(0).value(), "换了说明"), first.values().get(1))));
        assertThat(DictEnums.fingerprintOf(relabeled)).isNotEqualTo(DictEnums.fingerprint());
    }

    private static Map<String, List<EnumValue>> prototypeEnums() throws IOException {
        String html = Files.readString(
                SdpTestEnv.get().repoRoot().resolve("docs/prototype/downstream/api-docs.html"), StandardCharsets.UTF_8);
        int from = html.indexOf("enums: [");
        int to = html.indexOf("rowStatus: [", from);
        assertThat(from).as("原型里的枚举取值表").isPositive();
        assertThat(to).isGreaterThan(from);
        Map<String, List<EnumValue>> enums = new LinkedHashMap<>();
        Matcher row = ROW.matcher(html.substring(from, to));
        while (row.find()) {
            List<EnumValue> values = new ArrayList<>();
            // 末尾括号里的是给人看的说明（“默认”“以 enum 字典为准”），不是取值的一部分
            for (String part : row.group(2).replaceAll("（(默认|以 enum 字典为准)）", "").split("；")) {
                Matcher coded = CODED.matcher(part.trim());
                values.add(coded.matches() ? new EnumValue(coded.group(1), coded.group(2))
                        : new EnumValue(part.trim(), part.trim()));
            }
            enums.put(row.group(1), values);
        }
        return enums;
    }
}
