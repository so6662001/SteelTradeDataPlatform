package com.sdp.testsupport.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.MissingNode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 把接口契约（contracts/openapi/ 下手写的 OpenAPI）和后端实际输出的接口文档（springdoc 的 /v3/api-docs）逐项比对。
 *
 * <p>比什么：
 * <ul>
 *   <li>契约里的每个地址和方法，后端都实现了；后端 /api/ 下的每个地址和方法，契约里都有。
 *       不在 /api/ 下的地址不看（/stub/ 下替身专用的地址、管理端点都不进契约）。</li>
 *   <li>参数：名字、位置（查询串、路径、请求头）、类型、必填与否。</li>
 *   <li>请求体和成功响应里 data 的内容：字段名、类型（含能不能是 null、枚举的取值、契约写了的 format）、必填与否，逐层往下比。</li>
 * </ul>
 * 不比什么：说明文字、示例、长度和取值范围这类约束、出错的响应（后端的出错响应由统一的异常处理给出）。
 *
 * <p>两边的写法不必一样，意思一样就行：用不用 $ref、schema 叫什么名字、“可以是 null”写成
 * {@code type: [x, 'null']} 还是 {@code nullable: true}，都不算差异。读不懂的写法会报出来，不会当成一致。
 */
public final class ContractComparator {

    /** 差异的种类。 */
    public enum Kind {
        NOT_IMPLEMENTED("契约里有，后端没有实现"),
        NOT_IN_CONTRACT("后端有，契约里没有"),
        PARAMETER_MISSING("契约里有这个参数，后端没有"),
        PARAMETER_EXTRA("后端多了一个契约里没有的参数"),
        REQUEST_BODY("请求体对不上"),
        SUCCESS_STATUS("成功时的 HTTP 状态对不上"),
        ENVELOPE("后端的返回不是统一结构"),
        FIELD_MISSING("契约里有这个字段，后端没有"),
        FIELD_EXTRA("后端多了一个契约里没有的字段"),
        TYPE("类型不一样"),
        NULLABLE("能不能是 null 不一样"),
        ENUM("枚举的取值不一样"),
        REQUIRED("必填与否不一样"),
        UNSUPPORTED("比对器读不懂的写法");

        private final String text;

        Kind(String text) {
            this.text = text;
        }

        public String text() {
            return text;
        }
    }

    /**
     * 一处差异。
     *
     * @param kind   种类
     * @param where  在哪：操作，加上参数名或字段的路径
     * @param detail 契约是什么、后端是什么
     */
    public record Difference(Kind kind, String where, String detail) {

        @Override
        public String toString() {
            return kind.text() + "：" + where + (detail.isEmpty() ? "" : "（" + detail + "）");
        }
    }

    private static final List<String> METHODS = List.of("get", "post", "put", "patch", "delete", "head", "options", "trace");
    private static final String API_PREFIX = "/api/";
    private static final String JSON = "application/json";
    private static final String REF_PREFIX = "#/components/schemas/";
    private static final List<String> ENVELOPE_FIELDS = List.of("code", "message", "requestId", "data");

    private final JsonNode contract;
    private final JsonNode actual;
    private final List<Difference> differences = new ArrayList<>();

    private ContractComparator(JsonNode contract, JsonNode actual) {
        this.contract = contract;
        this.actual = actual;
    }

    /**
     * 比对一份契约和后端输出的接口文档。
     *
     * @return 全部差异；一致时是空的
     */
    public static List<Difference> compare(JsonNode contract, JsonNode actual) {
        ContractComparator comparator = new ContractComparator(contract, actual);
        comparator.run();
        return List.copyOf(comparator.differences);
    }

    /** 这个应用还没有契约文件：后端也不能有 /api/ 下的接口。 */
    public static List<Difference> compareWithoutContract(JsonNode actual) {
        List<Difference> out = new ArrayList<>();
        operations(actual).keySet().stream()
                .filter(key -> pathOf(key).startsWith(API_PREFIX))
                .forEach(key -> out.add(new Difference(Kind.NOT_IN_CONTRACT, key, "这个应用还没有契约文件")));
        return out;
    }

    private void run() {
        Map<String, JsonNode> wanted = operations(contract);
        Map<String, JsonNode> present = operations(actual);
        for (Map.Entry<String, JsonNode> entry : wanted.entrySet()) {
            JsonNode implemented = present.get(entry.getKey());
            if (implemented == null) {
                report(Kind.NOT_IMPLEMENTED, entry.getKey(), "");
            } else {
                compareOperation(entry.getKey(), entry.getValue(), implemented);
            }
        }
        for (String key : present.keySet()) {
            if (pathOf(key).startsWith(API_PREFIX) && !wanted.containsKey(key)) {
                report(Kind.NOT_IN_CONTRACT, key, "");
            }
        }
    }

    /** 接口文档里的全部操作，键是“方法 地址”，例如 "GET /api/biz/session"。 */
    private static Map<String, JsonNode> operations(JsonNode doc) {
        Map<String, JsonNode> out = new LinkedHashMap<>();
        JsonNode paths = doc.path("paths");
        for (Iterator<Map.Entry<String, JsonNode>> it = paths.fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> path = it.next();
            for (String method : METHODS) {
                JsonNode operation = path.getValue().get(method);
                if (operation != null && operation.isObject()) {
                    out.put(method.toUpperCase() + " " + path.getKey(), operation);
                }
            }
        }
        return out;
    }

    private static String pathOf(String key) {
        return key.substring(key.indexOf(' ') + 1);
    }

    private void compareOperation(String where, JsonNode wanted, JsonNode implemented) {
        compareParameters(where, wanted, implemented);
        compareRequestBody(where, wanted, implemented);
        compareSuccessResponses(where, wanted, implemented);
    }

    // ------------------------------------------------------------ 参数

    private void compareParameters(String where, JsonNode wanted, JsonNode implemented) {
        Map<String, JsonNode> wantedParams = parameters(wanted);
        Map<String, JsonNode> presentParams = parameters(implemented);
        for (Map.Entry<String, JsonNode> entry : wantedParams.entrySet()) {
            String at = where + " 参数 " + entry.getKey();
            JsonNode present = presentParams.get(entry.getKey());
            if (present == null) {
                report(Kind.PARAMETER_MISSING, at, "");
                continue;
            }
            boolean wantedRequired = entry.getValue().path("required").asBoolean(false);
            boolean presentRequired = present.path("required").asBoolean(false);
            if (wantedRequired != presentRequired) {
                report(Kind.REQUIRED, at, "契约：" + requiredText(wantedRequired) + "；后端：" + requiredText(presentRequired));
            }
            compareSchema(at, entry.getValue().path("schema"), present.path("schema"), new HashSet<>());
        }
        for (String key : presentParams.keySet()) {
            if (!wantedParams.containsKey(key)) {
                report(Kind.PARAMETER_EXTRA, where + " 参数 " + key, "");
            }
        }
    }

    /** 一个操作的参数，键是“名字（位置）”。 */
    private static Map<String, JsonNode> parameters(JsonNode operation) {
        Map<String, JsonNode> out = new LinkedHashMap<>();
        for (JsonNode parameter : operation.path("parameters")) {
            out.put(parameter.path("name").asText() + "（" + parameter.path("in").asText() + "）", parameter);
        }
        return out;
    }

    // ------------------------------------------------------------ 请求体

    private void compareRequestBody(String where, JsonNode wanted, JsonNode implemented) {
        String at = where + " 请求体";
        JsonNode wantedBody = wanted.get("requestBody");
        JsonNode presentBody = implemented.get("requestBody");
        if (wantedBody == null && presentBody == null) {
            return;
        }
        if (wantedBody == null || presentBody == null) {
            report(Kind.REQUEST_BODY, at, "契约：" + (wantedBody == null ? "没有请求体" : "有请求体")
                    + "；后端：" + (presentBody == null ? "没有请求体" : "有请求体"));
            return;
        }
        boolean wantedRequired = wantedBody.path("required").asBoolean(false);
        boolean presentRequired = presentBody.path("required").asBoolean(false);
        if (wantedRequired != presentRequired) {
            report(Kind.REQUIRED, at, "契约：" + requiredText(wantedRequired) + "；后端：" + requiredText(presentRequired));
        }
        JsonNode wantedSchema = wantedBody.path("content").path(JSON).get("schema");
        JsonNode presentSchema = presentBody.path("content").path(JSON).get("schema");
        if (wantedSchema == null || presentSchema == null) {
            report(Kind.REQUEST_BODY, at, "契约" + (wantedSchema == null ? "没有" : "有") + " " + JSON + " 的内容；后端"
                    + (presentSchema == null ? "没有" : "有"));
            return;
        }
        compareSchema(at, wantedSchema, presentSchema, new HashSet<>());
    }

    // ------------------------------------------------------------ 成功的响应

    private void compareSuccessResponses(String where, JsonNode wanted, JsonNode implemented) {
        Set<String> wantedStatuses = successStatuses(wanted);
        Set<String> presentStatuses = successStatuses(implemented);
        if (!wantedStatuses.equals(presentStatuses)) {
            report(Kind.SUCCESS_STATUS, where, "契约：" + wantedStatuses + "；后端：" + presentStatuses);
        }
        for (String status : wantedStatuses) {
            if (!presentStatuses.contains(status)) {
                continue;
            }
            String at = where + " 响应 " + status;
            JsonNode wantedSchema = wanted.path("responses").path(status).path("content").path(JSON).get("schema");
            JsonNode presentSchema = implemented.path("responses").path(status).path("content").path(JSON).get("schema");
            if (wantedSchema == null) {
                report(Kind.UNSUPPORTED, at, "契约里这个响应没有 " + JSON + " 的 schema");
                continue;
            }
            if (presentSchema == null) {
                report(Kind.ENVELOPE, at, "后端的这个响应没有 " + JSON + " 的内容");
                continue;
            }
            JsonNode wantedEnvelope = unwrap(contract, wantedSchema, at, "契约").schema();
            JsonNode presentEnvelope = unwrap(actual, presentSchema, at, "后端").schema();
            List<String> missing = ENVELOPE_FIELDS.stream().filter(f -> !presentEnvelope.path("properties").has(f)).toList();
            if (!missing.isEmpty()) {
                report(Kind.ENVELOPE, at, "缺少 " + String.join("、", missing) + "；控制器要返回 ApiResponse");
                continue;
            }
            compareSchema(at + " data", wantedEnvelope.path("properties").path("data"),
                    presentEnvelope.path("properties").path("data"), new HashSet<>());
        }
    }

    private static Set<String> successStatuses(JsonNode operation) {
        Set<String> out = new TreeSet<>();
        operation.path("responses").fieldNames().forEachRemaining(status -> {
            if (status.matches("2\\d\\d")) {
                out.add(status);
            }
        });
        return out;
    }

    // ------------------------------------------------------------ schema

    /**
     * 归一以后的 schema。
     *
     * @param schema   本体（跟过 $ref、去掉了 null 以后）
     * @param type     本体的类型；没有写类型时是空串
     * @param nullable 能不能是 null
     * @param ref      经过的最后一个 $ref 的名字，没有经过 $ref 时是 null
     */
    private record Unwrapped(JsonNode schema, String type, boolean nullable, String ref) {

        /** 什么都没写的 schema：后端的 Void、Object 会输出成这样。 */
        boolean isAnything() {
            return type.isEmpty() && !nullable && schema.isEmpty();
        }

        /** 只能是 null。 */
        boolean isNullOnly() {
            return type.isEmpty() && nullable;
        }

        String describe() {
            String base = type.isEmpty() ? (nullable ? "null" : "没有写类型") : type;
            String format = schema.path("format").asText("");
            return base + (format.isEmpty() ? "" : "（" + format + "）") + (nullable && !type.isEmpty() ? "，可以是 null" : "");
        }
    }

    private Unwrapped unwrap(JsonNode doc, JsonNode schema, String where, String side) {
        JsonNode node = schema == null ? MissingNode.getInstance() : schema;
        boolean nullable = false;
        String ref = null;
        Set<String> followed = new HashSet<>();
        while (true) {
            if (node.has("$ref")) {
                String target = node.get("$ref").asText();
                String name = target.startsWith(REF_PREFIX) ? target.substring(REF_PREFIX.length()) : null;
                JsonNode resolved = name == null ? null : doc.path("components").path("schemas").get(name);
                if (resolved == null || !followed.add(name)) {
                    report(Kind.UNSUPPORTED, where, side + "的引用 " + target + " 找不到或者绕回了自己");
                    return new Unwrapped(MissingNode.getInstance(), "", nullable, ref);
                }
                ref = name;
                node = resolved;
                continue;
            }
            if (node.path("nullable").asBoolean(false)) {
                nullable = true;
            }
            JsonNode union = node.has("oneOf") ? node.get("oneOf") : node.has("anyOf") ? node.get("anyOf") : null;
            if (union == null && node.has("allOf") && node.get("allOf").size() == 1) {
                node = node.get("allOf").get(0);
                continue;
            }
            if (union != null) {
                List<JsonNode> others = new ArrayList<>();
                for (JsonNode option : union) {
                    if ("null".equals(option.path("type").asText())) {
                        nullable = true;
                    } else {
                        others.add(option);
                    }
                }
                if (others.size() == 1) {
                    node = others.get(0);
                    continue;
                }
                report(Kind.UNSUPPORTED, where, side + "用了“几种类型任选其一”的写法，比对器只认“某个类型或 null”");
                return new Unwrapped(MissingNode.getInstance(), "", nullable, ref);
            }
            if (node.has("allOf")) {
                report(Kind.UNSUPPORTED, where, side + "用了 allOf 拼接多个 schema，比对器不支持");
                return new Unwrapped(MissingNode.getInstance(), "", nullable, ref);
            }
            break;
        }
        List<String> types = new ArrayList<>();
        JsonNode type = node.path("type");
        if (type.isArray()) {
            type.forEach(t -> types.add(t.asText()));
        } else if (type.isTextual()) {
            types.add(type.asText());
        }
        if (types.remove("null")) {
            nullable = true;
        }
        if (types.size() > 1) {
            report(Kind.UNSUPPORTED, where, side + "的 type 写了多种类型 " + types);
            return new Unwrapped(node, "", nullable, ref);
        }
        String single = types.isEmpty() ? "" : types.get(0);
        if (single.isEmpty() && !nullable) {
            if (node.has("properties") || node.has("additionalProperties")) {
                single = "object";
            } else if (node.has("items")) {
                single = "array";
            }
        }
        return new Unwrapped(node, single, nullable, ref);
    }

    private void compareSchema(String where, JsonNode wantedSchema, JsonNode presentSchema, Set<String> visiting) {
        int before = differences.size();
        Unwrapped wanted = unwrap(contract, wantedSchema, where, "契约");
        Unwrapped present = unwrap(actual, presentSchema, where, "后端");
        if (differences.size() > before) {
            return;
        }
        if (wanted.ref() != null && present.ref() != null && !visiting.add(wanted.ref() + "|" + present.ref())) {
            return;
        }

        if (wanted.isNullOnly()) {
            if (!present.isAnything() && !present.isNullOnly()) {
                report(Kind.TYPE, where, "契约：没有内容（null）；后端：" + present.describe());
            }
            return;
        }
        if (!wanted.type().equals(present.type())) {
            report(Kind.TYPE, where, "契约：" + wanted.describe() + "；后端：" + present.describe());
            return;
        }
        if (wanted.nullable() != present.nullable()) {
            report(Kind.NULLABLE, where, "契约：" + nullableText(wanted.nullable()) + "；后端：" + nullableText(present.nullable()));
        }
        String wantedFormat = wanted.schema().path("format").asText("");
        if (!wantedFormat.isEmpty() && !wantedFormat.equals(present.schema().path("format").asText(""))) {
            report(Kind.TYPE, where, "契约：" + wanted.describe() + "；后端：" + present.describe());
        }
        Set<String> wantedEnum = enumOf(wanted.schema());
        Set<String> presentEnum = enumOf(present.schema());
        if (!wantedEnum.equals(presentEnum)) {
            report(Kind.ENUM, where, "契约：" + (wantedEnum.isEmpty() ? "不是枚举" : wantedEnum.toString())
                    + "；后端：" + (presentEnum.isEmpty() ? "不是枚举" : presentEnum.toString()));
        }

        if ("array".equals(wanted.type())) {
            compareSchema(where + "[]", wanted.schema().get("items"), present.schema().get("items"), visiting);
        }
        if ("object".equals(wanted.type())) {
            compareObject(where, wanted.schema(), present.schema(), visiting);
        }
    }

    private void compareObject(String where, JsonNode wanted, JsonNode present, Set<String> visiting) {
        JsonNode wantedMap = mapValueSchema(wanted);
        JsonNode presentMap = mapValueSchema(present);
        if (wantedMap != null || presentMap != null) {
            if (wantedMap == null || presentMap == null) {
                report(Kind.TYPE, where, "契约：" + (wantedMap == null ? "固定字段的对象" : "键不固定的对象（additionalProperties）")
                        + "；后端：" + (presentMap == null ? "固定字段的对象" : "键不固定的对象（additionalProperties）"));
                return;
            }
            compareSchema(where + ".*", wantedMap, presentMap, visiting);
        }

        JsonNode wantedProps = wanted.path("properties");
        JsonNode presentProps = present.path("properties");
        Set<String> wantedRequired = textSet(wanted.path("required"));
        Set<String> presentRequired = textSet(present.path("required"));
        for (Iterator<String> it = wantedProps.fieldNames(); it.hasNext(); ) {
            String name = it.next();
            String at = where + "." + name;
            if (!presentProps.has(name)) {
                report(Kind.FIELD_MISSING, at, "契约里它是" + requiredText(wantedRequired.contains(name)) + "的");
                continue;
            }
            if (wantedRequired.contains(name) != presentRequired.contains(name)) {
                report(Kind.REQUIRED, at, "契约：" + requiredText(wantedRequired.contains(name))
                        + "；后端：" + requiredText(presentRequired.contains(name)));
            }
            compareSchema(at, wantedProps.get(name), presentProps.get(name), visiting);
        }
        for (Iterator<String> it = presentProps.fieldNames(); it.hasNext(); ) {
            String name = it.next();
            if (!wantedProps.has(name)) {
                report(Kind.FIELD_EXTRA, where + "." + name, "");
            }
        }
    }

    /** 键不固定的对象（Map）的值的 schema；不是这种对象时返回 null。 */
    private static JsonNode mapValueSchema(JsonNode schema) {
        JsonNode additional = schema.get("additionalProperties");
        return additional != null && additional.isObject() ? additional : null;
    }

    private static Set<String> enumOf(JsonNode schema) {
        return textSet(schema.path("enum"));
    }

    private static Set<String> textSet(JsonNode array) {
        Set<String> out = new LinkedHashSet<>();
        array.forEach(item -> out.add(item.asText()));
        return new TreeSet<>(out);
    }

    private static String requiredText(boolean required) {
        return required ? "必填" : "选填";
    }

    private static String nullableText(boolean nullable) {
        return nullable ? "可以是 null" : "不能是 null";
    }

    private void report(Kind kind, String where, String detail) {
        differences.add(new Difference(kind, where, detail));
    }
}
