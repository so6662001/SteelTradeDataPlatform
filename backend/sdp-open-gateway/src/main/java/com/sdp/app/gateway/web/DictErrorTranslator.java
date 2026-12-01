package com.sdp.app.gateway.web;

import com.sdp.app.gateway.open.OpenErrorCode;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;
import com.sdp.masterdata.dict.DictErrorCode;

/**
 * 字典模块的错误码换成开放接口对外的错误码。对外只能用原型“接口文档”页错误码表里有的编号，
 * 字典模块自己的编号（x9xx 子段）不能出现在给 ERP 的响应里。
 *
 * <ul>
 *   <li>字典类型不对（2901）、版本号的写法不对（2902）：2003 字段类型或格式错误，提示里带上是哪个字段；</li>
 *   <li>分段字典版本失效（3901）：3007，HTTP 409；</li>
 *   <li>调用方的信息不全（2903）：这是网关自己没有传对，不是 ERP 的错，按 5001 平台内部错误。</li>
 * </ul>
 */
public final class DictErrorTranslator {

    private DictErrorTranslator() {
    }

    /**
     * @param error 字典模块抛出来的业务异常
     * @param field 版本号的写法不对时，是请求里的哪个字段（sinceVersion、bandDictVersion）
     * @return 对外的业务异常；不是字典模块的错误码时原样返回
     */
    public static BizException toOpen(BizException error, String field) {
        ErrorCode code = error.errorCode();
        if (!(code instanceof DictErrorCode dictCode)) {
            return error;
        }
        return switch (dictCode) {
            case DICT_TYPE_INVALID -> invalidFormat("type", error);
            case DICT_VERSION_INVALID -> invalidFormat(field, error);
            case BAND_VERSION_EXPIRED -> new BizException(OpenErrorCode.BAND_DICT_VERSION_EXPIRED,
                    OpenErrorCode.BAND_DICT_VERSION_EXPIRED.message(), error);
            case DICT_CALLER_INVALID -> new BizException(CommonErrorCode.INTERNAL_ERROR,
                    CommonErrorCode.INTERNAL_ERROR.message(), error);
        };
    }

    private static BizException invalidFormat(String field, BizException cause) {
        return new BizException(CommonErrorCode.INVALID_FIELD_FORMAT,
                CommonErrorCode.INVALID_FIELD_FORMAT.message() + "：" + field, cause);
    }
}
