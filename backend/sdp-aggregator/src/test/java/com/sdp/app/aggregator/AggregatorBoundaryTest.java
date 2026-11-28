package com.sdp.app.aggregator;

import com.sdp.common.app.SdpApp;
import com.sdp.testsupport.web.AbstractAppBoundaryTest;

class AggregatorBoundaryTest extends AbstractAppBoundaryTest {

    AggregatorBoundaryTest() {
        super(SdpApp.AGGREGATOR, AggregatorApplication.class);
    }
}
