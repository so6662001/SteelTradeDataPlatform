package com.sdp.testsupport.fixture.good.app.gateway;

import com.sdp.testsupport.fixture.good.masterdata.dict.DictCaller;
import com.sdp.testsupport.fixture.good.masterdata.dict.DictQueryService;
import com.sdp.testsupport.fixture.good.masterdata.dict.DictResult;

/** 网关：只用字典查询的入口、调用方（连同它嵌套的环境）和结果。 */
public class GoodGatewayQueriesDict {
    DictQueryService dict;
    DictCaller.Env env;

    DictResult query(DictCaller caller) {
        return dict.query(caller);
    }
}
