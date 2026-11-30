package com.sdp.enterprise.listing.persistence.biz;

/**
 * 上架、画像与经营大类的八张表的名字。正式运行用 {@link #DEFAULT}；表名可以换只是为了集成测试用临时表（it_lst_ 开头），
 * 不动正式的表。
 *
 * @param listing          上架情况
 * @param target           只对指定厂家可见的名单
 * @param anonymousCode    匿名编号
 * @param profile          画像的各个版本
 * @param declaration      经营大类申报
 * @param changeLog        变更记录
 * @param declarationCheck 申报核对的结果和跟进
 * @param scaleBand        规模档现行分界值的副本
 */
public record ListingTables(String listing, String target, String anonymousCode, String profile, String declaration,
        String changeLog, String declarationCheck, String scaleBand) {

    public static final ListingTables DEFAULT = new ListingTables(JdbcListingStore.DEFAULT_LISTING,
            JdbcListingStore.DEFAULT_TARGET, JdbcAnonymousCodeStore.DEFAULT_CODE, JdbcListingStore.DEFAULT_PROFILE,
            JdbcDeclarationStore.DEFAULT_DECLARATION, JdbcListingStore.DEFAULT_CHANGE,
            JdbcDeclarationCheckStore.DEFAULT_RESULT, JdbcScaleBandStore.DEFAULT_BAND);

    public ListingTables {
        for (String table : new String[] {listing, target, anonymousCode, profile, declaration, changeLog,
                declarationCheck, scaleBand}) {
            if (table == null || !table.matches("[a-z][a-z0-9_]*")) {
                throw new IllegalArgumentException("表名不合法");
            }
        }
    }

    /** 给每张表的名字前面加一段，例如 it_lst_x_。 */
    public static ListingTables withPrefix(String prefix) {
        return new ListingTables(prefix + DEFAULT.listing, prefix + DEFAULT.target, prefix + DEFAULT.anonymousCode,
                prefix + DEFAULT.profile, prefix + DEFAULT.declaration, prefix + DEFAULT.changeLog,
                prefix + DEFAULT.declarationCheck, prefix + DEFAULT.scaleBand);
    }
}
