package com.sdp.engine.persistence.fact;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;

/**
 * 分析库连不连得上。算进总的健康状态，不算进就绪检查。对外只有“正常”或“不正常”，不带细节。
 */
public class FactHealthIndicator implements HealthIndicator {

    private final FactDatabase factDatabase;

    public FactHealthIndicator(FactDatabase factDatabase) {
        this.factDatabase = factDatabase;
    }

    @Override
    public Health health() {
        return factDatabase.isReachable() ? Health.up().build() : Health.down().build();
    }
}
