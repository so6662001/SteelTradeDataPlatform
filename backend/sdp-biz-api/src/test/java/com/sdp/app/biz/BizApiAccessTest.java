package com.sdp.app.biz;

import com.sdp.common.app.SdpApp;
import com.sdp.testsupport.web.AbstractPageAppAccessTest;

class BizApiAccessTest extends AbstractPageAppAccessTest {

    BizApiAccessTest() {
        super(SdpApp.BIZ_API, BizApiApplication.class);
    }
}
