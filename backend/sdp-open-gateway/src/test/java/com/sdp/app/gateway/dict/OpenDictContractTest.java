package com.sdp.app.gateway.dict;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sdp.app.gateway.web.DictController;
import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.dict.DictJson;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * 契约里字典下发的那一部分和实现对得上（不起应用、不连库）：
 * <ul>
 *   <li>九种字典类型：主数据模块的字典类型、契约里 type 的取值、控制器文档里的取值，三处一样；</li>
 *   <li>九种条目的结构：契约里 OpenDict 开头的结构和字典模块的条目记录（DictItems）逐个字段对——
 *       字段一个不多一个不少、类型一样、总是会输出的字段在契约里是必填。</li>
 * </ul>
 * 响应里的 items 在契约里只写成“对象的数组”，GatewayOpenContractTest 比不到条目的结构，由这里和 DictOpenApiIT 来比。
 */
class OpenDictContractTest {

    private static final OpenDictContract CONTRACT = OpenDictContract.load();
    private static final ObjectMapper JSON = new ObjectMapper();

    /** 字典类型到条目记录：字典模块自己登记的那一份（DictJson），不在这里另抄。 */
    private static final Map<String, Class<?>> ITEM_RECORDS = itemRecords();

    private static Map<String, Class<?>> itemRecords() {
        Map<String, Class<?>> records = new LinkedHashMap<>();
        for (DictType type : DictType.values()) {
            records.put(type.code(), DictJson.itemType(type));
        }
        return records;
    }

    private static List<String> texts(JsonNode array) {
        List<String> out = new ArrayList<>();
        array.forEach(node -> out.add(node.asText()));
        return out;
    }

    // ------------------------------------------------------------ 九种类型

    @Test
    void 九种字典类型_主数据模块_契约_控制器的文档_三处一样() throws Exception {
        List<String> platform = Arrays.stream(DictType.values()).map(DictType::code).toList();
        assertThat(platform).hasSize(9);

        JsonNode typeParameter = null;
        for (JsonNode parameter : CONTRACT.operation().path("parameters")) {
            if ("type".equals(parameter.path("name").asText())) {
                typeParameter = parameter;
            }
        }
        assertThat(typeParameter).as("契约里的路径参数 type").isNotNull();
        assertThat(texts(typeParameter.path("schema").path("enum"))).as("契约里路径参数 type 的取值")
                .containsExactlyElementsOf(platform);
        assertThat(texts(CONTRACT.schema("OpenDictResult").path("properties").path("type").path("enum")))
                .as("契约里响应的 type 的取值").containsExactlyElementsOf(platform);
        assertThat(OpenDictContract.ITEM_SCHEMAS.keySet()).as("每种类型都有条目结构").containsExactlyElementsOf(platform);
        assertThat(ITEM_RECORDS.values()).as("每种类型都有条目记录").doesNotContainNull().allMatch(Class::isRecord);

        Method query = Arrays.stream(DictController.class.getDeclaredMethods())
                .filter(method -> method.getName().equals("query")).findFirst().orElseThrow();
        Parameter documented = Arrays.stream(query.getParameters())
                .map(parameter -> parameter.getAnnotation(Parameter.class))
                .filter(annotation -> annotation != null && annotation.schema().allowableValues().length > 0)
                .findFirst().orElseThrow();
        assertThat(documented.schema().allowableValues()).as("控制器文档里路径参数 type 的取值")
                .containsExactlyElementsOf(platform);
        RecordComponent typeComponent = DictController.OpenDictResult.class.getRecordComponents()[0];
        assertThat(typeComponent.getName()).isEqualTo("type");
        Schema resultType = typeComponent.getAccessor().getAnnotation(Schema.class);
        assertThat(resultType).isNotNull();
        assertThat(resultType.allowableValues()).as("控制器文档里响应的 type 的取值").containsExactlyElementsOf(platform);
    }

    @Test
    void 契约里这个接口的说明_把九种类型对应的条目结构都点了名() {
        String description = CONTRACT.operation().path("description").asText();
        String itemsDescription = CONTRACT.schema("OpenDictResult").path("properties").path("items")
                .path("description").asText();

        OpenDictContract.ITEM_SCHEMAS.forEach((type, schema) -> {
            assertThat(description).as("接口的说明").contains(type).contains(schema);
            assertThat(itemsDescription).as("items 的说明").contains(schema);
            assertThat(CONTRACT.schema(schema).path("description").asText()).as(schema + " 的说明")
                    .contains("type=" + type);
        });
        assertThat(OpenDictContract.types(CONTRACT.schema("OpenDictResult").path("properties").path("items")
                .path("items"))).as("items 里的每一条在契约里只写成对象").containsExactly("object");
    }

    // ------------------------------------------------------------ 条目的结构

    @Test
    void 九种条目的结构_契约和字典模块的条目记录逐个字段一样() {
        List<String> problems = new ArrayList<>();
        ITEM_RECORDS.forEach((type, record) -> compare(record, CONTRACT.itemSchema(type),
                OpenDictContract.ITEM_SCHEMAS.get(type), problems));

        assertThat(problems).as("契约 " + OpenDictContract.FILE + " 里的条目结构和 DictItems 不一样：\n  "
                + String.join("\n  ", problems) + "\n").isEmpty();
    }

    @Test
    void 契约里OpenDict开头的结构_没有哪个是条目用不到的() {
        Set<String> reachable = new TreeSet<>(List.of("OpenDictResponse", "OpenDictResult"));
        OpenDictContract.ITEM_SCHEMAS.values().forEach(name -> collect(name, reachable));

        Set<String> declared = new TreeSet<>(CONTRACT.schemaNames().stream()
                .filter(name -> name.startsWith("OpenDict")).toList());

        assertThat(declared).isEqualTo(reachable).hasSize(21);
    }

    private static void collect(String name, Set<String> seen) {
        if (!seen.add(name)) {
            return;
        }
        for (JsonNode property : CONTRACT.schema(name).path("properties")) {
            JsonNode target = property.has("items") ? property.get("items") : property;
            if (target.has("$ref")) {
                collect(target.get("$ref").asText().substring("#/components/schemas/".length()), seen);
            }
        }
    }

    /** 一个记录和契约里的一个结构逐个字段比。 */
    private static void compare(Class<?> record, JsonNode schema, String where, List<String> problems) {
        if (!OpenDictContract.types(schema).equals(Set.of("object"))) {
            problems.add(where + "：契约里应该是对象");
            return;
        }
        JsonNode properties = schema.path("properties");
        Set<String> required = new TreeSet<>(texts(schema.path("required")));
        JsonInclude include = record.getAnnotation(JsonInclude.class);
        boolean skipsNull = include != null && include.value() == JsonInclude.Include.NON_NULL;

        Set<String> fields = new TreeSet<>();
        for (RecordComponent component : record.getRecordComponents()) {
            String name = component.getName();
            String at = where + "." + name;
            fields.add(name);
            if (!properties.has(name)) {
                problems.add(at + "：契约里没有这个字段");
                continue;
            }
            JsonNode property = properties.get(name);
            Set<String> types = OpenDictContract.types(CONTRACT.resolve(property));
            boolean nullable = types.remove("null");
            boolean primitive = component.getType().isPrimitive();
            if (skipsNull) {
                // 是 null 的字段不输出：契约里不能写成“可以是 null”，除了基本类型都不能是必填（kind 例外，它总是有）
                if (nullable) {
                    problems.add(at + "：是 null 时这个字段不输出，契约里不该写成可以是 null");
                }
            } else {
                // 字段总是输出：契约里必须是必填；基本类型不会是 null
                if (!required.contains(name)) {
                    problems.add(at + "：总是会输出，契约里应该是必填");
                }
                if (primitive && nullable) {
                    problems.add(at + "：不会是 null，契约里不该写成可以是 null");
                }
            }
            compareType(component.getGenericType(), property, types, at, problems);
        }
        properties.fieldNames().forEachRemaining(name -> {
            if (!fields.contains(name)) {
                problems.add(where + "." + name + "：契约里有，条目记录里没有这个字段");
            }
        });
        for (String name : required) {
            if (!fields.contains(name)) {
                problems.add(where + "." + name + "：契约里必填，条目记录里没有这个字段");
            }
        }
    }

    private static void compareType(Type javaType, JsonNode property, Set<String> types, String at,
            List<String> problems) {
        if (javaType == String.class) {
            expect(types, "string", at, problems);
        } else if (javaType == int.class || javaType == Integer.class || javaType == long.class
                || javaType == Long.class) {
            expect(types, "integer", at, problems);
        } else if (javaType == boolean.class || javaType == Boolean.class) {
            expect(types, "boolean", at, problems);
        } else if (javaType == BigDecimal.class) {
            expect(types, "number", at, problems);
        } else if (javaType instanceof ParameterizedType list && list.getRawType() == List.class) {
            if (!expect(types, "array", at, problems)) {
                return;
            }
            JsonNode items = CONTRACT.resolve(property).get("items");
            if (items == null) {
                problems.add(at + "：契约里没有写数组里是什么");
                return;
            }
            Type element = list.getActualTypeArguments()[0];
            Set<String> elementTypes = OpenDictContract.types(CONTRACT.resolve(items));
            if (elementTypes.contains("null")) {
                problems.add(at + "[]：数组里不会有 null");
            }
            compareType(element, items, elementTypes, at + "[]", problems);
        } else if (javaType instanceof Class<?> nested && nested.isRecord()) {
            if (!property.has("$ref")) {
                problems.add(at + "：契约里应该引用一个 OpenDict 开头的结构");
                return;
            }
            compare(nested, CONTRACT.resolve(property), at, problems);
        } else {
            problems.add(at + "：这个测试不认识的 Java 类型 " + javaType.getTypeName());
        }
    }

    private static boolean expect(Set<String> types, String wanted, String at, List<String> problems) {
        if (types.equals(Set.of(wanted))) {
            return true;
        }
        problems.add(at + "：条目记录里是 " + wanted + "，契约里是 " + types);
        return false;
    }

    // ------------------------------------------------------------ 核对器自己拦得住

    @Test
    void 按契约核对JSON的核对器_多一个字段_少一个必填_类型不对_不该是null_取值不在范围里_都报得出来() throws Exception {
        JsonNode region = CONTRACT.itemSchema("region");
        assertThat(CONTRACT.check(JSON.readTree("{\"code\":\"110000\",\"name\":\"北京市\",\"level\":1,"
                + "\"parentCode\":null}"), region, "region")).isEmpty();

        assertThat(CONTRACT.check(JSON.readTree("{\"code\":\"110000\",\"name\":\"北京市\",\"level\":1,"
                + "\"parentCode\":null,\"ownerEnterpriseId\":9}"), region, "region"))
                .containsExactly("region.ownerEnterpriseId：契约里没有这个字段");
        assertThat(CONTRACT.check(JSON.readTree("{\"code\":\"110000\",\"name\":\"北京市\",\"level\":1}"), region,
                "region")).containsExactly("region.parentCode：契约里必填，响应里没有");
        assertThat(CONTRACT.check(JSON.readTree("{\"code\":\"110000\",\"name\":\"北京市\",\"level\":\"1\","
                + "\"parentCode\":null}"), region, "region")).containsExactly("region.level：是 string，契约里是 [integer]");
        assertThat(CONTRACT.check(JSON.readTree("{\"code\":\"110000\",\"name\":null,\"level\":1,"
                + "\"parentCode\":null}"), region, "region")).containsExactly("region.name：是 null，契约里不能是 null");

        JsonNode band = CONTRACT.itemSchema("bands");
        String good = "{\"productCode\":\"1\",\"dimCode\":\"D\",\"apiField\":\"f\",\"kind\":\"CUT\","
                + "\"schemeVersion\":1,\"effectiveDate\":\"2026-11-01\",\"bands\":[{\"seq\":1,\"name\":\"a\","
                + "\"lower\":null,\"upper\":12.5,\"specs\":[]}]}";
        assertThat(CONTRACT.check(JSON.readTree(good), band, "bands")).isEmpty();
        assertThat(CONTRACT.check(JSON.readTree(good.replace("\"CUT\"", "\"SLICE\"")), band, "bands"))
                .containsExactly("bands.kind：取值 SLICE 不在契约列的 [CUT, GROUP, RATIO] 里");
        assertThat(CONTRACT.check(JSON.readTree(good.replace("2026-11-01", "2026/11/01")), band, "bands"))
                .containsExactly("bands.effectiveDate：2026/11/01 不是 yyyy-MM-dd");
        assertThat(CONTRACT.check(JSON.readTree(good.replace("\"specs\":[]", "\"specs\":[1]")), band, "bands"))
                .containsExactly("bands.bands[0].specs[0]：是 integer，契约里是 [string]");
    }
}
