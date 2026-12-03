package com.sdp.params;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;

/**
 * 一条变更的影响说明：它生效时会跟着改的别的对象，各自从什么改成什么。由 {@link ParamChangeFollowUp} 在提交时算出来，
 * 随变更单存下（param_change.impact），待复核、待生效、变更历史里都带着；生效时实际跟着改了哪些另算一遍，记审计。
 *
 * <p>没有受影响的对象时是一份空清单（{@link #none()}），和“这种变更没有影响说明”（null）不是一回事。
 *
 * @param items 受影响的对象，顺序是算出来时的顺序
 */
public record ParamChangeImpact(List<Item> items) {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final ParamChangeImpact NONE = new ParamChangeImpact(List.of());

    /**
     * 一个受影响的对象。
     *
     * @param objectKey  对象键（例如大类编码）
     * @param objectName 算的那一刻对象的名称
     * @param from       原来的内容里变的那一项
     * @param fromLabel  给人看的写法
     * @param to         跟着改成什么
     * @param toLabel    给人看的写法
     */
    public record Item(String objectKey, String objectName, String from, String fromLabel, String to,
            String toLabel) {
    }

    public ParamChangeImpact {
        items = List.copyOf(items);
    }

    /** 没有受影响的对象。 */
    public static ParamChangeImpact none() {
        return NONE;
    }

    /** 两份并成一份；都为 null 时是 null。 */
    public static ParamChangeImpact merge(ParamChangeImpact first, ParamChangeImpact second) {
        if (first == null || second == null) {
            return first == null ? second : first;
        }
        List<Item> all = new ArrayList<>(first.items());
        all.addAll(second.items());
        return new ParamChangeImpact(all);
    }

    /** 受影响的对象的键。 */
    public List<String> objectKeys() {
        return items.stream().map(Item::objectKey).toList();
    }

    /** 存进变更单的写法。 */
    public String toJson() {
        ObjectNode root = JSON.createObjectNode();
        ArrayNode array = root.putArray("items");
        for (Item item : items) {
            array.addObject().put("objectKey", item.objectKey()).put("objectName", item.objectName())
                    .put("from", item.from()).put("fromLabel", item.fromLabel())
                    .put("to", item.to()).put("toLabel", item.toLabel());
        }
        return root.toString();
    }

    /**
     * 读变更单里存的写法。
     *
     * @return 没有存（null、空白）时为 null
     * @throws IllegalArgumentException 存的内容读不懂
     */
    public static ParamChangeImpact parse(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        JsonNode root;
        try {
            root = JSON.readTree(json);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("影响说明读不懂", e);
        }
        JsonNode array = root == null ? null : root.get("items");
        if (array == null || !array.isArray()) {
            throw new IllegalArgumentException("影响说明读不懂");
        }
        List<Item> items = new ArrayList<>();
        for (JsonNode node : array) {
            items.add(new Item(text(node, "objectKey"), text(node, "objectName"), text(node, "from"),
                    text(node, "fromLabel"), text(node, "to"), text(node, "toLabel")));
        }
        return new ParamChangeImpact(items);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual()) {
            throw new IllegalArgumentException("影响说明读不懂：缺 " + field);
        }
        return value.asText();
    }
}
