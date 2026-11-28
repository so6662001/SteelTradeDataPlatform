package com.sdp.app.upstream;

import com.sdp.common.app.SdpApp;
import com.sdp.testsupport.web.AbstractAppBoundaryTest;

class UpstreamApiBoundaryTest extends AbstractAppBoundaryTest {

    UpstreamApiBoundaryTest() {
        super(SdpApp.UPSTREAM_API, UpstreamApiApplication.class);
    }
}
