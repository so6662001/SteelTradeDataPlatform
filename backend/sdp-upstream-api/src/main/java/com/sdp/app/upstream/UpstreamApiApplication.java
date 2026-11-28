package com.sdp.app.upstream;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 上游厂家端的接口：聚合引擎、上游查询、导出。能用事实库（只读）、数据池结果库（只读）、业务库、审计库；碰不到明细库。
 */
@SpringBootApplication
public class UpstreamApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(UpstreamApiApplication.class, args);
    }
}
