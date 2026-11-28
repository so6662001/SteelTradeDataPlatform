package com.sdp.app.processor;

import com.sdp.common.app.SdpApp;
import com.sdp.testsupport.web.AbstractAppBoundaryTest;

class ProcessorBoundaryTest extends AbstractAppBoundaryTest {

    ProcessorBoundaryTest() {
        super(SdpApp.PROCESSOR, ProcessorApplication.class);
    }
}
