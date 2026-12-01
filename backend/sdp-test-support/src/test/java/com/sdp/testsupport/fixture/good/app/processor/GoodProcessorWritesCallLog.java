package com.sdp.testsupport.fixture.good.app.processor;

import com.sdp.testsupport.fixture.good.access.AccessCallLogWriter;
import com.sdp.testsupport.fixture.good.access.AccessCallRecord;
import com.sdp.testsupport.fixture.good.access.AccessEnv;
import com.sdp.testsupport.fixture.good.access.gateway.AccessCallLogCodec;

/** 数据处理服务：只用写调用日志的入口。 */
public class GoodProcessorWritesCallLog {
    AccessCallLogWriter writer;
    AccessCallRecord record;
    AccessEnv env;
    AccessCallLogCodec codec;
}
