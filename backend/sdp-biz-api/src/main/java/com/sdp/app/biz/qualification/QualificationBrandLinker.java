package com.sdp.app.biz.qualification;

import com.sdp.common.context.CurrentUser;
import com.sdp.common.context.RequestContext;
import com.sdp.enterprise.qualification.ApplicationBrand;
import com.sdp.enterprise.qualification.QualificationApproved;
import com.sdp.enterprise.qualification.QualificationApproved.ApprovedBrand;
import com.sdp.enterprise.qualification.QualificationScopeQueries;
import com.sdp.enterprise.qualification.QualifiedCategory;
import com.sdp.masterdata.category.CategoryDirectory;
import com.sdp.masterdata.category.CategoryDirectory.CategoryFacts;
import com.sdp.masterdata.material.MatchText;
import com.sdp.masterdata.material.MaterialChangeContext;
import com.sdp.masterdata.mill.Brand;
import com.sdp.masterdata.mill.BrandDictionary;
import com.sdp.masterdata.mill.BrandMatch;
import com.sdp.masterdata.mill.MillChange.LinkBrand;
import com.sdp.masterdata.mill.MillChangeService;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.event.EventListener;

/**
 * 厂家资格复核通过时，把登记到厂家名下的自有品牌关联到品牌字典里的同名品牌（PRD 04 状态机 SM-01
 * “另一人复核通过”的动作“品牌关联到购买主体”，OQ-130）。企业模块和主数据模块互相不依赖，这件事只能在应用里接。
 *
 * <p>口径〔开发设计，OQ-130 暂定〕：只做<b>第一次</b>关联——字典里的同名品牌现在没有登记在任何企业名下时，
 * 复核通过直接生效，不另开主数据变更单（资格审核本身就是初审、复核两个人）。以下情况都不关联，只记日志，
 * 运营在资格详情里看得到是哪一种（{@link LinkState}），要关联的另走主数据变更流程：
 * <ul>
 *   <li>字典里没有同名的启用的品牌。同名是指品牌<b>名称</b>归一以后相同，只是别名相同的不算
 *       ——关联错了一家厂家会把别家的品牌看成本厂品牌，宁可不关联；</li>
 *   <li>同名品牌适用的大类和这家企业现在有效的资格大类没有重合（OQ-131）；</li>
 *   <li>同名品牌已经登记在别的企业名下（改关联不是资格审核能定的）；</li>
 *   <li>有不止一个符合条件的同名品牌（不同生产厂家各有一个同名的），定不了是哪一个。</li>
 * </ul>
 * 关联没做成（主数据那边的规则没过、并发改动）也只记日志，不影响已经生效的复核，不重发。
 */
class QualificationBrandLinker {

    /** 资格这边登记的一个品牌，在品牌字典那边是什么情况。 */
    enum LinkState {
        /** 字典里的同名品牌已经登记在这家企业名下。 */
        LINKED,
        /** 字典里有可以关联的同名品牌，还没有关联（复核通过时没做成，或者品牌是后来才进字典的）。 */
        UNLINKED,
        /** 字典里没有同名的启用的品牌。 */
        NOT_FOUND,
        /** 同名品牌适用的大类和企业现在有效的资格大类没有重合。 */
        NO_CATEGORY_OVERLAP,
        /** 同名品牌已经登记在别的企业名下。 */
        OWNED_BY_OTHER,
        /** 有不止一个符合条件的同名品牌，定不了是哪一个。 */
        AMBIGUOUS
    }

    /** @param brandId 定下来的那个字典品牌；没有、定不了时为 null */
    record Finding(LinkState state, Long brandId) {
    }

    private static final Logger log = LoggerFactory.getLogger(QualificationBrandLinker.class);

    private final ObjectProvider<BrandDictionary> dictionary;
    private final ObjectProvider<CategoryDirectory> categories;
    private final ObjectProvider<QualificationScopeQueries> scope;
    private final ObjectProvider<MillChangeService> changes;

    QualificationBrandLinker(ObjectProvider<BrandDictionary> dictionary, ObjectProvider<CategoryDirectory> categories,
            ObjectProvider<QualificationScopeQueries> scope, ObjectProvider<MillChangeService> changes) {
        this.dictionary = dictionary;
        this.categories = categories;
        this.scope = scope;
        this.changes = changes;
    }

    /**
     * 这家企业登记的这些品牌名称，在品牌字典那边各是什么情况。只读。
     *
     * @return 键是给进来的品牌名称原样
     */
    Map<String, Finding> examine(long enterpriseId, Collection<String> brandNames) {
        Map<String, Finding> findings = new LinkedHashMap<>();
        List<String> names = brandNames.stream().filter(Objects::nonNull).distinct().toList();
        if (names.isEmpty()) {
            return findings;
        }
        BrandDictionary brands = dictionary.getObject();
        Set<String> qualified = new LinkedHashSet<>();
        for (QualifiedCategory category : scope.getObject().ownCategoriesOf(enterpriseId)) {
            qualified.add(category.categoryCode());
        }
        // 品牌只在它适用的大类里归得到，所以每个大类问一遍：名称 → 同名的字典品牌 → 它适用的大类
        Map<String, Map<Long, Set<String>>> sameName = new LinkedHashMap<>();
        for (CategoryFacts category : categories.getObject().categories()) {
            for (int from = 0; from < names.size(); from += BrandDictionary.MAX_BATCH) {
                List<String> batch = names.subList(from, Math.min(names.size(), from + BrandDictionary.MAX_BATCH));
                brands.resolveAll(category.code(), batch).forEach((name, match) -> {
                    if (isSameName(name, match)) {
                        sameName.computeIfAbsent(name, key -> new LinkedHashMap<>())
                                .computeIfAbsent(match.brandId(), key -> new LinkedHashSet<>()).add(category.code());
                    }
                });
            }
        }
        for (String name : names) {
            findings.put(name, findingOf(enterpriseId, sameName.getOrDefault(name, Map.of()), qualified, brands));
        }
        return findings;
    }

    /**
     * 给资格详情用：这些品牌里现在登记在厂家名下的，在品牌字典那边各是什么情况。键是品牌名称。
     * 查不了（字典那边出错）时给空的，详情照样能看，只是不带这一项。
     */
    Map<String, LinkState> statesOf(long enterpriseId, Collection<ApplicationBrand> brands) {
        List<String> registered = brands.stream().filter(ApplicationBrand::registered)
                .map(ApplicationBrand::brandName).toList();
        Map<String, LinkState> states = new LinkedHashMap<>();
        if (registered.isEmpty()) {
            return states;
        }
        try {
            examine(enterpriseId, registered).forEach((name, finding) -> states.put(name, finding.state()));
        } catch (RuntimeException e) {
            log.warn("资格详情没能查到品牌在品牌字典里的情况：企业 {}", enterpriseId, e);
            states.clear();
        }
        return states;
    }

    private static boolean isSameName(String name, BrandMatch match) {
        return !match.noBrand() && MatchText.normalize(name).equals(MatchText.normalize(match.brandName()));
    }

    private static Finding findingOf(long enterpriseId, Map<Long, Set<String>> candidates, Set<String> qualified,
            BrandDictionary brands) {
        if (candidates.isEmpty()) {
            return new Finding(LinkState.NOT_FOUND, null);
        }
        List<Long> overlapping = new ArrayList<>();
        candidates.forEach((brandId, codes) -> {
            if (codes.stream().anyMatch(qualified::contains)) {
                overlapping.add(brandId);
            }
        });
        if (overlapping.isEmpty()) {
            return new Finding(LinkState.NO_CATEGORY_OVERLAP, null);
        }
        if (overlapping.size() > 1) {
            return new Finding(LinkState.AMBIGUOUS, null);
        }
        long brandId = overlapping.get(0);
        Brand brand = brands.find(brandId).map(view -> view.brand()).orElse(null);
        if (brand == null || !brand.enabled()) {
            return new Finding(LinkState.NOT_FOUND, null);
        }
        if (!brand.linked()) {
            return new Finding(LinkState.UNLINKED, brandId);
        }
        return new Finding(brand.ownerEnterpriseId() == enterpriseId ? LinkState.LINKED : LinkState.OWNED_BY_OTHER,
                brandId);
    }

    /** 复核通过了：能关联的关联上，不能的记日志。在复核人的请求线程里，复核的事务已经提交。 */
    @EventListener
    void onApproved(QualificationApproved event) {
        if (event.brands().isEmpty()) {
            return;
        }
        Map<String, Finding> findings;
        try {
            findings = examine(event.enterpriseId(), event.brands().stream().map(ApprovedBrand::brandName).toList());
        } catch (RuntimeException e) {
            log.error("厂家资格复核通过后没能查品牌字典，品牌都没有关联：申请 {}，企业 {}", event.applicationNo(),
                    event.enterpriseId(), e);
            return;
        }
        Set<String> done = new LinkedHashSet<>();
        for (ApprovedBrand brand : event.brands()) {
            Finding finding = findings.get(brand.brandName());
            if (finding == null || !done.add(brand.brandName())) {
                continue;
            }
            if (finding.state() == LinkState.UNLINKED) {
                link(event, brand, finding.brandId());
            } else if (finding.state() != LinkState.LINKED) {
                log.warn("厂家资格复核通过，品牌“{}”没有关联到品牌字典（{}）：申请 {}，企业 {}", brand.brandName(),
                        finding.state(), event.applicationNo(), event.enterpriseId());
            }
        }
    }

    private void link(QualificationApproved event, ApprovedBrand brand, long brandId) {
        CurrentUser reviewer = RequestContext.currentUser().orElse(null);
        MillChangeService service = changes.getIfAvailable();
        if (reviewer == null || service == null) {
            log.warn("厂家资格复核通过，品牌“{}”没有关联到品牌字典（{}）：申请 {}，企业 {}", brand.brandName(),
                    reviewer == null ? "没有登录的复核人" : "这个应用里没有品牌变更服务", event.applicationNo(),
                    event.enterpriseId());
            return;
        }
        String reviewerName = reviewer.userName() == null || reviewer.userName().isBlank() ? reviewer.account()
                : reviewer.userName();
        String basis = "厂家资格申请 " + event.applicationNo() + " 复核通过，归属证明：" + brand.proofType().label();
        try {
            service.apply(new LinkBrand(brandId, event.enterpriseId(), basis), new MaterialChangeContext(
                    event.applicationNo(), reviewer.userId(), reviewerName,
                    "厂家资格复核通过，自有品牌第一次关联到企业", null));
            log.info("厂家资格复核通过，品牌“{}”关联到品牌字典的品牌 {}：申请 {}，企业 {}", brand.brandName(), brandId,
                    event.applicationNo(), event.enterpriseId());
        } catch (RuntimeException e) {
            log.error("厂家资格复核通过，品牌“{}”关联到品牌字典的品牌 {} 没做成：申请 {}，企业 {}", brand.brandName(),
                    brandId, event.applicationNo(), event.enterpriseId(), e);
        }
    }
}
