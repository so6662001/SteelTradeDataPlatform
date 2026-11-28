package com.sdp.app.biz;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 主数据、企业与资格、交易、渠道带动、通知、运营后台。能用业务库、审计库；碰不到明细库、数据池结果库、事实库。
 */
@SpringBootApplication
public class BizApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(BizApiApplication.class, args);
    }
}
