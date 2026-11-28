package com.sdp.app.gateway;

import com.sdp.common.app.SdpApp;
import com.sdp.testsupport.web.AbstractAppBoundaryTest;

class GatewayBoundaryTest extends AbstractAppBoundaryTest {

    GatewayBoundaryTest() {
        super(SdpApp.GATEWAY, GatewayApplication.class);
    }
}
