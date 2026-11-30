package com.sdp.masterdata.change;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.sdp.common.error.BizException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 操作清单和影响评估怎么存成文字（JSON），以及怎么把一个操作变成对应模块的改动记录。
 * 字段名对不上、枚举值不认识、类型不对，都按“变更单的内容不对”（2801）报出来，说明是第几个操作。
 */
public final class ChangeJson {

    /** 一张变更单最多多少个操作。 */
    public static final int MAX_OPS = 100;
    /** 操作清单存成文字以后最多多长。 */
    public static final int MAX_OPS_LENGTH = 200_000;

    private static final TypeReference<List<StoredOp>> OPS = new TypeReference<>() {
    };

    // 枚举的取值不分大小写：页面接口里的枚举一律小写（契约的写法），模块里的是大写
    private final ObjectMapper mapper = JsonMapper.builder().addModule(new JavaTimeModule())
            .enable(MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build();

    private static final String EFFECTIVE_DATE = "effectiveDate";
    /** 只检查内容时用的占位日期。 */
    private static final LocalDate PLACEHOLDER_DATE = LocalDate.of(2000, 1, 1);

    private record StoredOp(String kind, Map<String, Object> body) {
    }

    public String writeOps(List<ChangeOp> ops) {
        List<StoredOp> stored = ops.stream().map(op -> new StoredOp(op.kind().name(), op.body())).toList();
        String text = write(stored);
        if (text.length() > MAX_OPS_LENGTH) {
            throw invalid("操作清单太长");
        }
        return text;
    }

    public List<ChangeOp> readOps(String text) {
        try {
            List<ChangeOp> ops = new ArrayList<>();
            for (StoredOp stored : mapper.readValue(text, OPS)) {
                ops.add(new ChangeOp(ChangeOpKind.valueOf(stored.kind()), stored.body()));
            }
            return ops;
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw new IllegalStateException("变更单里存的操作清单读不出来", e);
        }
    }

    public String writeImpact(MasterChangeImpact impact) {
        return write(impact);
    }

    public MasterChangeImpact readImpact(String text) {
        if (text == null) {
            return null;
        }
        try {
            return mapper.readValue(text, MasterChangeImpact.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("变更单里存的影响评估读不出来", e);
        }
    }

    /**
     * 只看内容本身对不对，不查库：个数、必填的字段、每个操作能不能变成对应的改动记录。
     * 用编码引用大类的两处在这里先按占位的标识检查。
     */
    public void validate(List<ChangeOp> ops) {
        if (ops == null || ops.isEmpty()) {
            throw invalid("至少要有一个操作");
        }
        if (ops.size() > MAX_OPS) {
            throw invalid("一张变更单最多 " + MAX_OPS + " 个操作");
        }
        for (int i = 0; i < ops.size(); i++) {
            toChange(ops.get(i), i, code -> 1L, PLACEHOLDER_DATE);
        }
        writeOps(ops);
    }

    /**
     * 把一个操作变成对应模块的改动记录。
     *
     * @param index            第几个操作（从 0 起），报错时用
     * @param categoryIdByCode 按编码找大类的标识：用编码引用大类的两处在这里换成标识；找不到返回 null
     * @param effectiveDate    变更单的生效日期：分段字典的新版本从这一天起，操作里不单独给
     */
    public Object toChange(ChangeOp op, int index, Function<String, Long> categoryIdByCode,
            LocalDate effectiveDate) {
        Map<String, Object> body = new LinkedHashMap<>(op.body());
        body.values().removeIf(value -> value == null);
        if (op.kind() == ChangeOpKind.BAND_PUBLISH) {
            if (body.containsKey(EFFECTIVE_DATE)) {
                throw invalid(where(op, index) + "不用给 " + EFFECTIVE_DATE + "：分段的新版本从变更单的生效日期起");
            }
            body.put(EFFECTIVE_DATE, effectiveDate.toString());
        }
        if (op.kind() == ChangeOpKind.PRODUCT_CREATE) {
            resolve(body, ChangeOp.CATEGORY_CODE, "categoryId", index, categoryIdByCode);
        } else if (op.kind() == ChangeOpKind.PRODUCT_MOVE) {
            resolve(body, ChangeOp.TARGET_CATEGORY_CODE, "targetCategoryId", index, categoryIdByCode);
        }
        for (String field : op.kind().required()) {
            if (!body.containsKey(field)) {
                throw invalid(where(op, index) + "缺少 " + field);
            }
        }
        // 两个可以不给的字段：别名不说只对哪家企业就是对全部企业；不说是不是处理待归一写法就按不是
        if (op.kind() == ChangeOpKind.ALIAS_ADD) {
            body.putIfAbsent("enterpriseId", 0L);
        }
        if (op.kind() == ChangeOpKind.ALIAS_ADD || op.kind() == ChangeOpKind.DN_ENTRY_ADD) {
            body.putIfAbsent("fromPending", false);
        }
        try {
            return mapper.convertValue(body, op.kind().changeClass());
        } catch (IllegalArgumentException e) {
            throw invalid(where(op, index) + "字段不对", e);
        }
    }

    private static void resolve(Map<String, Object> body, String codeField, String idField, int index,
            Function<String, Long> categoryIdByCode) {
        Object code = body.remove(codeField);
        if (code == null) {
            if (!body.containsKey(idField)) {
                throw invalid("第 " + (index + 1) + " 个操作缺少 " + idField + "（或 " + codeField + "）");
            }
            return;
        }
        if (body.containsKey(idField)) {
            throw invalid("第 " + (index + 1) + " 个操作的 " + idField + " 和 " + codeField + " 只能给一个");
        }
        Long id = categoryIdByCode.apply(String.valueOf(code));
        if (id == null) {
            throw invalid("第 " + (index + 1) + " 个操作引用的大类 " + limit(String.valueOf(code)) + " 不存在");
        }
        body.put(idField, id);
    }

    private static String where(ChangeOp op, int index) {
        return "第 " + (index + 1) + " 个操作（" + op.kind().label() + "）";
    }

    private static String limit(String text) {
        return text.length() <= 32 ? text : text.substring(0, 32) + "…";
    }

    private String write(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw invalid("内容写不成文字", e);
        }
    }

    private static BizException invalid(String detail) {
        return invalid(detail, null);
    }

    private static BizException invalid(String detail, Throwable cause) {
        return new BizException(MasterChangeErrorCode.CHANGE_INVALID,
                MasterChangeErrorCode.CHANGE_INVALID.message() + "：" + detail, cause);
    }
}
