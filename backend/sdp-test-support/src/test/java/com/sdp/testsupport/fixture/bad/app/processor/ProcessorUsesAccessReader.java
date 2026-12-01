package com.sdp.testsupport.fixture.bad.app.processor;

/** 数据处理服务用了网关验签的只读入口：读应用和密钥不是它的事。 */
public class ProcessorUsesAccessReader {
    com.sdp.testsupport.fixture.bad.access.gateway.CredentialReader reader;
}
