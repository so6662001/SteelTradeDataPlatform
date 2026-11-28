package com.sdp.testsupport.fixture.good.masterdata.persistence.biz;

import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;

public class GoodBizDao {
    DataSource dataSource;
    JdbcTemplate jdbcTemplate;
}
