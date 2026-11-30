package com.sdp.masterdata.change;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 主数据变更要问企业那边的两件事：哪些厂家对这些大类有有效资格、哪些下游企业申报了这些大类。
 * 主数据模块不依赖企业模块，由应用接上（业务后台里是问厂家资格认证和上架画像）；没有接的时候用
 * {@link InMemoryMasterChangeAudience}，默认谁也没有。
 */
public interface MasterChangeAudience {

    /** 现在对这些大类里任何一个有有效资格的厂家，带上它在各个资格大类里登记的自产品名。 */
    List<QualifiedMill> millsQualifiedFor(Collection<String> categoryCodes);

    /** 把现在申报了这些大类里任何一个的下游企业一批一批交给 consumer，每批最多 batchSize 家，一家只出现一次。 */
    void forEachDownstreamDeclaring(Collection<String> categoryCodes, int batchSize, Consumer<List<Long>> consumer);

    /**
     * 一家有资格的厂家。
     *
     * @param enterpriseId          企业标识
     * @param name                  企业名称
     * @param ownProductsByCategory 资格大类的编码 → 在这个大类里登记的自产品名的标识；全部资格大类都要在里面
     */
    record QualifiedMill(long enterpriseId, String name, Map<String, Set<Long>> ownProductsByCategory) {

        public QualifiedMill {
            ownProductsByCategory = Map.copyOf(ownProductsByCategory);
        }
    }
}
