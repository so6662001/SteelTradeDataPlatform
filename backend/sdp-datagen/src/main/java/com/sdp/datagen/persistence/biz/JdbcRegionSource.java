package com.sdp.datagen.persistence.biz;

import com.sdp.datagen.core.ReferenceData;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 从业务库读造数要引用的基础数据：行政区划字典里启用的地级行政区。只读。
 */
public final class JdbcRegionSource implements ReferenceData {

    public static final String DEFAULT_REGION = "md_region";

    private static final int LEVEL_PROVINCE = 1;
    private static final int LEVEL_CITY = 2;

    private final JdbcTemplate jdbc;
    private final String region;

    public JdbcRegionSource(JdbcTemplate bizJdbcTemplate, BizGenTables tables) {
        this.jdbc = bizJdbcTemplate;
        this.region = tables.region();
    }

    @Override
    public List<City> enabledCities() {
        Map<String, String> provinceNames = new HashMap<>();
        List<String[]> cities = new ArrayList<>();
        // 省级 34 个、地级三百多个，一次读完
        jdbc.query("SELECT region_code, name, level, parent_code FROM " + region
                + " WHERE level IN (?, ?) AND status = 'ENABLED' ORDER BY region_code", rs -> {
                    if (rs.getInt("level") == LEVEL_PROVINCE) {
                        provinceNames.put(rs.getString("region_code"), rs.getString("name"));
                    } else {
                        cities.add(new String[] {rs.getString("region_code"), rs.getString("parent_code"),
                                rs.getString("name")});
                    }
                }, LEVEL_PROVINCE, LEVEL_CITY);
        List<City> result = new ArrayList<>();
        for (String[] city : cities) {
            String provinceName = provinceNames.get(city[1]);
            // 上级省份停用了的地级不要：仓库要挂在省、市都启用的地方
            if (provinceName != null) {
                result.add(new City(city[0], city[1], city[2], provinceName));
            }
        }
        return result;
    }
}
