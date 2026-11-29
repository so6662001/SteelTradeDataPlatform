package com.sdp.testsupport.fixture.bad.engine;

/** 引擎要读披露参数，应当用 common 里读参数的接口；直接引用参数中心的实现，就碰得到变更单和生效表的存取。 */
public class EngineUsesParams {
    com.sdp.testsupport.fixture.bad.params.Plain params;
}
