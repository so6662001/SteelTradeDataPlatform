package com.sdp.params.persistence.biz;

import com.sdp.params.ParamChangeStore;
import com.sdp.params.ParamEffectiveStore;
import com.sdp.testsupport.env.SdpTestEnv;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 分品类披露粒度的应用级测试用：让参数中心的三个存取读写指定的临时表（表名必须是测试自建表的名字）。
 * 放在这个包里是因为存取类带表名的构造器只在包内可见（正式代码不能随便换表名）。
 */
public final class DisclosureApiItParamStores {

    private DisclosureApiItParamStores() {
    }

    public static ParamChangeStore changeStore(JdbcTemplate jdbc, String table) {
        return new JdbcParamChangeStore(jdbc, SdpTestEnv.requireItName(table));
    }

    public static ParamEffectiveStore effectiveStore(JdbcTemplate jdbc, String table) {
        return new JdbcParamEffectiveStore(jdbc, SdpTestEnv.requireItName(table));
    }
}
