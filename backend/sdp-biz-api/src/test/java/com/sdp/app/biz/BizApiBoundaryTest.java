package com.sdp.app.biz;

import com.sdp.common.app.SdpApp;
import com.sdp.testsupport.web.AbstractAppBoundaryTest;

class BizApiBoundaryTest extends AbstractAppBoundaryTest {

    BizApiBoundaryTest() {
        super(SdpApp.BIZ_API, BizApiApplication.class);
    }
}
