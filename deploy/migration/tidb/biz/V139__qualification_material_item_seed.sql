-- 证明材料清单的初始内容（T-M1-08）：照原型“材料清单配置”里的八条示例抄的，清单内容待业务方确认（N-71）。
-- 运营可以在“材料清单配置”里改；这里只在建表以后放一次。
INSERT INTO qualification_material_item
    (item_id, scope, name, check_point, requirement, group_name, enabled, sort_no, row_version, updated_by, created_at, updated_at)
VALUES
    (1, 'ALL', '营业执照', '经营范围含相应产品的生产、制造或加工', 'REQUIRED', NULL, 1, 10, 1, NULL, NOW(3), NOW(3)),
    (2, 'ALL', '排污许可证或排污登记回执', '生产能力的证明；登记的生产经营场所与申报的品类相符', 'ANY_OF_GROUP', '生产能力的证明', 1, 20, 1, NULL, NOW(3), NOW(3)),
    (3, 'ALL', '工业产品生产许可证', '生产能力的证明；产品属于发证目录的提供', 'ANY_OF_GROUP', '生产能力的证明', 1, 30, 1, NULL, NOW(3), NOW(3)),
    (4, 'ALL', '行业主管部门的规范或准入公告', '生产能力的证明；公告名单中有该企业', 'ANY_OF_GROUP', '生产能力的证明', 1, 40, 1, NULL, NOW(3), NOW(3)),
    (5, 'ALL', '商标注册证或授权文件', '自有品牌的证明；每个品牌一份', 'ANY_OF_GROUP', '自有品牌的证明', 1, 50, 1, NULL, NOW(3), NOW(3)),
    (6, 'ALL', '产品质量证明书或合格证样本', '自有品牌的证明；带本厂厂名和品牌', 'ANY_OF_GROUP', '自有品牌的证明', 1, 60, 1, NULL, NOW(3), NOW(3)),
    (7, 'STEEL_EACH', '近一年的产品质量证明书样本', '每个资格品类至少一份，核对自产品类', 'REQUIRED', NULL, 1, 70, 1, NULL, NOW(3), NOW(3)),
    (8, 'NON_STEEL_EACH', '产品检验报告或型式检验报告', '每个申报的品名至少一份，核对自产品类', 'REQUIRED', NULL, 1, 80, 1, NULL, NOW(3), NOW(3));
