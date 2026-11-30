package com.sdp.enterprise.qualification.persistence.biz;

/**
 * 厂家资格认证的九张表的名字。正式运行用 {@link #DEFAULT}；表名可以换只是为了集成测试用临时表（it_qual_ 开头），
 * 不动正式的表。
 *
 * @param qualification 厂家资格
 * @param category      登记的资格大类
 * @param review        审核与变更记录
 * @param application   资格申请
 * @param declared      申请里申报的资格大类
 * @param brand         申请里申报的自有品牌
 * @param material      上传的证明材料
 * @param usage         申请用到的证明材料
 * @param item          材料清单的配置
 */
public record QualificationTables(String qualification, String category, String review, String application,
        String declared, String brand, String material, String usage, String item) {

    public static final QualificationTables DEFAULT = new QualificationTables(
            JdbcQualificationStore.DEFAULT_QUALIFICATION, JdbcQualificationStore.DEFAULT_CATEGORY,
            JdbcQualificationStore.DEFAULT_REVIEW, JdbcQualificationApplicationStore.DEFAULT_APPLICATION,
            JdbcQualificationApplicationStore.DEFAULT_DECLARED, JdbcQualificationApplicationStore.DEFAULT_BRAND,
            JdbcQualificationApplicationStore.DEFAULT_MATERIAL, JdbcQualificationApplicationStore.DEFAULT_USAGE,
            JdbcMaterialItemStore.DEFAULT_ITEM);

    public QualificationTables {
        for (String table : new String[] {qualification, category, review, application, declared, brand, material,
                usage, item}) {
            if (table == null || !table.matches("[a-z][a-z0-9_]*")) {
                throw new IllegalArgumentException("表名不合法");
            }
        }
    }

    /** 给每张表的名字前面加一段，例如 it_qual_x_。 */
    public static QualificationTables withPrefix(String prefix) {
        return new QualificationTables(prefix + DEFAULT.qualification, prefix + DEFAULT.category,
                prefix + DEFAULT.review, prefix + DEFAULT.application, prefix + DEFAULT.declared,
                prefix + DEFAULT.brand, prefix + DEFAULT.material, prefix + DEFAULT.usage, prefix + DEFAULT.item);
    }
}
