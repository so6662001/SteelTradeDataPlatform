package com.sdp.engine.admission;

import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;

/**
 * 查询形态不合要求。按“参数不合法”拒绝（错误码 2003），不新增错误码；是拒绝，不是屏蔽以后显示。
 */
public class QueryRejectedException extends BizException {

    private final QueryRejectReason reason;

    public QueryRejectedException(QueryRejectReason reason) {
        super(CommonErrorCode.INVALID_FIELD_FORMAT, reason.message());
        this.reason = reason;
    }

    public QueryRejectReason reason() {
        return reason;
    }
}
