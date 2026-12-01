package com.sdp.app.gateway.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.app.gateway.open.OpenErrorCode;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;
import com.sdp.masterdata.dict.DictErrorCode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 字典模块的错误码换成对外的：2901、2902 换 2003，3901 换 3007，2903 按内部错误。
 * 字典模块自己的编号一个都不能出现在给 ERP 的响应里。
 */
class DictErrorTranslatorTest {

    /** 开放接口对外能用的错误码，和 OpenErrorCodeTest 里的清单一样。 */
    private static List<ErrorCode> exposed() {
        List<ErrorCode> codes = new ArrayList<>(Arrays.asList(OpenErrorCode.values()));
        codes.addAll(List.of(CommonErrorCode.REQUIRED_FIELD_MISSING, CommonErrorCode.INVALID_FIELD_FORMAT,
                CommonErrorCode.MALFORMED_JSON, CommonErrorCode.TOO_MANY_REQUESTS, CommonErrorCode.INTERNAL_ERROR,
                CommonErrorCode.SERVICE_UNAVAILABLE));
        return codes;
    }

    private static BizException translated(DictErrorCode code) {
        return DictErrorTranslator.toOpen(new BizException(code), "sinceVersion");
    }

    @Test
    void 字典类型不对_换成2003_提示里说是type() {
        BizException open = translated(DictErrorCode.DICT_TYPE_INVALID);

        assertThat(open.errorCode()).isEqualTo(CommonErrorCode.INVALID_FIELD_FORMAT);
        assertThat(open.errorCode().code()).isEqualTo(2003);
        assertThat(open.errorCode().httpStatus()).isEqualTo(400);
        assertThat(open.getMessage()).isEqualTo("字段类型或格式错误：type");
    }

    @Test
    void 版本号的写法不对_换成2003_提示里说是哪个字段() {
        assertThat(translated(DictErrorCode.DICT_VERSION_INVALID).errorCode().code()).isEqualTo(2003);
        assertThat(translated(DictErrorCode.DICT_VERSION_INVALID).getMessage()).isEqualTo("字段类型或格式错误：sinceVersion");
        assertThat(DictErrorTranslator.toOpen(new BizException(DictErrorCode.DICT_VERSION_INVALID), "bandDictVersion")
                .getMessage()).isEqualTo("字段类型或格式错误：bandDictVersion");
    }

    @Test
    void 分段字典版本失效_换成3007_HTTP409_提示照原型() {
        BizException open = translated(DictErrorCode.BAND_VERSION_EXPIRED);

        assertThat(open.errorCode()).isEqualTo(OpenErrorCode.BAND_DICT_VERSION_EXPIRED);
        assertThat(open.errorCode().code()).isEqualTo(3007);
        assertThat(open.errorCode().httpStatus()).isEqualTo(409);
        assertThat(open.getMessage()).isEqualTo("分段字典版本失效");
    }

    @Test
    void 调用方的信息不全_是网关自己没传对_按5001_不把字典模块的提示给出去() {
        BizException open = translated(DictErrorCode.DICT_CALLER_INVALID);

        assertThat(open.errorCode()).isEqualTo(CommonErrorCode.INTERNAL_ERROR);
        assertThat(open.getMessage()).isEqualTo("平台内部错误");
    }

    @Test
    void 字典模块的每一个错误码_换完以后都是对外能用的_编号和HTTP状态不带出去() {
        List<Integer> allowed = exposed().stream().map(ErrorCode::code).toList();
        for (DictErrorCode code : DictErrorCode.values()) {
            BizException open = translated(code);
            assertThat(allowed).as(code.name()).contains(open.errorCode().code());
            assertThat(open.errorCode()).as(code.name()).isNotInstanceOf(DictErrorCode.class);
            assertThat(open.getMessage()).as(code.name()).doesNotContain("29").doesNotContain("39");
            assertThat(open.getCause()).as("原来的异常留在 cause 里，排查用").isInstanceOf(BizException.class);
        }
    }

    @Test
    void 不是字典模块的错误码_原样返回() {
        BizException other = new BizException(CommonErrorCode.SERVICE_UNAVAILABLE);

        assertThat(DictErrorTranslator.toOpen(other, "sinceVersion")).isSameAs(other);
    }
}
