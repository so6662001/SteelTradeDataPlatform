package com.sdp.app.aggregator;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 事实构建、汇总立方、每日聚合与发布、看板预计算、重算。能用明细库（只读）、事实库、数据池结果库、业务库（只读）、审计库。
 */
@SpringBootApplication
public class AggregatorApplication {

    public static void main(String[] args) {
        SpringApplication.run(AggregatorApplication.class, args);
    }
}
