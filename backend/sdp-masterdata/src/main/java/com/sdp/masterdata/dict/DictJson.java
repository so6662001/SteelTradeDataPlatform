package com.sdp.masterdata.dict;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamWriteFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sdp.masterdata.change.DictType;
import java.io.IOException;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 字典内容存进共用缓存时的文字（JSON）：外面一层写着是哪种字典的哪一版，读出来先核对，再还原成条目。
 */
public final class DictJson {

    /**
     * 条目结构的修订号，是共用缓存键的一部分。{@link DictItems} 里任何一个记录的字段变了就加一：
     * 发版期间新旧两种程序同时在跑，各自只认自己这一版结构的键，不会把对方存的读出来用。
     */
    public static final int FORMAT_REVISION = 1;

    private static final Map<DictType, Class<?>> ITEM_TYPES = new EnumMap<>(DictType.class);

    static {
        ITEM_TYPES.put(DictType.CATEGORY, DictItems.CategoryItem.class);
        ITEM_TYPES.put(DictType.MATERIAL, DictItems.MaterialItem.class);
        ITEM_TYPES.put(DictType.MILL, DictItems.MillItem.class);
        ITEM_TYPES.put(DictType.REGION, DictItems.RegionItem.class);
        ITEM_TYPES.put(DictType.ENUM, DictItems.EnumItem.class);
        ITEM_TYPES.put(DictType.DIMENSION_TEMPLATES, DictItems.ProductTemplateItem.class);
        ITEM_TYPES.put(DictType.BANDS, DictItems.BandSchemeItem.class);
        ITEM_TYPES.put(DictType.UNITS, DictItems.UnitItem.class);
        ITEM_TYPES.put(DictType.DIMENSION_VALUES, DictItems.DimValuesItem.class);
    }

    private final ObjectMapper mapper = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN)
            .build();

    /** 这种字典的条目是哪个记录类型。 */
    public static Class<?> itemType(DictType type) {
        return ITEM_TYPES.get(type);
    }

    public String write(DictContent content) {
        ObjectNode root = mapper.createObjectNode();
        root.put("type", content.type().code());
        root.put("version", content.version());
        root.set("items", mapper.valueToTree(content.items()));
        try {
            return mapper.writeValueAsString(root);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("字典 " + content.type().code() + " 的内容写不成文字", e);
        }
    }

    /**
     * 还原。文字不是这种字典的这一版、读不懂、结构对不上，都当作没有（返回空），调用的一方改去读库。
     */
    public Optional<DictContent> read(DictType type, String version, String text) {
        try {
            JsonNode root = mapper.readTree(text);
            if (root == null || !root.isObject() || !type.code().equals(root.path("type").asText(null))
                    || !version.equals(root.path("version").asText(null)) || !root.path("items").isArray()) {
                return Optional.empty();
            }
            JavaType listType = mapper.getTypeFactory().constructCollectionType(List.class, ITEM_TYPES.get(type));
            List<?> items = mapper.readerFor(listType).readValue(root.get("items"));
            return Optional.of(new DictContent(type, version, items));
        } catch (IOException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
