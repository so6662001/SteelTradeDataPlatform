package com.sdp.app.gateway.dict;

import com.fasterxml.jackson.databind.JsonNode;
import com.sdp.app.gateway.GatewayRepoFiles;
import com.sdp.testsupport.contract.ContractFiles;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 契约 contracts/open/sdp-open-gateway.yaml 里字典下发的那一部分，和一个按契约里的结构核对 JSON 的小核对器。
 *
 * <p>为什么要有它：九种字典的条目结构不一样，响应里的 items 在契约里只能写成“对象的数组”（后端的比对器不认
 * “几种结构任选其一”），九种条目的结构另写成九个 OpenDict 开头的结构。比对器比不到它们，由这里的核对器来比：
 * 字段一个不能多、必填的一个不能少、类型和能不能是 null 要对、枚举的取值要在契约列的范围里。
 */
final class OpenDictContract {

    static final String FILE = "contracts/open/sdp-open-gateway.yaml";
    static final String PATH = "/openapi/v1/dicts/{type}";

    /** 字典类型到条目结构的名字。 */
    static final Map<String, String> ITEM_SCHEMAS = itemSchemas();

    private final JsonNode root;

    private OpenDictContract(JsonNode root) {
        this.root = root;
    }

    static OpenDictContract load() {
        return new OpenDictContract(ContractFiles.read(GatewayRepoFiles.root().resolve(FILE)));
    }

    private static Map<String, String> itemSchemas() {
        Map<String, String> names = new LinkedHashMap<>();
        names.put("category", "OpenDictCategoryItem");
        names.put("material", "OpenDictMaterialItem");
        names.put("mill", "OpenDictMillItem");
        names.put("region", "OpenDictRegionItem");
        names.put("enum", "OpenDictEnumItem");
        names.put("dimension-templates", "OpenDictTemplateItem");
        names.put("bands", "OpenDictBandSchemeItem");
        names.put("units", "OpenDictUnitItem");
        names.put("dimension-values", "OpenDictDimValuesItem");
        return names;
    }

    JsonNode operation() {
        return root.path("paths").path(PATH).path("get");
    }

    JsonNode schema(String name) {
        JsonNode schema = root.path("components").path("schemas").path(name);
        if (schema.isMissingNode()) {
            throw new IllegalArgumentException("契约里没有结构 " + name);
        }
        return schema;
    }

    /** 契约里所有结构的名字。 */
    List<String> schemaNames() {
        List<String> names = new ArrayList<>();
        root.path("components").path("schemas").fieldNames().forEachRemaining(names::add);
        return names;
    }

    /** 这种字典的条目在契约里的结构。 */
    JsonNode itemSchema(String type) {
        String name = ITEM_SCHEMAS.get(type);
        if (name == null) {
            throw new IllegalArgumentException("不认识的字典类型 " + type);
        }
        return schema(name);
    }

    /** 跟着引用走到结构本体。 */
    JsonNode resolve(JsonNode schema) {
        JsonNode current = schema;
        while (current.has("$ref")) {
            String ref = current.get("$ref").asText();
            String prefix = "#/components/schemas/";
            if (!ref.startsWith(prefix)) {
                throw new IllegalArgumentException("读不懂的引用 " + ref);
            }
            current = schema(ref.substring(prefix.length()));
        }
        return current;
    }

    /** 结构允许的类型，例如 [string, null]。 */
    static Set<String> types(JsonNode schema) {
        Set<String> types = new TreeSet<>();
        JsonNode type = schema.path("type");
        if (type.isArray()) {
            type.forEach(t -> types.add(t.asText()));
        } else if (type.isTextual()) {
            types.add(type.asText());
        }
        return types;
    }

    /**
     * 按契约里的结构核对一个值。
     *
     * @return 不符合的地方；空的就是符合
     */
    List<String> check(JsonNode value, JsonNode schema, String where) {
        List<String> problems = new ArrayList<>();
        check(value, schema, where, problems);
        return problems;
    }

    private void check(JsonNode value, JsonNode declared, String where, List<String> problems) {
        JsonNode schema = resolve(declared);
        Set<String> types = types(schema);
        if (types.isEmpty()) {
            problems.add(where + "：契约里没有写类型");
            return;
        }
        if (value == null || value.isMissingNode()) {
            problems.add(where + "：没有值");
            return;
        }
        if (value.isNull()) {
            if (!types.contains("null")) {
                problems.add(where + "：是 null，契约里不能是 null");
            }
            return;
        }
        String actual = typeOf(value);
        boolean matches = types.contains(actual) || ("integer".equals(actual) && types.contains("number"));
        if (!matches) {
            problems.add(where + "：是 " + actual + "，契约里是 " + types);
            return;
        }
        if (schema.has("enum")) {
            List<String> allowed = new ArrayList<>();
            schema.get("enum").forEach(e -> allowed.add(e.isNull() ? null : e.asText()));
            if (!allowed.contains(value.asText())) {
                problems.add(where + "：取值 " + value.asText() + " 不在契约列的 " + allowed + " 里");
            }
        }
        if ("date".equals(schema.path("format").asText()) && !value.asText().matches("\\d{4}-\\d{2}-\\d{2}")) {
            problems.add(where + "：" + value.asText() + " 不是 yyyy-MM-dd");
        }
        if (value.isArray()) {
            JsonNode items = schema.get("items");
            if (items == null) {
                problems.add(where + "：契约里没有写数组里是什么");
                return;
            }
            for (int i = 0; i < value.size(); i++) {
                check(value.get(i), items, where + "[" + i + "]", problems);
            }
        }
        if (value.isObject()) {
            checkObject(value, schema, where, problems);
        }
    }

    private void checkObject(JsonNode value, JsonNode schema, String where, List<String> problems) {
        JsonNode properties = schema.path("properties");
        for (JsonNode required : schema.path("required")) {
            if (!value.has(required.asText())) {
                problems.add(where + "." + required.asText() + "：契约里必填，响应里没有");
            }
        }
        for (Iterator<Map.Entry<String, JsonNode>> it = value.fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> field = it.next();
            if (!properties.has(field.getKey())) {
                problems.add(where + "." + field.getKey() + "：契约里没有这个字段");
                continue;
            }
            check(field.getValue(), properties.get(field.getKey()), where + "." + field.getKey(), problems);
        }
    }

    private static String typeOf(JsonNode value) {
        if (value.isTextual()) {
            return "string";
        }
        if (value.isBoolean()) {
            return "boolean";
        }
        if (value.isIntegralNumber()) {
            return "integer";
        }
        if (value.isNumber()) {
            return "number";
        }
        if (value.isArray()) {
            return "array";
        }
        if (value.isObject()) {
            return "object";
        }
        return value.getNodeType().name();
    }
}
