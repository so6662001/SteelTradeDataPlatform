package com.sdp.testsupport.fixture.bad.app.processor;

/** 数据处理服务用了 access 根包里写调用日志用不到的类。 */
public class ProcessorUsesAccessAdmin {
    com.sdp.testsupport.fixture.bad.access.Plain admin;
}
