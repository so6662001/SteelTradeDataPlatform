package com.sdp.testsupport.fixture.bad.access.gateway;

/** 给网关的只读入口绕过只读的读取，直接用价格上传的数据访问类。 */
public class GatewayEntryUsesPriceDao {
    com.sdp.testsupport.fixture.bad.access.price.persistence.biz.PriceDao dao;
}
