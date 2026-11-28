package com.sdp.app.downstream;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 下游钢贸端的接口：自查、规则、上传设置、数据安全中心。能用明细库（只读）、业务库、审计库。
 */
@SpringBootApplication
public class DownstreamApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(DownstreamApiApplication.class, args);
    }
}
