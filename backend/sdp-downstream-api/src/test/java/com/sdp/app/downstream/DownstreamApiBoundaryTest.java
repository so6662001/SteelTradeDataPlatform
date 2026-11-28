package com.sdp.app.downstream;

import com.sdp.common.app.SdpApp;
import com.sdp.testsupport.web.AbstractAppBoundaryTest;

class DownstreamApiBoundaryTest extends AbstractAppBoundaryTest {

    DownstreamApiBoundaryTest() {
        super(SdpApp.DOWNSTREAM_API, DownstreamApiApplication.class);
    }
}
