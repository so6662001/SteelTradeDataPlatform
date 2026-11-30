package com.sdp.testsupport.fixture.good.datagen;

import com.sdp.testsupport.fixture.good.common.GoodCommon;
import com.sdp.testsupport.fixture.good.datagen.persistence.biz.GoodDatagenStore;
import com.sdp.testsupport.fixture.good.enterprise.GoodEnterprise;
import com.sdp.testsupport.fixture.good.masterdata.GoodMasterdata;
import com.sdp.testsupport.fixture.good.ports.GoodPort;

public class GoodDatagen {
    GoodCommon common;
    GoodPort port;
    GoodMasterdata masterdata;
    GoodEnterprise enterprise;
    GoodDatagenStore store;
}
