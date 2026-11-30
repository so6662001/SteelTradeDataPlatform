package com.sdp.enterprise.admission.persistence.biz;

import com.sdp.enterprise.admission.AgreementSigning;
import com.sdp.enterprise.admission.AgreementType;
import com.sdp.enterprise.admission.AgreementVersion;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 协议版本和签署记录的读写。都是按主键前缀的点查或小范围扫描：一种协议的版本、一家企业的签署记录都只有几行。
 */
public final class JdbcAgreementStore {

    public static final String DEFAULT_VERSION = "agreement_version";
    public static final String DEFAULT_SIGNING = "agreement_signing";

    /** 一家企业的签署记录一次最多取多少条。一种协议一个版本一条，远到不了这个数。 */
    public static final int MAX_SIGNINGS = 200;

    private static final String SIGN_METHOD_ONLINE = "ONLINE_CONFIRM";

    private static final String VERSION_COLUMNS = "agreement_type, version, title, content_url, content_sha256, "
            + "effective_at";

    private static final RowMapper<AgreementVersion> VERSION_MAPPER = (rs, rowNum) -> new AgreementVersion(
            AgreementType.valueOf(rs.getString("agreement_type")), rs.getString("version"), rs.getString("title"),
            rs.getString("content_url"), rs.getString("content_sha256"),
            rs.getObject("effective_at", LocalDateTime.class));

    private static final String SIGNING_COLUMNS = "signing_id, enterprise_id, agreement_type, agreement_version, "
            + "signer_user_id, signer_name, signed_at";

    private static final RowMapper<AgreementSigning> SIGNING_MAPPER = (rs, rowNum) -> new AgreementSigning(
            rs.getLong("signing_id"), rs.getLong("enterprise_id"),
            AgreementType.valueOf(rs.getString("agreement_type")), rs.getString("agreement_version"),
            rs.getLong("signer_user_id"), rs.getString("signer_name"),
            rs.getObject("signed_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;
    private final String version;
    private final String signing;

    public JdbcAgreementStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, AdmissionTables.DEFAULT);
    }

    public JdbcAgreementStore(JdbcTemplate bizJdbcTemplate, AdmissionTables tables) {
        this.jdbc = bizJdbcTemplate;
        this.version = tables.agreementVersion();
        this.signing = tables.agreementSigning();
    }

    /** 现行版本：到 now 为止已经生效的版本里生效时间最晚的那个。一个生效的都没有是空。 */
    public Optional<AgreementVersion> currentVersion(AgreementType type, LocalDateTime now) {
        return jdbc.query(currentVersionSql(), VERSION_MAPPER, type.name(), now).stream().findFirst();
    }

    /** 登记一个协议版本。这个版本号已经有了，抛 DuplicateKeyException。 */
    public void insertVersion(AgreementVersion agreementVersion, LocalDateTime now) {
        jdbc.update("INSERT INTO " + version + " (" + VERSION_COLUMNS + ", created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                agreementVersion.agreementType().name(), agreementVersion.version(), agreementVersion.title(),
                agreementVersion.contentUrl(), agreementVersion.contentSha256(), agreementVersion.effectiveAt(), now);
    }

    /** 一家企业对一种协议某个版本的签署记录。 */
    public Optional<AgreementSigning> findSigning(long enterpriseId, AgreementType type, String agreementVersion) {
        return jdbc.query(findSigningSql(), SIGNING_MAPPER, enterpriseId, type.name(), agreementVersion).stream()
                .findFirst();
    }

    /** 一家企业的全部签署记录，新签的在前。 */
    public List<AgreementSigning> signingsOf(long enterpriseId) {
        return jdbc.query(signingsOfSql(), SIGNING_MAPPER, enterpriseId, MAX_SIGNINGS).stream()
                .sorted((a, b) -> b.signedAt().compareTo(a.signedAt())).toList();
    }

    /** 这些企业里，已经确认了这种协议这个版本的是哪几家。一次最多 {@link #MAX_SIGNINGS} 家。 */
    public Set<Long> confirmedAmong(Collection<Long> enterpriseIds, AgreementType type, String agreementVersion) {
        if (enterpriseIds.isEmpty()) {
            return Set.of();
        }
        if (enterpriseIds.size() > MAX_SIGNINGS) {
            throw new IllegalArgumentException("一次最多看 " + MAX_SIGNINGS + " 家企业的确认情况");
        }
        List<Object> args = new ArrayList<>(enterpriseIds);
        args.add(type.name());
        args.add(agreementVersion);
        return new HashSet<>(jdbc.queryForList(confirmedAmongSql(enterpriseIds.size()), Long.class, args.toArray()));
    }

    /** 记一条在线确认。这家企业已经确认过这个版本，抛 DuplicateKeyException。 */
    public void insertSigning(AgreementSigning agreementSigning) {
        jdbc.update("INSERT INTO " + signing + " (" + SIGNING_COLUMNS + ", sign_method) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                agreementSigning.signingId(), agreementSigning.enterpriseId(),
                agreementSigning.agreementType().name(), agreementSigning.agreementVersion(),
                agreementSigning.signerUserId(), agreementSigning.signerName(), agreementSigning.signedAt(),
                SIGN_METHOD_ONLINE);
    }

    String currentVersionSql() {
        return "SELECT " + VERSION_COLUMNS + " FROM " + version + " WHERE agreement_type = ? AND effective_at <= ?"
                + " ORDER BY effective_at DESC, version DESC LIMIT 1";
    }

    String findSigningSql() {
        return "SELECT " + SIGNING_COLUMNS + " FROM " + signing
                + " WHERE enterprise_id = ? AND agreement_type = ? AND agreement_version = ?";
    }

    String confirmedAmongSql(int count) {
        return "SELECT enterprise_id FROM " + signing + " WHERE enterprise_id IN (" + "?, ".repeat(count - 1) + "?)"
                + " AND agreement_type = ? AND agreement_version = ?";
    }

    String signingsOfSql() {
        return "SELECT " + SIGNING_COLUMNS + " FROM " + signing + " WHERE enterprise_id = ? LIMIT ?";
    }
}
