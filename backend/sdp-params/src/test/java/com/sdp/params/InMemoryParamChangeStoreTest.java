package com.sdp.params;

/** 内存里的变更单存取守不守规矩。连真库的那一个见 JdbcParamChangeStoreIT，跑的是同一套。 */
class InMemoryParamChangeStoreTest extends ParamChangeStoreContract {

    @Override
    protected ParamChangeStore store() {
        return new InMemoryParamChangeStore();
    }
}
