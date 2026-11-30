package com.sdp.masterdata.mill;

import com.sdp.masterdata.material.MaterialStatus;
import java.util.List;

/**
 * 生产厂家与品牌的一个改动。交给 {@link MillChangeService} 校验和生效。
 */
public sealed interface MillChange {

    /**
     * 新增一个生产厂家。
     *
     * @param name      标准名
     * @param groupName 所属集团；可以为 null
     */
    record CreateMill(String name, String groupName) implements MillChange {
    }

    /**
     * 修改一个生产厂家：给出改完以后的样子。生产厂家的标准名不参与匹配（匹配用的词登记在品牌的别名里），所以可以改。
     *
     * @param name      改完以后的标准名，不能为空
     * @param groupName 改完以后的所属集团；为 null 就是改成空
     */
    record UpdateMill(long millId, String name, String groupName) implements MillChange {
    }

    /**
     * 在一个生产厂家名下新增一个品牌。一建好就是启用的、没有关联企业的；关联用 {@link LinkBrand}。
     *
     * @param millId        所属的生产厂家
     * @param name          品牌名称
     * @param categoryCodes 适用的大类，至少一个
     * @param aliases       简称、别名；可以为空
     * @param linkNote      没有关联的说明，例如“该厂家尚未入驻”；可以为 null
     */
    record CreateBrand(long millId, String name, List<String> categoryCodes, List<String> aliases, String linkNote)
            implements MillChange {

        public CreateBrand {
            categoryCodes = categoryCodes == null ? List.of() : List.copyOf(categoryCodes);
            aliases = aliases == null ? List.of() : List.copyOf(aliases);
        }
    }

    /**
     * 保存一个品牌适用的大类和别名：给出的都是完整的一组。标准值“无品牌”也可以这样改。
     */
    record SaveBrandMatching(long brandId, List<String> categoryCodes, List<String> aliases) implements MillChange {

        public SaveBrandMatching {
            categoryCodes = categoryCodes == null ? List.of() : List.copyOf(categoryCodes);
            aliases = aliases == null ? List.of() : List.copyOf(aliases);
        }
    }

    /**
     * 修改一个品牌：启用或停用、没有关联的说明。给出改完以后的样子。品牌名称、所属的生产厂家不能改。
     *
     * @param status   改完以后是启用还是停用，不能为 null
     * @param linkNote 改完以后的“没有关联的说明”；为 null 就是改成空。已经关联的品牌只能是 null
     */
    record UpdateBrand(long brandId, MaterialStatus status, String linkNote) implements MillChange {
    }

    /**
     * 把品牌关联到一家企业（登记在它名下），或者改关联到另一家。
     *
     * @param ownerEnterpriseId 货袋子的企业标识，要是已经取得厂家资格的企业
     * @param ownerBasis        归属依据：商标注册号或授权文件，必填
     */
    record LinkBrand(long brandId, long ownerEnterpriseId, String ownerBasis) implements MillChange {
    }

    /**
     * 解除品牌和企业的关联。
     *
     * @param linkNote 解除以后“没有关联的说明”；可以为 null
     */
    record UnlinkBrand(long brandId, String linkNote) implements MillChange {
    }
}
