package com.sdp.access.rule;

/**
 * 上传条件规则要知道的两件企业的事，都在企业模块（sdp-enterprise）里，这个模块不能依赖它，由引用它的应用提供实现；
 * 应用里没有实现时两件事都按“不是”回答。
 */
public interface UploadRuleEnterpriseTraits {

    /** 没有实现时的回答：都不是。 */
    UploadRuleEnterpriseTraits NONE = new UploadRuleEnterpriseTraits() {
        @Override
        public boolean nonSteelOnly(long enterpriseId) {
            return false;
        }

        @Override
        public boolean noInventoryBusiness(long enterpriseId) {
            return false;
        }
    };

    /** 是不是只经营非钢材：这样的企业上传条件里没有钢材的品类维度条件，吨位条件换成数量条件（DN-113 的 V0.11、DN-130）。 */
    boolean nonSteelOnly(long enterpriseId);

    /** 是不是已经标记了无库存经营：这样的企业试算时不显示达标影响提示（DN-119、US-D12 第 5 条）。 */
    boolean noInventoryBusiness(long enterpriseId);
}
