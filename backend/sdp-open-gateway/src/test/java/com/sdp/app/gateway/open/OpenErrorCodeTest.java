package com.sdp.app.gateway.open;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.app.gateway.GatewayRepoFiles;
import com.sdp.app.gateway.pipeline.GatewayErrorCode;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCategory;
import com.sdp.common.error.ErrorCode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * 开放接口对外的错误码，和原型“接口文档”页的错误码表逐条对：编号、HTTP 状态、含义都不能和原型不一样，
 * 也不能有原型里没有的。原型的那张表直接从 docs/prototype/downstream/api-docs.html 里读，不在测试里抄一份。
 */
class OpenErrorCodeTest {

    /** 原型错误码表的一行。 */
    private record Row(int code, String category, int http, String text) {
    }

    private static final Pattern ROW = Pattern.compile(
            "\\{ code: (\\d+), cat: '([^']+)', http: (\\d+), t: '([^']+)', fix: ");

    private static Map<Integer, Row> prototype() {
        String html = GatewayRepoFiles.read("docs/prototype/downstream/api-docs.html");
        Map<Integer, Row> rows = new LinkedHashMap<>();
        Matcher matcher = ROW.matcher(html);
        while (matcher.find()) {
            Row row = new Row(Integer.parseInt(matcher.group(1)), matcher.group(2),
                    Integer.parseInt(matcher.group(3)), matcher.group(4));
            assertThat(rows.put(row.code(), row)).as("原型里 %s 出现了两次", row.code()).isNull();
        }
        return rows;
    }

    private static List<ErrorCode> exposed() {
        List<ErrorCode> codes = new ArrayList<>(Arrays.asList(OpenErrorCode.values()));
        codes.addAll(List.of(CommonErrorCode.REQUIRED_FIELD_MISSING, CommonErrorCode.INVALID_FIELD_FORMAT,
                CommonErrorCode.MALFORMED_JSON, CommonErrorCode.TOO_MANY_REQUESTS, CommonErrorCode.INTERNAL_ERROR,
                CommonErrorCode.SERVICE_UNAVAILABLE));
        return codes;
    }

    @Test
    void 原型的错误码表读得出来_一共二十一个() {
        Map<Integer, Row> rows = prototype();
        assertThat(rows.keySet()).containsExactlyInAnyOrder(1001, 1002, 1003, 1004, 1005, 2001, 2002, 2003, 2004,
                2005, 3001, 3002, 3003, 3004, 3005, 3006, 3007, 3008, 4001, 5001, 5002);
    }

    @Test
    void 原型里的每一个错误码都有_编号和HTTP状态一样_含义一样() {
        Map<Integer, ErrorCode> ours = new LinkedHashMap<>();
        exposed().forEach(code -> ours.put(code.code(), code));

        prototype().values().forEach(row -> {
            ErrorCode code = ours.get(row.code());
            assertThat(code).as("原型里的 %s（%s）代码里没有", row.code(), row.text()).isNotNull();
            assertThat(code.httpStatus()).as("%s 的 HTTP 状态", row.code()).isEqualTo(row.http());
            // 原型的文字有的带括号说明（“时间戳过期（偏差超过 5 分钟）”）：括号里的数字是可调的参数，提示里只写括号前面的
            String meaning = row.text().replaceAll("（[^）]*）$", "");
            assertThat(code.message()).as("%s 的含义", row.code()).isEqualTo(meaning);
            assertThat(String.valueOf(row.category().charAt(0))).as("%s 的分类", row.code())
                    .isEqualTo(String.valueOf(row.code() / 1000));
        });
    }

    @Test
    void 开放接口专用的错误码都在原型里_没有自己编的() {
        Set<Integer> known = prototype().keySet();
        for (OpenErrorCode code : OpenErrorCode.values()) {
            assertThat(known).as(code.name()).contains(code.code());
        }
    }

    @Test
    void 编号不重复_也不和公共的错误码重复() {
        Set<Integer> seen = new HashSet<>();
        for (CommonErrorCode code : CommonErrorCode.values()) {
            seen.add(code.code());
        }
        for (OpenErrorCode code : OpenErrorCode.values()) {
            assertThat(seen.add(code.code())).as(code.name() + " 的编号重复了").isTrue();
        }
    }

    @Test
    void 对外的提示不带可调的数字_不带内部细节() {
        for (OpenErrorCode code : OpenErrorCode.values()) {
            assertThat(code.message()).as(code.name()).isNotBlank().doesNotContainPattern("[0-9]")
                    .doesNotContain("Redis").doesNotContain("Exception").doesNotContain("SQL").doesNotContain("sk_");
        }
    }

    @Test
    void 网关内部的错误码_都在x9xx子段的30到39_都是平台内部一类_不和对外的撞号() {
        Set<Integer> outside = new HashSet<>(prototype().keySet());
        for (CommonErrorCode code : CommonErrorCode.values()) {
            outside.add(code.code());
        }
        Set<Integer> seen = new HashSet<>();
        for (GatewayErrorCode code : GatewayErrorCode.values()) {
            assertThat(code.code() % 1000).as(code.name()).isBetween(930, 939);
            assertThat(code.category()).as(code.name()).isEqualTo(ErrorCategory.INTERNAL);
            assertThat(code.httpStatus()).as(code.name()).isEqualTo(503);
            assertThat(outside).as(code.name()).doesNotContain(code.code());
            assertThat(seen.add(code.code())).as(code.name() + " 的编号重复了").isTrue();
        }
    }
}
