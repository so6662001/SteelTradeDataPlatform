package com.sdp.enterprise.qualification.persistence.biz;

import com.sdp.enterprise.qualification.ApplicationBrand;
import com.sdp.enterprise.qualification.ApplicationCategory;
import com.sdp.enterprise.qualification.ApplicationMaterial;
import com.sdp.enterprise.qualification.ApplicationStatus;
import com.sdp.enterprise.qualification.ApplicationType;
import com.sdp.enterprise.qualification.BrandProofType;
import com.sdp.enterprise.qualification.CategoryDecision;
import com.sdp.enterprise.qualification.MaterialVerdict;
import com.sdp.enterprise.qualification.QualificationApplication;
import com.sdp.enterprise.qualification.QualificationMaterial;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 资格申请和它申报的内容（资格大类、自有品牌、证明材料）的读写。
 *
 * <p>单份申请按主键点查、点写；申报的内容按（申请，提交序号）读；列表两种取法各走一个索引的范围扫描
 * （键集分页，不用 OFFSET）：按状态取走 idx_qa_status_submitted，不分状态取走主键。
 * 申请的状态只通过 {@link #update} 带条件地改。
 */
public final class JdbcQualificationApplicationStore {

    public static final String DEFAULT_APPLICATION = "qualification_application";
    public static final String DEFAULT_DECLARED = "qualification_application_category";
    public static final String DEFAULT_BRAND = "qualification_application_brand";
    public static final String DEFAULT_MATERIAL = "qualification_material";
    public static final String DEFAULT_USAGE = "qualification_application_material";

    /** 一次按申请取申报内容最多取多少份，调用方要多取就分批。 */
    public static final int MAX_IDS = 200;

    static final String COLUMNS = "application_id, application_no, qualification_id, enterprise_id, "
            + "enterprise_name, type, status, status_version, has_steel, has_non_steel, submit_seq, submitted_by, "
            + "submitted_by_name, first_submitted_at, submitted_at, affiliates, first_reviewer_id, "
            + "first_reviewer_name, first_reviewed_at, second_reviewer_id, second_reviewer_name, "
            + "second_reviewed_at, review_note, review_checks, registered_affiliates, granted_valid_to, decided_at";

    static final String BRAND_COLUMNS = "brand_id, application_id, submit_seq, enterprise_id, brand_name, name_key, "
            + "category_codes, proof_type, aliases, link_decision, registered";

    static final String MATERIAL_COLUMNS = "material_id, enterprise_id, file_name, content_type, size_bytes, "
            + "sha256, object_key, uploaded_by, uploaded_by_name, created_at";

    static final RowMapper<QualificationApplication> MAPPER = (rs, rowNum) -> new QualificationApplication(
            rs.getLong("application_id"), rs.getString("application_no"), rs.getLong("qualification_id"),
            rs.getLong("enterprise_id"), rs.getString("enterprise_name"),
            ApplicationType.valueOf(rs.getString("type")), ApplicationStatus.valueOf(rs.getString("status")),
            rs.getLong("status_version"), rs.getInt("has_steel") == 1, rs.getInt("has_non_steel") == 1,
            rs.getInt("submit_seq"), rs.getLong("submitted_by"), rs.getString("submitted_by_name"),
            rs.getObject("first_submitted_at", LocalDateTime.class),
            rs.getObject("submitted_at", LocalDateTime.class),
            QualificationColumns.lines(rs.getString("affiliates")), rs.getObject("first_reviewer_id", Long.class),
            rs.getString("first_reviewer_name"), rs.getObject("first_reviewed_at", LocalDateTime.class),
            rs.getObject("second_reviewer_id", Long.class), rs.getString("second_reviewer_name"),
            rs.getObject("second_reviewed_at", LocalDateTime.class), rs.getString("review_note"),
            QualificationColumns.checks(rs.getString("review_checks")),
            QualificationColumns.lines(rs.getString("registered_affiliates")),
            rs.getObject("granted_valid_to", LocalDate.class), rs.getObject("decided_at", LocalDateTime.class));

    static final RowMapper<ApplicationBrand> BRAND_MAPPER = (rs, rowNum) -> new ApplicationBrand(
            rs.getLong("brand_id"), rs.getLong("enterprise_id"), rs.getString("brand_name"),
            QualificationColumns.codes(rs.getString("category_codes")),
            BrandProofType.valueOf(rs.getString("proof_type")), QualificationColumns.lines(rs.getString("aliases")),
            rs.getObject("link_decision") == null ? null : rs.getInt("link_decision") == 1,
            rs.getInt("registered") == 1);

    static final RowMapper<QualificationMaterial> MATERIAL_MAPPER = (rs, rowNum) -> new QualificationMaterial(
            rs.getLong("material_id"), rs.getLong("enterprise_id"), rs.getString("file_name"),
            rs.getString("content_type"), rs.getLong("size_bytes"), rs.getString("sha256"),
            rs.getString("object_key"), rs.getLong("uploaded_by"), rs.getString("uploaded_by_name"),
            rs.getObject("created_at", LocalDateTime.class));

    private static final RowMapper<ApplicationCategory> DECLARED_MAPPER = (rs, rowNum) -> new ApplicationCategory(
            rs.getString("category_code"), rs.getInt("steel") == 1,
            QualificationColumns.ids(rs.getString("declared_product_ids")),
            rs.getString("decision") == null ? null : CategoryDecision.valueOf(rs.getString("decision")),
            QualificationColumns.ids(rs.getString("verified_product_ids")));

    private final JdbcTemplate jdbc;
    private final String application;
    private final String declared;
    private final String brand;
    private final String material;
    private final String usage;

    public JdbcQualificationApplicationStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, QualificationTables.DEFAULT);
    }

    public JdbcQualificationApplicationStore(JdbcTemplate bizJdbcTemplate, QualificationTables tables) {
        this.jdbc = bizJdbcTemplate;
        this.application = tables.application();
        this.declared = tables.declared();
        this.brand = tables.brand();
        this.material = tables.material();
        this.usage = tables.usage();
    }

    public Optional<QualificationApplication> find(long applicationId) {
        return jdbc.query(findSql(), MAPPER, applicationId).stream().findFirst();
    }

    /** 这些申请（一次最多 {@link #MAX_IDS} 份），按申请标识归好。 */
    public Map<Long, QualificationApplication> findAll(Collection<Long> applicationIds) {
        Map<Long, QualificationApplication> found = new HashMap<>();
        if (applicationIds.isEmpty()) {
            return found;
        }
        if (applicationIds.size() > MAX_IDS) {
            throw new IllegalArgumentException("一次最多取 " + MAX_IDS + " 份申请");
        }
        jdbc.query(findAllSql(applicationIds.size()), MAPPER, applicationIds.toArray())
                .forEach(row -> found.put(row.applicationId(), row));
        return found;
    }

    public void insert(QualificationApplication row, LocalDateTime now) {
        jdbc.update("INSERT INTO " + application + " (" + COLUMNS + ", created_at, updated_at) VALUES "
                + "(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                row.applicationId(), row.applicationNo(), row.qualificationId(), row.enterpriseId(),
                row.enterpriseName(), row.type().name(), row.status().name(), row.statusVersion(),
                row.hasSteel() ? 1 : 0, row.hasNonSteel() ? 1 : 0, row.submitSeq(), row.submittedBy(),
                row.submittedByName(), row.firstSubmittedAt(), row.submittedAt(),
                QualificationColumns.lines(row.affiliates()), row.firstReviewerId(), row.firstReviewerName(),
                row.firstReviewedAt(), row.secondReviewerId(), row.secondReviewerName(), row.secondReviewedAt(),
                row.reviewNote(), QualificationColumns.checks(row.reviewChecks()),
                QualificationColumns.lines(row.registeredAffiliates()), row.grantedValidTo(), row.decidedAt(), now,
                now);
    }

    /**
     * 把申请改成 next 的样子：库里还是 expected 那个状态和版本号才改，版本号加 1。
     * 重新提交、初审、复核都走这里；next 里的版本号不用，以库里的加 1 为准。
     *
     * @return 改到了没有
     */
    public boolean update(QualificationApplication expected, QualificationApplication next, LocalDateTime now) {
        return jdbc.update("UPDATE " + application + " SET enterprise_name = ?, status = ?, "
                + "status_version = status_version + 1, has_steel = ?, has_non_steel = ?, submit_seq = ?, "
                + "submitted_by = ?, submitted_by_name = ?, submitted_at = ?, affiliates = ?, first_reviewer_id = ?, "
                + "first_reviewer_name = ?, first_reviewed_at = ?, second_reviewer_id = ?, second_reviewer_name = ?, "
                + "second_reviewed_at = ?, review_note = ?, review_checks = ?, registered_affiliates = ?, "
                + "granted_valid_to = ?, decided_at = ?, updated_at = ? "
                + "WHERE application_id = ? AND status = ? AND status_version = ?",
                next.enterpriseName(), next.status().name(), next.hasSteel() ? 1 : 0, next.hasNonSteel() ? 1 : 0,
                next.submitSeq(), next.submittedBy(), next.submittedByName(), next.submittedAt(),
                QualificationColumns.lines(next.affiliates()), next.firstReviewerId(), next.firstReviewerName(),
                next.firstReviewedAt(), next.secondReviewerId(), next.secondReviewerName(),
                next.secondReviewedAt(), next.reviewNote(), QualificationColumns.checks(next.reviewChecks()),
                QualificationColumns.lines(next.registeredAffiliates()), next.grantedValidTo(), next.decidedAt(),
                now, expected.applicationId(), expected.status().name(), expected.statusVersion()) == 1;
    }

    /**
     * 某个状态的申请，按（最近提交时间，申请标识）从新到旧，最多 limit 份。
     *
     * @param beforeSubmittedAt 从哪里接着取（上一批最后一份的提交时间）；第一批传 null
     * @param beforeId          上一批最后一份的申请标识；第一批不用
     */
    public List<QualificationApplication> pageByStatus(ApplicationStatus status, Filter filter,
            LocalDateTime beforeSubmittedAt, long beforeId, int limit) {
        List<Object> args = new ArrayList<>();
        args.add(status.name());
        if (beforeSubmittedAt != null) {
            args.add(beforeSubmittedAt);
            args.add(beforeId);
        }
        filter.addArgs(args);
        args.add(limit);
        return jdbc.query(statusPageSql(beforeSubmittedAt == null, filter), MAPPER, args.toArray());
    }

    /** 不分状态的申请，按申请标识从大到小，最多 limit 份。第一批 beforeId 传 Long.MAX_VALUE。 */
    public List<QualificationApplication> pageAll(Filter filter, long beforeId, int limit) {
        List<Object> args = new ArrayList<>();
        args.add(beforeId);
        filter.addArgs(args);
        args.add(limit);
        return jdbc.query(allPageSql(filter), MAPPER, args.toArray());
    }

    /** 还没有结论的申请按状态和类型各有多少份、最早的一份是什么时候提交的。 */
    public List<OpenCount> countOpen() {
        return jdbc.query(countOpenSql(), (rs, rowNum) -> new OpenCount(
                ApplicationStatus.valueOf(rs.getString("status")), ApplicationType.valueOf(rs.getString("type")),
                rs.getLong("cnt"),
                rs.getObject("earliest", LocalDateTime.class)));
    }

    /** 这个状态、since 以后提交的申请，新的在前，最多 limit 份。统计用。 */
    public List<QualificationApplication> submittedSince(ApplicationStatus status, LocalDateTime since, int limit) {
        return jdbc.query(submittedSinceSql(), MAPPER, status.name(), since, limit);
    }

    /** 写入一次提交申报的资格大类。企业只增不改：每次提交一组新的行。 */
    public void insertCategories(long applicationId, int submitSeq, List<ApplicationCategory> categories,
            LocalDateTime now) {
        List<Object[]> rows = new ArrayList<>();
        for (ApplicationCategory row : categories) {
            rows.add(new Object[] {applicationId, submitSeq, row.categoryCode(), row.steel() ? 1 : 0,
                    QualificationColumns.ids(row.declaredProductIds()),
                    row.decision() == null ? null : row.decision().name(),
                    row.decision() == null ? null : QualificationColumns.ids(row.verifiedProductIds()), now, now});
        }
        jdbc.batchUpdate("INSERT INTO " + declared + " (application_id, submit_seq, category_code, steel, "
                + "declared_product_ids, decision, verified_product_ids, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", rows);
    }

    /** 一份申请某一次提交申报的资格大类，按编码。 */
    public List<ApplicationCategory> categories(long applicationId, int submitSeq) {
        return jdbc.query(categoriesSql(), DECLARED_MAPPER, applicationId, submitSeq);
    }

    /** 这些申请各自最近一次提交申报的资格大类，按申请标识归好。一次最多 {@link #MAX_IDS} 份。 */
    public Map<Long, List<ApplicationCategory>> latestCategories(Collection<QualificationApplication> applications) {
        Map<Long, List<ApplicationCategory>> found = new HashMap<>();
        if (applications.isEmpty()) {
            return found;
        }
        jdbc.query(latestCategoriesSql(applications.size()), rs -> {
            found.computeIfAbsent(rs.getLong("application_id"), id -> new ArrayList<>())
                    .add(DECLARED_MAPPER.mapRow(rs, 0));
        }, latestArgs(applications));
        return found;
    }

    /** 记下初审对一个申报的大类的结论。 */
    public void concludeCategory(long applicationId, int submitSeq, String categoryCode, CategoryDecision decision,
            List<Long> verifiedProductIds, LocalDateTime now) {
        jdbc.update("UPDATE " + declared + " SET decision = ?, verified_product_ids = ?, updated_at = ? "
                + "WHERE application_id = ? AND submit_seq = ? AND category_code = ?",
                decision.name(), QualificationColumns.ids(verifiedProductIds), now, applicationId, submitSeq,
                categoryCode);
    }

    /** 写入一次提交申报的自有品牌。brandId 由调用方给好。 */
    public void insertBrands(long applicationId, int submitSeq, List<ApplicationBrand> brands, LocalDateTime now) {
        List<Object[]> rows = new ArrayList<>();
        for (ApplicationBrand row : brands) {
            rows.add(new Object[] {row.brandId(), applicationId, submitSeq, row.enterpriseId(), row.brandName(),
                    row.nameKey(), QualificationColumns.codes(row.categoryCodes()), row.proofType().name(),
                    QualificationColumns.lines(row.aliases()),
                    row.linkDecision() == null ? null : (row.linkDecision() ? 1 : 0), row.registered() ? 1 : 0, now,
                    now});
        }
        jdbc.batchUpdate("INSERT INTO " + brand + " (" + BRAND_COLUMNS + ", created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", rows);
    }

    /** 一份申请某一次提交申报的自有品牌，按填写的顺序。 */
    public List<ApplicationBrand> brands(long applicationId, int submitSeq) {
        return jdbc.query(brandsSql(), BRAND_MAPPER, applicationId, submitSeq);
    }

    /** 这些申请各自最近一次提交申报的自有品牌，按申请标识归好。一次最多 {@link #MAX_IDS} 份。 */
    public Map<Long, List<ApplicationBrand>> latestBrands(Collection<QualificationApplication> applications) {
        Map<Long, List<ApplicationBrand>> found = new HashMap<>();
        if (applications.isEmpty()) {
            return found;
        }
        jdbc.query(latestBrandsSql(applications.size()), rs -> {
            found.computeIfAbsent(rs.getLong("application_id"), id -> new ArrayList<>())
                    .add(BRAND_MAPPER.mapRow(rs, 0));
        }, latestArgs(applications));
        return found;
    }

    /** 记下初审对一个申报的品牌的决定。只改这份申请这一次提交里的品牌。 */
    public void decideBrand(long applicationId, int submitSeq, long brandId, boolean link, LocalDateTime now) {
        jdbc.update("UPDATE " + brand + " SET link_decision = ?, updated_at = ? "
                + "WHERE brand_id = ? AND application_id = ? AND submit_seq = ?",
                link ? 1 : 0, now, brandId, applicationId, submitSeq);
    }

    /** 一家厂家现在登记的品牌。 */
    public List<ApplicationBrand> registeredBrandsOf(long enterpriseId) {
        return jdbc.query(registeredBrandsSql(), BRAND_MAPPER, enterpriseId);
    }

    /** 这些归一后的品牌名里，已经登记在别的厂家名下的那些行。 */
    public List<ApplicationBrand> registeredElsewhere(Collection<String> nameKeys, long enterpriseId) {
        if (nameKeys.isEmpty()) {
            return List.of();
        }
        List<Object> args = new ArrayList<>(nameKeys);
        args.add(enterpriseId);
        return jdbc.query(registeredElsewhereSql(nameKeys.size()), BRAND_MAPPER, args.toArray());
    }

    /** 这些归一后的品牌名（一次最多 {@link #MAX_IDS} 个）现在登记着的行，不分是哪家厂家的。 */
    public List<ApplicationBrand> registeredWithKeys(Collection<String> nameKeys) {
        if (nameKeys.isEmpty()) {
            return List.of();
        }
        if (nameKeys.size() > MAX_IDS) {
            throw new IllegalArgumentException("一次最多查 " + MAX_IDS + " 个品牌名");
        }
        return jdbc.query(registeredWithKeysSql(nameKeys.size()), BRAND_MAPPER, nameKeys.toArray());
    }

    /** 取消一家厂家现在登记的全部品牌（资格重新生效、被撤销时）。 */
    public void unregisterBrands(long enterpriseId, LocalDateTime now) {
        jdbc.update("UPDATE " + brand + " SET registered = 0, updated_at = ? WHERE enterprise_id = ? "
                + "AND registered = 1", now, enterpriseId);
    }

    /** 把一份申请某一次提交里初审决定关联的品牌标成“已登记”。 */
    public void registerBrands(long applicationId, int submitSeq, LocalDateTime now) {
        jdbc.update("UPDATE " + brand + " SET registered = 1, updated_at = ? WHERE application_id = ? "
                + "AND submit_seq = ? AND link_decision = 1", now, applicationId, submitSeq);
    }

    public void insertMaterial(QualificationMaterial row) {
        jdbc.update("INSERT INTO " + material + " (" + MATERIAL_COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                row.materialId(), row.enterpriseId(), row.fileName(), row.contentType(), row.sizeBytes(),
                row.sha256(), row.objectKey(), row.uploadedBy(), row.uploadedByName(), row.uploadedAt());
    }

    /** 这些材料的元信息（一次最多 {@link #MAX_IDS} 份），按材料标识归好。 */
    public Map<Long, QualificationMaterial> materials(Collection<Long> materialIds) {
        Map<Long, QualificationMaterial> found = new HashMap<>();
        if (materialIds.isEmpty()) {
            return found;
        }
        if (materialIds.size() > MAX_IDS) {
            throw new IllegalArgumentException("一次最多取 " + MAX_IDS + " 份材料");
        }
        jdbc.query(materialsSql(materialIds.size()), MATERIAL_MAPPER, materialIds.toArray())
                .forEach(row -> found.put(row.materialId(), row));
        return found;
    }

    /** 写入一次提交用到的证明材料。 */
    public void insertUsages(long applicationId, int submitSeq, List<ApplicationMaterial> usages,
            LocalDateTime now) {
        List<Object[]> rows = new ArrayList<>();
        for (ApplicationMaterial row : usages) {
            rows.add(new Object[] {applicationId, submitSeq, row.materialId(), row.itemId(), row.categoryCode(),
                    row.verdict() == null ? null : row.verdict().name(), now, now});
        }
        jdbc.batchUpdate("INSERT INTO " + usage + " (application_id, submit_seq, material_id, item_id, "
                + "category_code, verdict, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)", rows);
    }

    /** 一份申请某一次提交用到的证明材料，连同文件的元信息，按清单项、大类、材料标识。 */
    public List<ApplicationMaterial> usages(long applicationId, int submitSeq) {
        List<Object[]> rows = jdbc.query(usagesSql(), (rs, rowNum) -> new Object[] {rs.getLong("material_id"),
                rs.getLong("item_id"), rs.getString("category_code"), rs.getString("verdict")},
                applicationId, submitSeq);
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, QualificationMaterial> files = new HashMap<>();
        List<Long> ids = rows.stream().map(row -> (Long) row[0]).toList();
        for (int from = 0; from < ids.size(); from += MAX_IDS) {
            files.putAll(materials(ids.subList(from, Math.min(ids.size(), from + MAX_IDS))));
        }
        List<ApplicationMaterial> usages = new ArrayList<>();
        for (Object[] row : rows) {
            QualificationMaterial file = files.get((Long) row[0]);
            if (file != null) {
                usages.add(new ApplicationMaterial(file, (Long) row[1], (String) row[2],
                        row[3] == null ? null : MaterialVerdict.valueOf((String) row[3])));
            }
        }
        return usages;
    }

    /** 记下初审核对一份材料的结论。 */
    public void judgeMaterial(long applicationId, int submitSeq, long materialId, MaterialVerdict verdict,
            LocalDateTime now) {
        jdbc.update("UPDATE " + usage + " SET verdict = ?, updated_at = ? "
                + "WHERE application_id = ? AND submit_seq = ? AND material_id = ?",
                verdict.name(), now, applicationId, submitSeq, materialId);
    }

    String findSql() {
        return "SELECT " + COLUMNS + " FROM " + application + " WHERE application_id = ?";
    }

    /**
     * 指定走（状态，提交时间，申请标识）索引：索引的顺序就是要的顺序，读到 limit 行就停。
     * 不指定时，某个状态的申请占的比例一高，优化器会改成扫全表再排序。
     */
    String statusPageSql(boolean first, Filter filter) {
        return "SELECT " + statusIndexHint() + COLUMNS + " FROM " + application + " WHERE status = ?"
                + (first ? "" : " AND (submitted_at, application_id) < (?, ?)") + filter.sql()
                + " ORDER BY submitted_at DESC, application_id DESC LIMIT ?";
    }

    /** 写上大于 0：只有“小于”一个条件、给的又是最大值时，优化器把它当成全表扫描。 */
    String allPageSql(Filter filter) {
        return "SELECT " + COLUMNS + " FROM " + application + " WHERE application_id > 0 AND application_id < ?"
                + filter.sql() + " ORDER BY application_id DESC LIMIT ?";
    }

    String countOpenSql() {
        return "SELECT " + statusIndexHint() + "status, type, COUNT(*) AS cnt, MIN(submitted_at) AS earliest FROM "
                + application + " WHERE status IN ('PENDING_FIRST', 'SUPPLEMENT', 'PENDING_SECOND')"
                + " GROUP BY status, type";
    }

    String submittedSinceSql() {
        return "SELECT " + statusIndexHint() + COLUMNS + " FROM " + application
                + " WHERE status = ? AND submitted_at >= ? ORDER BY submitted_at DESC, application_id DESC LIMIT ?";
    }

    private String statusIndexHint() {
        return "/*+ USE_INDEX(" + application + ", idx_qa_status_submitted) */ ";
    }

    String categoriesSql() {
        return "SELECT application_id, category_code, steel, declared_product_ids, decision, verified_product_ids "
                + "FROM " + declared + " WHERE application_id = ? AND submit_seq = ? ORDER BY category_code";
    }

    String latestCategoriesSql(int count) {
        return "SELECT application_id, category_code, steel, declared_product_ids, decision, verified_product_ids "
                + "FROM " + declared + " WHERE (application_id, submit_seq) IN (" + pairs(count) + ")"
                + " ORDER BY application_id, category_code";
    }

    String brandsSql() {
        return "SELECT /*+ USE_INDEX(" + brand + ", idx_qab_application) */ " + BRAND_COLUMNS + " FROM " + brand
                + " WHERE application_id = ? AND submit_seq = ? ORDER BY brand_id";
    }

    String latestBrandsSql(int count) {
        return "SELECT /*+ USE_INDEX(" + brand + ", idx_qab_application) */ " + BRAND_COLUMNS + " FROM " + brand
                + " WHERE (application_id, submit_seq) IN (" + pairs(count) + ") ORDER BY application_id, brand_id";
    }

    String registeredBrandsSql() {
        return "SELECT /*+ USE_INDEX(" + brand + ", idx_qab_enterprise) */ " + BRAND_COLUMNS + " FROM " + brand
                + " WHERE enterprise_id = ? AND registered = 1 ORDER BY brand_id";
    }

    String registeredElsewhereSql(int count) {
        return "SELECT /*+ USE_INDEX(" + brand + ", idx_qab_name) */ " + BRAND_COLUMNS + " FROM " + brand
                + " WHERE name_key IN (" + QualificationColumns.marks(count) + ") AND registered = 1"
                + " AND enterprise_id <> ?";
    }

    String registeredWithKeysSql(int count) {
        return "SELECT /*+ USE_INDEX(" + brand + ", idx_qab_name) */ " + BRAND_COLUMNS + " FROM " + brand
                + " WHERE name_key IN (" + QualificationColumns.marks(count) + ") AND registered = 1";
    }

    String findAllSql(int count) {
        return "SELECT " + COLUMNS + " FROM " + application + " WHERE application_id IN ("
                + QualificationColumns.marks(count) + ")";
    }

    String materialsSql(int count) {
        return "SELECT " + MATERIAL_COLUMNS + " FROM " + material + " WHERE material_id IN ("
                + QualificationColumns.marks(count) + ")";
    }

    String usagesSql() {
        return "SELECT material_id, item_id, category_code, verdict FROM " + usage
                + " WHERE application_id = ? AND submit_seq = ? ORDER BY item_id, category_code, material_id";
    }

    private static String pairs(int count) {
        return "(?, ?), ".repeat(count - 1) + "(?, ?)";
    }

    private static Object[] latestArgs(Collection<QualificationApplication> applications) {
        if (applications.size() > MAX_IDS) {
            throw new IllegalArgumentException("一次最多取 " + MAX_IDS + " 份申请的申报内容");
        }
        List<Object> args = new ArrayList<>();
        for (QualificationApplication row : applications) {
            args.add(row.applicationId());
            args.add(row.submitSeq());
        }
        return args.toArray();
    }

    /**
     * 列表在状态以外的筛选条件，都是索引范围里再过滤。
     *
     * @param type    只看这种类型；不限传 null
     * @param steel   true 只看申报了钢材的，false 只看申报了非钢材的；不限传 null
     * @param keyword 企业名称里含这几个字；不限传 null
     */
    public record Filter(ApplicationType type, Boolean steel, String keyword) {

        public static final Filter NONE = new Filter(null, null, null);

        String sql() {
            StringBuilder sql = new StringBuilder();
            if (type != null) {
                sql.append(" AND type = ?");
            }
            if (steel != null) {
                sql.append(steel ? " AND has_steel = 1" : " AND has_non_steel = 1");
            }
            if (keyword != null) {
                sql.append(" AND enterprise_name LIKE ?");
            }
            return sql.toString();
        }

        void addArgs(List<Object> args) {
            if (type != null) {
                args.add(type.name());
            }
            if (keyword != null) {
                args.add("%" + keyword.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
            }
        }
    }

    /** 某个还没有结论的状态、某种类型有多少份申请、最早的一份是什么时候提交的。 */
    public record OpenCount(ApplicationStatus status, ApplicationType type, long count, LocalDateTime earliest) {
    }
}
