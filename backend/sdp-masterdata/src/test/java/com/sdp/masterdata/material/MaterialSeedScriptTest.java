package com.sdp.masterdata.material;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.testsupport.env.SdpTestEnv;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * 初始数据的脚本（迁移 V127 和测试环境的种子 30-mill-brand.sql）和代码对得上：只读文件，不连库。
 * 脚本是 docs/dev/acceptance/T-M1-03/gen-seed.mjs 生成的，归一是用脚本语言另写的一份，这里用后端的归一逐行核对。
 */
class MaterialSeedScriptTest {

    private static final String MIGRATION = "deploy/migration/tidb/biz/V127__md_material_seed.sql";
    private static final String CATEGORY_SEED = "deploy/migration/tidb/biz/V78__md_category_seed.sql";
    private static final String DEMO_SEED = "deploy/seed/tidb/30-mill-brand.sql";
    private static final Pattern VALUE = Pattern.compile("'((?:[^']|'')*)'|NULL|NOW\\(3\\)|-?\\d+");

    /** 一条插入语句里某张表的各行，每行是按列顺序的值（NULL 是 null，字符串去掉引号）。 */
    private static List<List<String>> rows(String script, String table) {
        String text;
        try {
            text = Files.readString(SdpTestEnv.get().repoRoot().resolve(script), StandardCharsets.UTF_8)
                    .replaceAll("(?m)^\\s*--.*$", "");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<List<String>> rows = new ArrayList<>();
        for (String statement : text.split(";\\s*(\\r?\\n|$)")) {
            if (!statement.strip().matches("(?s)INSERT (IGNORE )?INTO " + table + " \\(.*")) {
                continue;
            }
            String values = statement.substring(statement.indexOf(" VALUES") + " VALUES".length());
            for (String line : values.split("\\r?\\n")) {
                if (line.isBlank()) {
                    continue;
                }
                List<String> row = new ArrayList<>();
                Matcher m = VALUE.matcher(line);
                while (m.find()) {
                    row.add(m.group().equals("NULL") ? null
                            : m.group(1) != null ? m.group(1).replace("''", "'") : m.group());
                }
                rows.add(row);
            }
        }
        return rows;
    }

    @Test
    void 兼容性规则用到的牌号_牌号表里都有() {
        Set<String> used = new HashSet<>();
        rows(CATEGORY_SEED, "md_product_compat").forEach(row -> used.add(row.get(2)));
        Set<String> grades = new HashSet<>();
        rows(MIGRATION, "md_material_grade").forEach(row -> grades.add(row.get(1)));

        assertThat(used).hasSize(23);
        assertThat(grades).containsAll(used);
    }

    @Test
    void 牌号的词_归一和后端一致_互相不重复_每个牌号恰好一个标准写法_都过得了规则() {
        List<List<String>> grades = rows(MIGRATION, "md_material_grade");
        List<List<String>> words = rows(MIGRATION, "md_material_alias");

        assertThat(grades).hasSize(23);
        assertThat(words).hasSize(102);
        Set<String> norms = new HashSet<>();
        for (List<String> word : words) {
            assertThat(word.get(3)).as(word.get(2)).isEqualTo(MatchText.normalize(word.get(2)));
            assertThat(norms.add(word.get(3))).as("重复的词 " + word.get(2)).isTrue();
        }
        for (List<String> grade : grades) {
            String code = grade.get(1);
            List<List<String>> own = words.stream().filter(w -> w.get(1).equals(grade.get(0))).toList();
            assertThat(own.stream().filter(w -> w.get(4).equals("NAME")).map(w -> w.get(2))).containsExactly(code);
            List<String> aliases = own.stream().filter(w -> w.get(4).equals("ALIAS")).map(w -> w.get(2)).toList();
            assertThat(MaterialRules.gradeCode(code)).isEqualTo(code);
            assertThat(MaterialRules.aliases(code, aliases)).isEqualTo(aliases);
            assertThat(grade.get(8)).isEqualTo("ENABLED");
        }
    }

    @Test
    void 品牌的词_归一和后端一致_同一个大类里不重复_每个品牌在每个适用的大类里都有名称() {
        for (String script : List.of(MIGRATION, DEMO_SEED)) {
            List<List<String>> brands = rows(script, "md_brand");
            List<List<String>> scopes = rows(script, "md_brand_category");
            List<List<String>> words = rows(script, "md_brand_alias");
            assertThat(brands).as(script).isNotEmpty();

            Set<String> keys = new HashSet<>();
            for (List<String> word : words) {
                assertThat(word.get(4)).as(word.get(3)).isEqualTo(MatchText.normalize(word.get(3)));
                assertThat(keys.add(word.get(2) + "/" + word.get(4))).as("重复的词 " + word).isTrue();
            }
            for (List<String> brand : brands) {
                List<String> codes = scopes.stream().filter(s -> s.get(1).equals(brand.get(0))).map(s -> s.get(2))
                        .toList();
                assertThat(codes).as(brand.get(2) + " 适用的大类").isNotEmpty();
                for (String code : codes) {
                    assertThat(words.stream().filter(w -> w.get(1).equals(brand.get(0)) && w.get(2).equals(code)
                            && w.get(5).equals("NAME")).map(w -> w.get(3))).containsExactly(brand.get(2));
                }
                // 词只登记在适用的大类里
                assertThat(words.stream().filter(w -> w.get(1).equals(brand.get(0))).map(w -> w.get(2)))
                        .allMatch(codes::contains);
                // 初始数据和种子里的品牌都没有关联企业
                assertThat(brand.get(4)).as(brand.get(2) + " 的归属企业").isNull();
            }
        }
    }

    @Test
    void 迁移里只有无品牌这一个品牌_虚构的生产厂家和品牌只在测试环境的种子里() {
        List<List<String>> migrated = rows(MIGRATION, "md_brand");
        assertThat(migrated).hasSize(1);
        assertThat(migrated.get(0).get(2)).isEqualTo("无品牌");
        assertThat(migrated.get(0).get(1)).as("无品牌不属于任何生产厂家").isNull();
        assertThat(migrated.get(0).get(3)).as("standard_value").isEqualTo("1");
        assertThat(rows(MIGRATION, "md_mill")).isEmpty();

        assertThat(rows(DEMO_SEED, "md_mill")).hasSize(7);
        assertThat(rows(DEMO_SEED, "md_brand")).hasSize(8).allSatisfy(row -> assertThat(row.get(3)).isEqualTo("0"));
    }
}
