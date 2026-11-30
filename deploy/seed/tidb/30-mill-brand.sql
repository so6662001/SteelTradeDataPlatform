-- 种子数据：原型里的生产厂家和品牌（T-M1-03）。
--
-- 只给测试环境用，不是迁移脚本，生产环境不执行。
-- 7 个生产厂家、8 个品牌、12 行适用的大类、37 行匹配词，照原型页面
-- docs/prototype/admin/master-category.html 的“生产厂家与品牌”页签抄的（页面脚本里的 brands；原型写明“企业名称均为虚构”）。
-- 由 docs/dev/acceptance/T-M1-03/gen-seed.mjs 生成。
--
-- 和原型不一样的地方：原型里有 5 个品牌关联了购买主体（东岳钢铁集团有限公司等），测试环境的种子企业里没有这些企业，
-- 这里一律不关联（owner_enterprise_id 为空），说明一栏写“测试环境里没有这家企业，没有关联”。要看“本厂品牌”的效果，
-- 用主数据变更的服务入口把品牌关联到一家有厂家资格的种子企业。
-- 标准值“无品牌”不在这里，在迁移 V127 里（每个环境都有）。
--
-- 用法（库名在命令行里给，脚本里的表名不带库名）：
--   cd deploy && bash -c '. ./lib.sh; load_env; tidb_root sdp_biz < seed/tidb/30-mill-brand.sql'
-- 要在迁移（V122 至 V125 建表）之后执行。可以重复执行：已经有的行不动（标识是固定的，测试时改过的不会被冲掉）。

INSERT IGNORE INTO md_mill (mill_id, name, name_norm, group_name, row_version, created_by, created_at, updated_by, updated_at) VALUES
    (731001, '东岳钢铁', '东岳钢铁', NULL, 0, 0, NOW(3), 0, NOW(3)),
    (731002, '金江钢铁', '金江钢铁', NULL, 0, 0, NOW(3), 0, NOW(3)),
    (731003, '太行钢铁', '太行钢铁', NULL, 0, 0, NOW(3), 0, NOW(3)),
    (731004, '海川特钢', '海川特钢', NULL, 0, 0, NOW(3), 0, NOW(3)),
    (731005, '华固连接件制造', '华固连接件制造', NULL, 0, 0, NOW(3), 0, NOW(3)),
    (731006, '鲁中管件集团', '鲁中管件集团', NULL, 0, 0, NOW(3), 0, NOW(3)),
    (731007, '鲁中钢铁', '鲁中钢铁', NULL, 0, 0, NOW(3), 0, NOW(3));

INSERT IGNORE INTO md_brand (brand_id, mill_id, name, standard_value, owner_enterprise_id, owner_basis, link_note, status, row_version, created_by, created_at, updated_by, updated_at) VALUES
    (730001, 731001, '东岳', 0, NULL, NULL, '测试环境里没有这家企业，没有关联', 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (730002, 731002, '金江', 0, NULL, NULL, '测试环境里没有这家企业，没有关联', 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (730003, 731003, '太行', 0, NULL, NULL, '厂家资格审核中', 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (730004, 731004, '海川', 0, NULL, NULL, '该厂家尚未入驻', 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (730005, 731005, '华固', 0, NULL, NULL, '测试环境里没有这家企业，没有关联', 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (730006, 731005, 'HG-LOCK', 0, NULL, NULL, '测试环境里没有这家企业，没有关联', 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (730007, 731006, '鲁中', 0, NULL, NULL, '测试环境里没有这家企业，没有关联', 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (730008, 731007, '鲁中', 0, NULL, NULL, '该厂家尚未入驻；与配套辅材的“鲁中”不是同一个品牌', 'ENABLED', 0, 0, NOW(3), 0, NOW(3));

INSERT IGNORE INTO md_brand_category (id, brand_id, category_code, created_by, created_at) VALUES
    (73000101, 730001, 'CONSTRUCTION_STEEL', 0, NOW(3)),
    (73000102, 730001, 'HOT_ROLLED_COIL', 0, NOW(3)),
    (73000103, 730001, 'MEDIUM_PLATE', 0, NOW(3)),
    (73000201, 730002, 'CONSTRUCTION_STEEL', 0, NOW(3)),
    (73000202, 730002, 'HOT_ROLLED_COIL', 0, NOW(3)),
    (73000301, 730003, 'CONSTRUCTION_STEEL', 0, NOW(3)),
    (73000302, 730003, 'SECTION_STEEL', 0, NOW(3)),
    (73000401, 730004, 'SPECIAL_STEEL', 0, NOW(3)),
    (73000501, 730005, 'AUX_MATERIAL', 0, NOW(3)),
    (73000601, 730006, 'AUX_MATERIAL', 0, NOW(3)),
    (73000701, 730007, 'AUX_MATERIAL', 0, NOW(3)),
    (73000801, 730008, 'CONSTRUCTION_STEEL', 0, NOW(3));

INSERT IGNORE INTO md_brand_alias (alias_id, brand_id, category_code, alias, alias_norm, kind, created_by, created_at) VALUES
    (730001100, 730001, 'CONSTRUCTION_STEEL', '东岳', '东岳', 'NAME', 0, NOW(3)),
    (730001101, 730001, 'CONSTRUCTION_STEEL', '东岳钢铁', '东岳钢铁', 'ALIAS', 0, NOW(3)),
    (730001102, 730001, 'CONSTRUCTION_STEEL', 'DY', 'dy', 'ALIAS', 0, NOW(3)),
    (730001103, 730001, 'CONSTRUCTION_STEEL', '东岳牌', '东岳牌', 'ALIAS', 0, NOW(3)),
    (730001200, 730001, 'HOT_ROLLED_COIL', '东岳', '东岳', 'NAME', 0, NOW(3)),
    (730001201, 730001, 'HOT_ROLLED_COIL', '东岳钢铁', '东岳钢铁', 'ALIAS', 0, NOW(3)),
    (730001202, 730001, 'HOT_ROLLED_COIL', 'DY', 'dy', 'ALIAS', 0, NOW(3)),
    (730001203, 730001, 'HOT_ROLLED_COIL', '东岳牌', '东岳牌', 'ALIAS', 0, NOW(3)),
    (730001300, 730001, 'MEDIUM_PLATE', '东岳', '东岳', 'NAME', 0, NOW(3)),
    (730001301, 730001, 'MEDIUM_PLATE', '东岳钢铁', '东岳钢铁', 'ALIAS', 0, NOW(3)),
    (730001302, 730001, 'MEDIUM_PLATE', 'DY', 'dy', 'ALIAS', 0, NOW(3)),
    (730001303, 730001, 'MEDIUM_PLATE', '东岳牌', '东岳牌', 'ALIAS', 0, NOW(3)),
    (730002100, 730002, 'CONSTRUCTION_STEEL', '金江', '金江', 'NAME', 0, NOW(3)),
    (730002101, 730002, 'CONSTRUCTION_STEEL', '金江钢铁', '金江钢铁', 'ALIAS', 0, NOW(3)),
    (730002102, 730002, 'CONSTRUCTION_STEEL', 'JJ', 'jj', 'ALIAS', 0, NOW(3)),
    (730002200, 730002, 'HOT_ROLLED_COIL', '金江', '金江', 'NAME', 0, NOW(3)),
    (730002201, 730002, 'HOT_ROLLED_COIL', '金江钢铁', '金江钢铁', 'ALIAS', 0, NOW(3)),
    (730002202, 730002, 'HOT_ROLLED_COIL', 'JJ', 'jj', 'ALIAS', 0, NOW(3)),
    (730003100, 730003, 'CONSTRUCTION_STEEL', '太行', '太行', 'NAME', 0, NOW(3)),
    (730003101, 730003, 'CONSTRUCTION_STEEL', '太行钢铁', '太行钢铁', 'ALIAS', 0, NOW(3)),
    (730003102, 730003, 'CONSTRUCTION_STEEL', '太钢行', '太钢行', 'ALIAS', 0, NOW(3)),
    (730003200, 730003, 'SECTION_STEEL', '太行', '太行', 'NAME', 0, NOW(3)),
    (730003201, 730003, 'SECTION_STEEL', '太行钢铁', '太行钢铁', 'ALIAS', 0, NOW(3)),
    (730003202, 730003, 'SECTION_STEEL', '太钢行', '太钢行', 'ALIAS', 0, NOW(3)),
    (730004100, 730004, 'SPECIAL_STEEL', '海川', '海川', 'NAME', 0, NOW(3)),
    (730004101, 730004, 'SPECIAL_STEEL', '海川特钢', '海川特钢', 'ALIAS', 0, NOW(3)),
    (730005100, 730005, 'AUX_MATERIAL', '华固', '华固', 'NAME', 0, NOW(3)),
    (730005101, 730005, 'AUX_MATERIAL', '华固牌', '华固牌', 'ALIAS', 0, NOW(3)),
    (730005102, 730005, 'AUX_MATERIAL', 'HG', 'hg', 'ALIAS', 0, NOW(3)),
    (730006100, 730006, 'AUX_MATERIAL', 'HG-LOCK', 'hg-lock', 'NAME', 0, NOW(3)),
    (730006101, 730006, 'AUX_MATERIAL', 'HGLOCK', 'hglock', 'ALIAS', 0, NOW(3)),
    (730006102, 730006, 'AUX_MATERIAL', 'HG 锁扣', 'hg锁扣', 'ALIAS', 0, NOW(3)),
    (730007100, 730007, 'AUX_MATERIAL', '鲁中', '鲁中', 'NAME', 0, NOW(3)),
    (730007101, 730007, 'AUX_MATERIAL', '鲁中管件', '鲁中管件', 'ALIAS', 0, NOW(3)),
    (730007102, 730007, 'AUX_MATERIAL', 'LZ', 'lz', 'ALIAS', 0, NOW(3)),
    (730008100, 730008, 'CONSTRUCTION_STEEL', '鲁中', '鲁中', 'NAME', 0, NOW(3)),
    (730008101, 730008, 'CONSTRUCTION_STEEL', '鲁中钢铁', '鲁中钢铁', 'ALIAS', 0, NOW(3));
