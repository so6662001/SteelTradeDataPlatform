package com.sdp.access.price;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 价格上传的一次变更（表 price_upload_change_log 的一行）。只增不改。
 *
 * @param summary       变更内容的一句话说明
 * @param detail        改范围、改口径默认值时记下改成了什么（JSON）；别的类型为 null
 * @param changedByName 操作人当时的姓名；没有登记姓名时为 null
 */
public record PriceUploadChange(long changeId, long enterpriseId, Type type, String summary, String detail,
                                long changedBy, String changedByName, LocalDateTime createdAt) {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** 变更的类型。{@link #label()} 是原型价格一块变更记录里“类型”一列的叫法，也是通知里“变更的是哪一项”的取值。 */
    public enum Type {

        SWITCH("开关"),
        SCOPE("范围"),
        USAGE("用途"),
        DEFAULTS("口径"),
        PURGE("清除");

        private final String label;

        Type(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** 改范围时记的内容。 */
    public static String detailOf(PriceScope scope) {
        ObjectNode node = JSON.createObjectNode();
        putAll(node.putArray("categories"), scope.categories());
        putAll(node.putArray("products"), scope.products());
        putAll(node.putArray("mills"), scope.mills());
        putAll(node.putArray("warehouses"), scope.warehouses());
        return node.toString();
    }

    /** 改口径默认值时记的内容。 */
    public static String detailOf(PriceDefaults defaults) {
        ObjectNode node = JSON.createObjectNode();
        node.put("taxIncluded", defaults.taxIncluded());
        node.put("priceTerm", defaults.term().name());
        node.put("weightMode", defaults.weightMode().name());
        return node.toString();
    }

    /** 这次变更改成的范围；不是改范围的变更为空。 */
    public Optional<PriceScope> scope() {
        if (type != Type.SCOPE || detail == null) {
            return Optional.empty();
        }
        JsonNode node = read();
        return Optional.of(new PriceScope(strings(node.path("categories")), strings(node.path("products")),
                strings(node.path("mills")), strings(node.path("warehouses"))));
    }

    /** 这次变更改成的口径默认值；不是改口径的变更为空。 */
    public Optional<PriceDefaults> defaults() {
        if (type != Type.DEFAULTS || detail == null) {
            return Optional.empty();
        }
        JsonNode node = read();
        return Optional.of(new PriceDefaults(node.path("taxIncluded").asBoolean(),
                PriceDefaults.Term.valueOf(node.path("priceTerm").asText()),
                PriceDefaults.WeightMode.valueOf(node.path("weightMode").asText())));
    }

    private JsonNode read() {
        try {
            return JSON.readTree(detail);
        } catch (IOException e) {
            throw new IllegalStateException("变更记录里的内容读不出来", e);
        }
    }

    private static void putAll(ArrayNode array, List<String> values) {
        values.forEach(array::add);
    }

    private static List<String> strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(each -> values.add(each.asText()));
        return values;
    }
}
