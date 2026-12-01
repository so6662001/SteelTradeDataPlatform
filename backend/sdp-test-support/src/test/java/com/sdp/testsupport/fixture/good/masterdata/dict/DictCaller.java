package com.sdp.testsupport.fixture.good.masterdata.dict;

/** 谁在查字典。带一个嵌套的类型：嵌套类算它最外层的那个类。 */
public class DictCaller {

    public enum Env {
        PROD,
        SANDBOX
    }

    public Env env = Env.PROD;
}
