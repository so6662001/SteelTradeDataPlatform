package com.sdp.testsupport.fixture.good.engine;

import com.sdp.testsupport.fixture.good.engine.persistence.fact.GoodFactStore;
import com.sdp.testsupport.fixture.good.engine.persistence.pool.GoodPoolDao;
import com.sdp.testsupport.fixture.good.masterdata.GoodMasterdata;
import com.sdp.testsupport.fixture.good.disclosure.GoodDisclosure;

public class GoodEngine {
    GoodFactStore store;
    GoodPoolDao poolDao;
    GoodMasterdata masterdata;
    boolean ok = GoodDisclosure.canDisclose(5, 5);
}
