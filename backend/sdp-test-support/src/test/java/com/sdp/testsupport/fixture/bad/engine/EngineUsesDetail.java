package com.sdp.testsupport.fixture.bad.engine;

import com.sdp.testsupport.fixture.bad.detail.Plain;

/** 引擎也给上游查询用，依赖了明细库的公共访问代码就等于把它带进了上游查询的类路径。 */
public class EngineUsesDetail {
    Plain detail;
}
