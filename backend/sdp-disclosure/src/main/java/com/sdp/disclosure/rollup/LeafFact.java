package com.sdp.disclosure.rollup;

import com.sdp.disclosure.CellContributions;
import java.util.Objects;

/**
 * 最细一级的一个格子：它在两个维度上各是哪个成员，以及各企业的贡献。
 *
 * <p>每个维度给两个粒度上的成员：取值（单一规格、实际壁厚）和段（规格段、公斤段）。路径用不到的粒度可以不给。
 * 取值表之外的、没有填的，主数据里都有对应的成员（“其他壁厚”“未填壁厚”“未分段”，PV-123、PV-80），
 * 照普通成员给。路径用得到而这里没有给的（建材里清单以外的规格没有“规格”这个成员），这一行数据只算到
 * 给得出成员的那一级为止，在下一级永远不单独显示。
 *
 * @param dim1Value     第一维度的取值；没有传 null
 * @param dim1Band      第一维度的段；没有传 null
 * @param dim2Value     第二维度的取值；没有传 null
 * @param dim2Band      第二维度的段；没有传 null
 * @param contributions 各企业在这个格子上的贡献
 */
public record LeafFact(DimMember dim1Value, DimMember dim1Band, DimMember dim2Value, DimMember dim2Band,
                       CellContributions contributions) {

    public LeafFact {
        Objects.requireNonNull(contributions, "贡献不能为空");
        SiblingGroup.requireVolume(contributions);
    }

    DimMember member(int dim, Grain grain) {
        if (grain == Grain.VALUE) {
            return dim == 1 ? dim1Value : dim2Value;
        }
        if (grain == Grain.BAND) {
            return dim == 1 ? dim1Band : dim2Band;
        }
        return null;
    }
}
