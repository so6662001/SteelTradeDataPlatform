package com.sdp.masterdata.material.persistence.biz;

import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.paging.KeysetSpec;
import com.sdp.masterdata.material.MaterialGrade;
import com.sdp.masterdata.material.MaterialStatus;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 材质牌号的两张表（业务库的 md_material_grade、md_material_alias）。
 *
 * <p>牌号表一两千行，词表一两万行。按标识、按标准牌号、按归一以后的词、按牌号取词都走主键、唯一键或索引；
 * 列表按牌号标识翻页。两张表不在 SQL 里关联，在程序里拼。
 */
public class JdbcMaterialStore {

    private static final String GRADE_COLUMNS = "grade_id, grade_code, steel_family, standard, gb_grade, astm_grade, "
            + "jis_grade, en_grade, status, row_version";
    private static final String WORD_COLUMNS = "alias_id, grade_id, alias, alias_norm, kind";
    private static final String KIND_NAME = "NAME";
    private static final String KIND_ALIAS = "ALIAS";
    /** 一条语句里 IN 最多带多少个值。 */
    private static final int IN_CHUNK = 500;
    private static final KeysetSpec GRADE_ORDER = KeysetSpec.ascending("grade_id");

    private static final RowMapper<MaterialGrade> GRADE = (rs, rowNum) -> new MaterialGrade(rs.getLong("grade_id"),
            rs.getString("grade_code"), rs.getString("steel_family"), rs.getString("standard"),
            rs.getString("gb_grade"), rs.getString("astm_grade"), rs.getString("jis_grade"), rs.getString("en_grade"),
            MaterialStatus.valueOf(rs.getString("status")), rs.getInt("row_version"));

    private static final RowMapper<Word> WORD = (rs, rowNum) -> new Word(rs.getLong("alias_id"),
            rs.getLong("grade_id"), rs.getString("alias"), rs.getString("alias_norm"),
            KIND_NAME.equals(rs.getString("kind")));

    /*
     * 正式的表名。下面的表名字段（grade、alias）因为测试要换成临时表才做成了字段；
     * 大表 SQL 纪律的守卫检查按“DEFAULT_ 加字段名的大写”找到这里的常量，照正式的表名来看每一条语句。
     */
    static final String DEFAULT_GRADE = "md_material_grade";
    static final String DEFAULT_ALIAS = "md_material_alias";

    private final JdbcTemplate jdbc;
    private final String grade;
    private final String alias;

    /** 两张表的名字。可以换，只是为了测试时用临时表，不动正式的表。 */
    public record Names(String grade, String alias) {

        public static final Names DEFAULT = new Names(DEFAULT_GRADE, DEFAULT_ALIAS);

        public Names {
            Tables.checked(grade);
            Tables.checked(alias);
        }
    }

    /**
     * 词表的一行：一个牌号的标准写法或者一个别名。
     *
     * @param aliasId 行的标识
     * @param gradeId 指向的牌号
     * @param text    词的原样
     * @param norm    归一以后的词
     * @param name    是标准牌号自己（true）还是别名（false）
     */
    public record Word(long aliasId, long gradeId, String text, String norm, boolean name) {
    }

    public JdbcMaterialStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, Names.DEFAULT);
    }

    public JdbcMaterialStore(JdbcTemplate bizJdbcTemplate, Names names) {
        this.jdbc = bizJdbcTemplate;
        this.grade = names.grade();
        this.alias = names.alias();
    }

    // ---------------------------------------------------------------- 牌号

    public Optional<MaterialGrade> findGrade(long gradeId) {
        return jdbc.query(findGradeSql(), GRADE, gradeId).stream().findFirst();
    }

    /** 按标识取一批；不存在的不在结果里。 */
    public List<MaterialGrade> findGrades(Collection<Long> gradeIds) {
        List<Long> distinct = new ArrayList<>(new LinkedHashSet<>(gradeIds));
        List<MaterialGrade> found = new ArrayList<>();
        for (int from = 0; from < distinct.size(); from += IN_CHUNK) {
            List<Long> chunk = distinct.subList(from, Math.min(distinct.size(), from + IN_CHUNK));
            found.addAll(jdbc.query(findGradesSql(chunk.size()), GRADE, chunk.toArray()));
        }
        return found;
    }

    /** 按标准牌号的原样取一批（区分大小写）；不存在的不在结果里。按牌号标识排序。 */
    public List<MaterialGrade> findGradesByCodes(Collection<String> codes) {
        List<String> distinct = new ArrayList<>(new LinkedHashSet<>(codes));
        List<MaterialGrade> found = new ArrayList<>();
        for (int from = 0; from < distinct.size(); from += IN_CHUNK) {
            List<String> chunk = distinct.subList(from, Math.min(distinct.size(), from + IN_CHUNK));
            found.addAll(jdbc.query(findGradesByCodesSql(chunk.size()), GRADE, chunk.toArray()));
        }
        found.sort(Comparator.comparingLong(MaterialGrade::gradeId));
        return found;
    }

    /** 按牌号标识从小到大翻页。 */
    public KeysetPage<MaterialGrade> pageGrades(String cursor, int pageSize) {
        long after = cursor == null ? 0L : (Long) KeysetCursor.decode(cursor, Long.class).get(0);
        List<MaterialGrade> rows = jdbc.query(pageGradesSql(GRADE_ORDER.fetchSize(pageSize)), GRADE, after);
        return GRADE_ORDER.page(rows, pageSize, row -> List.of(row.gradeId()));
    }

    /** 新增一个牌号。标准牌号重复时由唯一键拦下。要在调用方的事务里。 */
    public void insertGrade(MaterialGrade row, long operatorId) {
        jdbc.update("INSERT INTO " + grade + " (grade_id, grade_code, steel_family, standard, gb_grade, astm_grade, "
                + "jis_grade, en_grade, status, row_version, created_by, created_at, updated_by, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, NOW(3), ?, NOW(3))", row.gradeId(), row.code(),
                row.steelFamily(), row.standard(), row.gbGrade(), row.astmGrade(), row.jisGrade(), row.enGrade(),
                row.status().name(), operatorId, operatorId);
    }

    /**
     * 改一个牌号能改的那几列（钢种、执行标准、各标准的对照牌号、状态）。标准牌号不改。
     * 带着读出来时的版本号改，被别人改过就改不到行。要在调用方的事务里。
     *
     * @return 改到了没有
     */
    public boolean updateGrade(MaterialGrade next, int expectedVersion, long operatorId) {
        return jdbc.update("UPDATE " + grade + " SET steel_family = ?, standard = ?, gb_grade = ?, astm_grade = ?, "
                + "jis_grade = ?, en_grade = ?, status = ?, row_version = row_version + 1, updated_by = ?, "
                + "updated_at = NOW(3) WHERE grade_id = ? AND row_version = ?", next.steelFamily(), next.standard(),
                next.gbGrade(), next.astmGrade(), next.jisGrade(), next.enGrade(), next.status().name(), operatorId,
                next.gradeId(), expectedVersion) == 1;
    }

    /**
     * 只把牌号的版本号加 1：别名变了而牌号这一行别的列没变时用，
     * 这样同时进行的两个变更里后到的那个会发现“被别人改过”。要在调用方的事务里。
     *
     * @return 改到了没有
     */
    public boolean touchGrade(long gradeId, int expectedVersion, long operatorId) {
        return jdbc.update("UPDATE " + grade + " SET row_version = row_version + 1, updated_by = ?, "
                + "updated_at = NOW(3) WHERE grade_id = ? AND row_version = ?", operatorId, gradeId,
                expectedVersion) == 1;
    }

    // ---------------------------------------------------------------- 词

    /** 按归一以后的词取；没有登记过的不在结果里。 */
    public List<Word> findWords(Collection<String> norms) {
        List<String> distinct = new ArrayList<>(new LinkedHashSet<>(norms));
        List<Word> found = new ArrayList<>();
        for (int from = 0; from < distinct.size(); from += IN_CHUNK) {
            List<String> chunk = distinct.subList(from, Math.min(distinct.size(), from + IN_CHUNK));
            found.addAll(jdbc.query(findWordsSql(chunk.size()), WORD, chunk.toArray()));
        }
        return found;
    }

    /** 一批牌号各自的词（标准牌号和别名），按行的标识从小到大，也就是登记的先后。 */
    public List<Word> wordsOf(Collection<Long> gradeIds) {
        List<Long> distinct = new ArrayList<>(new LinkedHashSet<>(gradeIds));
        List<Word> found = new ArrayList<>();
        for (int from = 0; from < distinct.size(); from += IN_CHUNK) {
            List<Long> chunk = distinct.subList(from, Math.min(distinct.size(), from + IN_CHUNK));
            found.addAll(jdbc.query(wordsOfSql(chunk.size()), WORD, chunk.toArray()));
        }
        found.sort(Comparator.comparingLong(Word::aliasId));
        return found;
    }

    /** 加一批词。归一以后和已有的词相同时由唯一键拦下。要在调用方的事务里。 */
    public void insertWords(List<Word> words, long operatorId) {
        jdbc.batchUpdate("INSERT INTO " + alias + " (alias_id, grade_id, alias, alias_norm, kind, created_by, "
                + "created_at) VALUES (?, ?, ?, ?, ?, ?, NOW(3))", words, IN_CHUNK, (ps, word) -> {
                    ps.setLong(1, word.aliasId());
                    ps.setLong(2, word.gradeId());
                    ps.setString(3, word.text());
                    ps.setString(4, word.norm());
                    ps.setString(5, word.name() ? KIND_NAME : KIND_ALIAS);
                    ps.setLong(6, operatorId);
                });
    }

    /** 按行的标识删掉一批词。要在调用方的事务里。 */
    public void deleteWords(Collection<Long> aliasIds) {
        List<Long> distinct = new ArrayList<>(new LinkedHashSet<>(aliasIds));
        for (int from = 0; from < distinct.size(); from += IN_CHUNK) {
            List<Long> chunk = distinct.subList(from, Math.min(distinct.size(), from + IN_CHUNK));
            jdbc.update("DELETE FROM " + alias + " WHERE alias_id IN (" + Tables.marks(chunk.size()) + ")",
                    chunk.toArray());
        }
    }

    // ---------------------------------------------------------------- 查询用的语句，执行计划的自检也用

    String findGradeSql() {
        return "SELECT " + GRADE_COLUMNS + " FROM " + grade + " WHERE grade_id = ?";
    }

    String findGradesSql(int count) {
        return "SELECT " + GRADE_COLUMNS + " FROM " + grade + " WHERE grade_id IN (" + Tables.marks(count) + ")";
    }

    String findGradesByCodesSql(int count) {
        return "SELECT " + GRADE_COLUMNS + " FROM " + grade + " WHERE grade_code IN (" + Tables.marks(count) + ")";
    }

    String pageGradesSql(int limit) {
        return "SELECT " + GRADE_COLUMNS + " FROM " + grade + " WHERE " + GRADE_ORDER.predicate() + " ORDER BY "
                + GRADE_ORDER.orderBy() + " LIMIT " + limit;
    }

    String findWordsSql(int count) {
        return "SELECT " + WORD_COLUMNS + " FROM " + alias + " WHERE alias_norm IN (" + Tables.marks(count) + ")";
    }

    String wordsOfSql(int count) {
        // 表小的时候优化器按代价算宁可扫全表；指明用“牌号 + 种类”的索引
        return "SELECT /*+ USE_INDEX(" + alias + ", idx_md_material_alias_grade) */ " + WORD_COLUMNS + " FROM "
                + alias + " WHERE grade_id IN (" + Tables.marks(count) + ")";
    }
}
