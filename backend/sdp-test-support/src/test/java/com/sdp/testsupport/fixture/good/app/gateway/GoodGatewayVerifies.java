package com.sdp.testsupport.fixture.good.app.gateway;

import com.sdp.testsupport.fixture.good.access.AccessCallRecord;
import com.sdp.testsupport.fixture.good.access.AccessEnv;
import com.sdp.testsupport.fixture.good.access.gateway.AccessCallLogCodec;
import com.sdp.testsupport.fixture.good.access.gateway.GoodAccessGatewayReader;

/** 网关：验签的只读入口、调用记录在消息里的写法、两个值类型。 */
public class GoodGatewayVerifies {
    GoodAccessGatewayReader reader;
    AccessCallLogCodec codec;
    AccessCallRecord record;
    AccessEnv env;
}
