package com.sdp.app.biz.material;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.enterprise.qualification.QualifiedCategory;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 品牌这边问企业的资格大类：只取编码，顺序照资格那边给的，每次都现问。不连库。 */
class QualificationScopeCategoryLookupTest {

    private static QualifiedCategory category(String code, long enterpriseId) {
        return new QualifiedCategory(code, !code.equals("AUX_MATERIAL"), List.of(700101L), LocalDate.of(2027, 6, 30),
                List.of(enterpriseId));
    }

    @Test
    void 有资格的企业_给出各个资格大类的编码() {
        QualificationScopeCategoryLookup lookup = new QualificationScopeCategoryLookup(enterpriseId ->
                enterpriseId == 9_593_201L
                        ? List.of(category("AUX_MATERIAL", enterpriseId), category("PIPE", enterpriseId))
                        : List.of());

        assertThat(lookup.qualifiedCategoryCodes(9_593_201L)).containsExactly("AUX_MATERIAL", "PIPE");
    }

    @Test
    void 没有资格的企业_是空的() {
        QualificationScopeCategoryLookup lookup = new QualificationScopeCategoryLookup(enterpriseId -> List.of());

        assertThat(lookup.qualifiedCategoryCodes(9_593_202L)).isEmpty();
    }

    @Test
    void 每次都现问_资格变了下一次就跟着变() {
        List<QualifiedCategory> now = new ArrayList<>();
        QualificationScopeCategoryLookup lookup = new QualificationScopeCategoryLookup(enterpriseId -> List.copyOf(now));

        assertThat(lookup.qualifiedCategoryCodes(9_593_203L)).isEmpty();
        now.add(category("PIPE", 9_593_203L));
        assertThat(lookup.qualifiedCategoryCodes(9_593_203L)).containsExactly("PIPE");
        now.clear();
        assertThat(lookup.qualifiedCategoryCodes(9_593_203L)).isEmpty();
    }
}
