package com.sdp.enterprise.listing.persistence.biz;

import com.sdp.enterprise.listing.CurrentScaleBands;
import com.sdp.enterprise.listing.NonSteelScaleBands;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 规模档现行分界值的副本的存取：业务后台写，下游业务服务只读。一种规模档一行。
 */
public class JdbcScaleBandStore {

    public static final String DEFAULT_BAND = "listing_scale_band";

    /** 规模档（非钢材）那一行的键。 */
    public static final String NON_STEEL = "NON_STEEL";

    private final JdbcTemplate jdbc;
    private final String band;

    public JdbcScaleBandStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, ListingTables.DEFAULT);
    }

    public JdbcScaleBandStore(JdbcTemplate bizJdbcTemplate, ListingTables tables) {
        this.jdbc = bizJdbcTemplate;
        this.band = tables.scaleBand();
    }

    /** 副本里规模档（非钢材）的分界值；还没有抄过时为空。 */
    public Optional<CurrentScaleBands> findNonSteel() {
        return jdbc.query("SELECT boundaries, version_no, effective_from FROM " + band + " WHERE band_key = ?",
                (rs, rowNum) -> new CurrentScaleBands(
                        new NonSteelScaleBands(Arrays.stream(rs.getString("boundaries").split(","))
                                .map(Integer::valueOf).toList()),
                        rs.getInt("version_no"), rs.getObject("effective_from", LocalDateTime.class)),
                NON_STEEL).stream().findFirst();
    }

    /** 把现行的分界值抄进副本（有就覆盖）。 */
    public void saveNonSteel(CurrentScaleBands current, LocalDateTime now) {
        jdbc.update("INSERT INTO " + band + " (band_key, boundaries, version_no, effective_from, updated_at)"
                + " VALUES (?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE boundaries = VALUES(boundaries),"
                + " version_no = VALUES(version_no), effective_from = VALUES(effective_from),"
                + " updated_at = VALUES(updated_at)", NON_STEEL, current.bands().joined(), current.versionNo(),
                current.effectiveFrom(), now);
    }
}
