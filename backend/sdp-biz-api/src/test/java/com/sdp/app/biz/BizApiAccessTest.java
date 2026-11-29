package com.sdp.app.biz;

import com.sdp.common.app.SdpApp;
import com.sdp.testsupport.audit.InMemoryAuditConfig;
import com.sdp.testsupport.web.AbstractPageAppAccessTest;
import org.springframework.context.annotation.Import;

@Import(InMemoryAuditConfig.class)
class BizApiAccessTest extends AbstractPageAppAccessTest {

    BizApiAccessTest() {
        super(SdpApp.BIZ_API, BizApiApplication.class);
    }
}
