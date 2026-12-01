package com.sdp.masterdata.dict;

import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.dict.DictRows.BandMemberRow;
import com.sdp.masterdata.dict.DictRows.BandRow;
import com.sdp.masterdata.dict.DictRows.BandSchemeRow;
import com.sdp.masterdata.dict.DictRows.BrandAliasRow;
import com.sdp.masterdata.dict.DictRows.BrandCategoryRow;
import com.sdp.masterdata.dict.DictRows.BrandRow;
import com.sdp.masterdata.dict.DictRows.CategoryRow;
import com.sdp.masterdata.dict.DictRows.DimDefRow;
import com.sdp.masterdata.dict.DictRows.DnRow;
import com.sdp.masterdata.dict.DictRows.GradeAliasRow;
import com.sdp.masterdata.dict.DictRows.GradeRow;
import com.sdp.masterdata.dict.DictRows.MergeRow;
import com.sdp.masterdata.dict.DictRows.MillRow;
import com.sdp.masterdata.dict.DictRows.ProductRow;
import com.sdp.masterdata.dict.DictRows.RegionRow;
import com.sdp.masterdata.dict.DictRows.StdAliasRow;
import com.sdp.masterdata.dict.DictRows.StdValueRow;
import com.sdp.masterdata.dict.DictRows.TemplateDimRow;
import com.sdp.masterdata.dict.DictRows.TemplateRow;
import com.sdp.masterdata.dict.DictRows.UnitConvRow;
import com.sdp.masterdata.dict.DictRows.WeightRow;
import java.util.Collection;
import java.util.List;

/**
 * 字典的出处：业务库里的版本号和各张主数据表。实现在 persistence.biz 里，每个方法一条语句，整张小表读一遍。
 *
 * <p>版本号和内容要对得上，所以装配一种字典时这些方法要在同一个事务（同一个快照）里调，见 {@link DictAssembler}。
 */
public interface DictSource {

    /** 这种字典现行的版本号，是给 ERP 看的写法，见 {@link DictVersionRule}。只做主键、唯一键上的点查。 */
    String version(DictType type);

    /** 全部大类，包括停用的、不在受理范围内的。 */
    List<CategoryRow> categories();

    /** 全部品名，包括停用的。 */
    List<ProductRow> products();

    List<TemplateRow> templates();

    List<TemplateDimRow> templateDims();

    List<UnitConvRow> unitConversions();

    List<DimDefRow> dimDefs();

    /** 现行的分段方案。 */
    List<BandSchemeRow> activeBandSchemes();

    List<BandRow> bandsOf(Collection<Long> schemeIds);

    List<BandMemberRow> bandMembersOf(Collection<Long> schemeIds);

    /** 已启用的标准规格、标准取值；候选的、停用的不取。 */
    List<StdValueRow> enabledStdValues();

    /** 对全部企业起作用的别名、等价写法；只对一家企业起作用的不取。 */
    List<StdAliasRow> sharedStdAliases();

    List<DnRow> dnEntries();

    List<MergeRow> mergeGroups();

    List<WeightRow> theoryWeights();

    /** 启用的材质牌号。 */
    List<GradeRow> enabledGrades();

    List<GradeAliasRow> gradeAliases();

    List<MillRow> mills();

    /** 启用的品牌，包括标准值“无品牌”。 */
    List<BrandRow> enabledBrands();

    List<BrandCategoryRow> brandCategories();

    List<BrandAliasRow> brandAliases();

    /** 启用的行政区划。 */
    List<RegionRow> enabledRegions();
}
