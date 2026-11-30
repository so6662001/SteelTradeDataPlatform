package com.sdp.masterdata.material;

import com.sdp.common.paging.KeysetPage;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;

/**
 * 材质字典的只读入口。配置了业务库的应用里自动有（业务后台以外的应用要真的去读，还要先给它的数据库账号表级只读授权）。
 *
 * <p>给上传校验（M2）和字典缓存（T-M1-06）用。每次调用都查库，没有缓存：牌号表一两千行、词表一两万行，
 * 按词查是唯一键上的点查；要更快由字典缓存在这个入口上面做。
 */
public interface MaterialDictionary {

    /**
     * 企业上报的材质写法归到哪个标准牌号。按归一以后的写法（见 {@link MatchText#normalize}）精确匹配标准牌号和别名，不做模糊匹配。
     *
     * @param reported 上报的写法
     * @return 归到的牌号；写法是空的、没有登记过、或者登记的牌号已经停用，都是归不了
     */
    Optional<MaterialGrade> resolve(String reported);

    /**
     * 一批写法一起归。
     *
     * @param reported 上报的写法，最多 {@value #MAX_BATCH} 个不同的
     * @return 归得上的那些：键是上报的原样，值是归到的牌号；归不了的不在结果里
     */
    Map<String, MaterialGrade> resolveAll(Collection<String> reported);

    /** 按标准牌号的原样取（区分大小写，不看别名）；停用的也返回。 */
    Optional<MaterialGrade> findByCode(String gradeCode);

    /**
     * 按牌号标识从小到大一页一页读出全部牌号和各自的别名（停用的也在里面），给页面和字典缓存用。
     *
     * @param cursor   上一页给的游标；第一页为 null
     * @param pageSize 一页多少个牌号
     */
    KeysetPage<MaterialGradeView> page(String cursor, int pageSize);

    /** {@link #resolveAll} 一次最多多少个不同的写法。 */
    int MAX_BATCH = 1000;
}
