package com.sdp.masterdata.material;

import com.sdp.common.paging.KeysetPage;
import com.sdp.masterdata.category.MaterialGradeLookup;
import com.sdp.masterdata.material.persistence.biz.JdbcMaterialStore;
import com.sdp.masterdata.material.persistence.biz.JdbcMaterialStore.Word;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * {@link MaterialDictionary} 的实现，直接查业务库。同时回答品类树那边的问题（{@link MaterialGradeLookup}）：
 * 兼容性规则里的标准牌号存在不存在。
 */
public class DefaultMaterialDictionary implements MaterialDictionary, MaterialGradeLookup {

    private final JdbcMaterialStore store;

    public DefaultMaterialDictionary(JdbcMaterialStore store) {
        this.store = store;
    }

    @Override
    public Optional<MaterialGrade> resolve(String reported) {
        String norm = MatchText.normalize(reported);
        if (norm.isEmpty() || norm.length() > MaterialRules.MAX_WORD_LENGTH) {
            return Optional.empty();
        }
        return store.findWords(List.of(norm)).stream().findFirst()
                .flatMap(word -> store.findGrade(word.gradeId())).filter(MaterialGrade::enabled);
    }

    @Override
    public Map<String, MaterialGrade> resolveAll(Collection<String> reported) {
        Map<String, String> normOf = new LinkedHashMap<>();
        for (String text : reported) {
            String norm = MatchText.normalize(text);
            if (text != null && !norm.isEmpty() && norm.length() <= MaterialRules.MAX_WORD_LENGTH) {
                normOf.put(text, norm);
            }
        }
        if (normOf.size() > MAX_BATCH) {
            throw new IllegalArgumentException("一次最多归 " + MAX_BATCH + " 个写法");
        }
        if (normOf.isEmpty()) {
            return Map.of();
        }
        Map<String, Long> gradeOfNorm = store.findWords(new LinkedHashSet<>(normOf.values())).stream()
                .collect(Collectors.toMap(Word::norm, Word::gradeId));
        Map<Long, MaterialGrade> grades = new HashMap<>();
        for (MaterialGrade grade : store.findGrades(new LinkedHashSet<>(gradeOfNorm.values()))) {
            if (grade.enabled()) {
                grades.put(grade.gradeId(), grade);
            }
        }
        Map<String, MaterialGrade> result = new LinkedHashMap<>();
        normOf.forEach((text, norm) -> {
            MaterialGrade grade = grades.get(gradeOfNorm.get(norm));
            if (grade != null) {
                result.put(text, grade);
            }
        });
        return result;
    }

    @Override
    public Optional<MaterialGrade> findByCode(String gradeCode) {
        if (gradeCode == null || gradeCode.isEmpty()) {
            return Optional.empty();
        }
        return store.findGradesByCodes(List.of(gradeCode)).stream().findFirst();
    }

    @Override
    public KeysetPage<MaterialGradeView> page(String cursor, int pageSize) {
        KeysetPage<MaterialGrade> page = store.pageGrades(cursor, pageSize);
        return new KeysetPage<>(withAliases(page.items()), page.nextCursor());
    }

    /** 给一批牌号配上各自的别名。 */
    public List<MaterialGradeView> withAliases(List<MaterialGrade> grades) {
        if (grades.isEmpty()) {
            return List.of();
        }
        Map<Long, List<String>> aliases = new HashMap<>();
        for (Word word : store.wordsOf(grades.stream().map(MaterialGrade::gradeId).toList())) {
            if (!word.name()) {
                aliases.computeIfAbsent(word.gradeId(), id -> new ArrayList<>()).add(word.text());
            }
        }
        return grades.stream().map(g -> new MaterialGradeView(g, aliases.getOrDefault(g.gradeId(), List.of())))
                .toList();
    }

    /**
     * 兼容性规则存的是标准牌号的原样，所以这里按原样比（区分大小写，不看别名）；停用的牌号算不存在。
     */
    @Override
    public Set<String> unknown(Collection<String> materialCodes) {
        Set<String> unknown = new TreeSet<>(materialCodes);
        if (unknown.isEmpty()) {
            return unknown;
        }
        for (MaterialGrade grade : store.findGradesByCodes(unknown)) {
            if (grade.enabled()) {
                unknown.remove(grade.code());
            }
        }
        return unknown;
    }
}
