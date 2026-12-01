package com.sdp.masterdata.dict;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.masterdata.change.DictType;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class DictJsonTest {

    private final DictJson json = new DictJson();
    private final FakeDictSource source = FakeDictSource.sample();

    @ParameterizedTest
    @EnumSource(DictType.class)
    void 每种字典写成文字再读回来_一模一样(DictType type) {
        DictContent content = new DictContent(type, "2026.11.01-x9", DictContentBuilder.build(type, source));
        assertThat(content.items()).as("样本数据里这种字典有内容").isNotEmpty();

        String text = json.write(content);
        DictContent back = json.read(type, "2026.11.01-x9", text).orElseThrow();

        assertThat(back).isEqualTo(content);
        assertThat(back.items().get(0)).isInstanceOf(DictJson.itemType(type));
        assertThat(json.write(back)).as("同样的内容写出来的文字一样").isEqualTo(text);
    }

    @Test
    void 文字里写的不是这种字典或者不是这一版_不认() {
        DictContent content = new DictContent(DictType.CATEGORY, "2026.11.02",
                DictContentBuilder.build(DictType.CATEGORY, source));
        String text = json.write(content);

        assertThat(json.read(DictType.CATEGORY, "2026.11.02", text)).isPresent();
        assertThat(json.read(DictType.CATEGORY, "2026.11.03", text)).as("版本号对不上").isEmpty();
        assertThat(json.read(DictType.MATERIAL, "2026.11.02", text)).as("字典类型对不上").isEmpty();
    }

    @Test
    void 读不懂的文字_结构对不上的文字_不认也不报错() {
        assertThat(json.read(DictType.CATEGORY, "v1", "不是 JSON")).isEmpty();
        assertThat(json.read(DictType.CATEGORY, "v1", "")).isEmpty();
        assertThat(json.read(DictType.CATEGORY, "v1", "[]")).isEmpty();
        assertThat(json.read(DictType.CATEGORY, "v1", "{\"type\":\"category\",\"version\":\"v1\"}")).isEmpty();
        assertThat(json.read(DictType.CATEGORY, "v1",
                "{\"type\":\"category\",\"version\":\"v1\",\"items\":{\"code\":\"A\"}}")).isEmpty();
        assertThat(json.read(DictType.CATEGORY, "v1",
                "{\"type\":\"category\",\"version\":\"v1\",\"items\":[{\"code\":\"A\",\"unknown\":1}]}"))
                .as("多出不认识的字段：是别的结构写的").isEmpty();
        assertThat(json.read(DictType.CATEGORY, "v1",
                "{\"type\":\"category\",\"version\":\"v1\",\"items\":[{\"code\":\"A\",\"name\":\"甲\",\"products\":[]}]}"))
                .isPresent();
    }

    @Test
    void 标准取值字典的条目里用不到的字段不写出来() {
        String text = json.write(new DictContent(DictType.DIMENSION_VALUES, "v1",
                DictContentBuilder.build(DictType.DIMENSION_VALUES, source)));

        assertThat(text).doesNotContain(":null,\"dnMap\"").contains("\"kind\":\"DN_MAP\",\"dnMap\":[");
    }

    /**
     * 条目的结构变了（加字段、改名、改类型），{@link DictJson#FORMAT_REVISION} 要加一，然后把这里的指纹换成新的。
     * 只改指纹不加修订号的话，发版期间旧程序存进 Redis 的内容会被新程序按新结构去读。
     */
    @Test
    void 条目的结构和修订号是配着的() {
        assertThat(DictJson.FORMAT_REVISION + ":" + structureFingerprint()).isEqualTo("1:949b28008f0f431d");
    }

    private static String structureFingerprint() {
        StringBuilder text = new StringBuilder();
        List<Class<?>> records = Arrays.stream(DictItems.class.getDeclaredClasses()).filter(Class::isRecord)
                .sorted(Comparator.comparing(Class::getSimpleName)).toList();
        assertThat(records).as("DictItems 里的记录").hasSizeGreaterThanOrEqualTo(19);
        for (Class<?> record : records) {
            text.append(record.getSimpleName()).append('(');
            for (RecordComponent component : record.getRecordComponents()) {
                text.append(component.getGenericType().getTypeName()).append(' ').append(component.getName())
                        .append(',');
            }
            text.append(")\n");
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.toString().getBytes(StandardCharsets.UTF_8)), 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
