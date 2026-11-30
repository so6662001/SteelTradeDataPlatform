-- 品类树的初始数据（T-M1-01）：5 个统计维度模板和 8 个维度，9 个大类，
-- 29 个品名加每个大类一个“其他品名”归口（共 38 行），3 个可换算的上传单位，47 条兼容性规则。
-- 放在迁移里而不放在 deploy/seed/：品类树是每个环境都要有的平台字典，不是测试用的虚构数据。
-- 由 docs/dev/acceptance/T-M1-01/gen-seed.mjs 生成，每一部分的出处：
--   A 原型 docs/prototype/assets/js/mock.js（示例数据）：
--       8 个钢材大类和 26 个品名、各品名当前的标准化深度（M.categories；8 个大类的名称和需求 10.2“品类树”一行的大类示例相同，品名比需求里举的例子多，以原型为准）；
--       非钢材大类“配套辅材”和 3 个品名、各自的标准数量单位（M.nonSteel；非钢材按产品门类划分，MD-32）；
--       五个模板、各模板的维度（名称、离散还是连续、单位、接口字段、说明）和能不能按数量（M.DIM_TPL）；
--       每个大类的品名归哪个模板（M.CAT_TPL；非钢材归“其他”）；
--       型材四个品名的第二维度（M.SEC_DIM2，原型标的是“示例，待主数据评审确定”），公斤数口径取原型的默认值“每米”；
--       兼容性规则：每个品名在原型里列出的材质各一条“合法组合”（各品名的 materials）。原型页面上演示用的两条不合法规则没有放。
--   B 原型页面 docs/prototype/admin/master-category.html 自己的脚本（示例数据）：
--       8 个钢材大类的目标深度（META）；非钢材品名可换算的上传单位（nsUnits：标准单位是“个”的有只、枚，“片”的有块，都是 1 比 1）。
--   C 原型、PRD、需求文档里都没有，凭经验写的，没有对照来源核对：
--       大类编码、模板编码、维度编码（英文写法是开发时起的）；排序号（照原型里出现的先后）；各行的标识（固定的小数字）；
--       配套辅材的目标深度（原型没给，取它当前的深度）；每个大类的“其他品名”归口挂“其他”模板、深度记 1、不设数量单位
--       （MD-15 只说每个大类有归口、只参与大类级聚合，没有说它的模板和计量细节）。
-- 这些都是原型的示例，不是评审过的主数据：上线前要由主数据负责人评审品类树、非钢材的划分（N-48）、型材的第二维度。
-- 受理范围：这 9 个大类都在受理范围内（原型“维护品类受理范围”的受理清单，需求 10.2、MD-16）。
-- 原型里“不受理”的几类（钢坯及原料、有色金属、深加工件）是说明文字，没有建成大类。
INSERT INTO md_dimension_template (template_id, template_code, name, allows_quantity, sort_no, created_at) VALUES
    (7101, 'CONSTRUCTION', '建材', 0, 10, NOW(3)),
    (7102, 'PLATE', '板材', 0, 20, NOW(3)),
    (7103, 'PIPE', '管材', 0, 30, NOW(3)),
    (7104, 'SECTION', '型材', 0, 40, NOW(3)),
    (7105, 'OTHER', '其他品类', 1, 50, NOW(3));

INSERT INTO md_dimension_template_dim (dim_id, template_id, seq, dim_code, name, value_kind, unit, api_field, required, note, created_at) VALUES
    (71011, 7101, 1, 'SPEC', '规格', 'DISCRETE', 'mm', 'diameter', 1, '公称直径', NOW(3)),
    (71021, 7102, 1, 'THICKNESS', '厚度', 'CONTINUOUS', 'mm', 'thickness', 1, NULL, NOW(3)),
    (71022, 7102, 2, 'WIDTH', '宽度', 'CONTINUOUS', 'mm', 'width', 1, NULL, NOW(3)),
    (71031, 7103, 1, 'SPEC', '规格', 'DISCRETE', 'mm', 'outerDiameter / nominalSize', 1, '外径或公称口径；方矩管为截面边长', NOW(3)),
    (71032, 7103, 2, 'WALL_THICKNESS', '壁厚', 'CONTINUOUS', 'mm', 'wallThickness', 1, NULL, NOW(3)),
    (71041, 7104, 1, 'SPEC', '规格', 'DISCRETE', NULL, 'sectionModel', 1, '型号', NOW(3)),
    (71042, 7104, 2, 'DIM2', '公斤段或负差段', 'CONTINUOUS', 'kg/m 或 %', 'unitWeightKg / negTolerancePct', 1, '按品名固定其一，在主数据逐个品名配置', NOW(3)),
    (71051, 7105, 1, 'SPEC', '规格', 'DISCRETE', NULL, 'spec', 1, NULL, NOW(3));

INSERT INTO md_category (category_id, category_code, name, steel, measure_type, accepted, target_depth, sort_no, status, row_version, created_by, created_at, updated_by, updated_at) VALUES
    (7001, 'CONSTRUCTION_STEEL', '建筑钢材', 1, 'TONNAGE', 1, 5, 10, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (7002, 'HOT_ROLLED_COIL', '热轧板卷', 1, 'TONNAGE', 1, 4, 20, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (7003, 'MEDIUM_PLATE', '中厚板', 1, 'TONNAGE', 1, 4, 30, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (7004, 'COLD_ROLLED_COATED', '冷轧及涂镀', 1, 'TONNAGE', 1, 4, 40, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (7005, 'PIPE', '管材', 1, 'TONNAGE', 1, 4, 50, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (7006, 'SECTION_STEEL', '型钢', 1, 'TONNAGE', 1, 4, 60, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (7007, 'SPECIAL_STEEL', '优特钢', 1, 'TONNAGE', 1, 3, 70, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (7008, 'STAINLESS_STEEL', '不锈钢', 1, 'TONNAGE', 1, 3, 80, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (7009, 'AUX_MATERIAL', '配套辅材', 0, 'QUANTITY', 1, 4, 90, 'ENABLED', 0, 0, NOW(3), 0, NOW(3));

INSERT INTO md_product (product_id, category_id, name, name_key, template_id, std_quantity_unit, dim2_type, kg_basis, long_tail, sort_no, status, row_version, created_by, created_at, updated_by, updated_at) VALUES
    (700101, 7001, '螺纹钢', '螺纹钢', 7101, NULL, NULL, NULL, 0, 10, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700102, 7001, '盘螺', '盘螺', 7101, NULL, NULL, NULL, 0, 20, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700103, 7001, '高线', '高线', 7101, NULL, NULL, NULL, 0, 30, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700199, 7001, '其他品名', '#7001', 7105, NULL, NULL, NULL, 1, 9990, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700201, 7002, '热轧卷板', '热轧卷板', 7102, NULL, NULL, NULL, 0, 10, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700202, 7002, '热轧带钢', '热轧带钢', 7102, NULL, NULL, NULL, 0, 20, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700299, 7002, '其他品名', '#7002', 7105, NULL, NULL, NULL, 1, 9990, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700301, 7003, '普碳中厚板', '普碳中厚板', 7102, NULL, NULL, NULL, 0, 10, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700302, 7003, '低合金中厚板', '低合金中厚板', 7102, NULL, NULL, NULL, 0, 20, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700399, 7003, '其他品名', '#7003', 7105, NULL, NULL, NULL, 1, 9990, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700401, 7004, '冷轧卷板', '冷轧卷板', 7102, NULL, NULL, NULL, 0, 10, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700402, 7004, '镀锌板卷', '镀锌板卷', 7102, NULL, NULL, NULL, 0, 20, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700403, 7004, '彩涂板卷', '彩涂板卷', 7102, NULL, NULL, NULL, 0, 30, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700499, 7004, '其他品名', '#7004', 7105, NULL, NULL, NULL, 1, 9990, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700501, 7005, '焊管', '焊管', 7103, NULL, NULL, NULL, 0, 10, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700502, 7005, '镀锌管', '镀锌管', 7103, NULL, NULL, NULL, 0, 20, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700503, 7005, '无缝管', '无缝管', 7103, NULL, NULL, NULL, 0, 30, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700504, 7005, '方矩管', '方矩管', 7103, NULL, NULL, NULL, 0, 40, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700505, 7005, '镀锌带方矩管', '镀锌带方矩管', 7103, NULL, NULL, NULL, 0, 50, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700506, 7005, '热镀锌方矩管', '热镀锌方矩管', 7103, NULL, NULL, NULL, 0, 60, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700599, 7005, '其他品名', '#7005', 7105, NULL, NULL, NULL, 1, 9990, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700601, 7006, 'H 型钢', 'H 型钢', 7104, NULL, 'NEG_TOLERANCE', NULL, 0, 10, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700602, 7006, '工字钢', '工字钢', 7104, NULL, 'KG', 'PER_METER', 0, 20, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700603, 7006, '槽钢', '槽钢', 7104, NULL, 'KG', 'PER_METER', 0, 30, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700604, 7006, '角钢', '角钢', 7104, NULL, 'KG', 'PER_METER', 0, 40, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700699, 7006, '其他品名', '#7006', 7105, NULL, NULL, NULL, 1, 9990, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700701, 7007, '碳结钢', '碳结钢', 7105, NULL, NULL, NULL, 0, 10, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700702, 7007, '合结钢', '合结钢', 7105, NULL, NULL, NULL, 0, 20, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700703, 7007, '轴承钢', '轴承钢', 7105, NULL, NULL, NULL, 0, 30, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700704, 7007, '齿轮钢', '齿轮钢', 7105, NULL, NULL, NULL, 0, 40, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700799, 7007, '其他品名', '#7007', 7105, NULL, NULL, NULL, 1, 9990, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700801, 7008, '不锈钢冷轧卷板', '不锈钢冷轧卷板', 7105, NULL, NULL, NULL, 0, 10, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700802, 7008, '不锈钢热轧卷板', '不锈钢热轧卷板', 7105, NULL, NULL, NULL, 0, 20, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700899, 7008, '其他品名', '#7008', 7105, NULL, NULL, NULL, 1, 9990, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700901, 7009, '钢筋连接套筒', '钢筋连接套筒', 7105, '个', NULL, NULL, 0, 10, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700902, 7009, '脚手架扣件', '脚手架扣件', 7105, '套', NULL, NULL, 0, 20, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700903, 7009, '法兰', '法兰', 7105, '片', NULL, NULL, 0, 30, 'ENABLED', 0, 0, NOW(3), 0, NOW(3)),
    (700999, 7009, '其他品名', '#7009', 7105, NULL, NULL, NULL, 1, 9990, 'ENABLED', 0, 0, NOW(3), 0, NOW(3));

INSERT INTO md_product_config (product_id, std_depth, updated_by, updated_at) VALUES
    (700101, 4, 0, NOW(3)),
    (700102, 4, 0, NOW(3)),
    (700103, 4, 0, NOW(3)),
    (700199, 1, 0, NOW(3)),
    (700201, 4, 0, NOW(3)),
    (700202, 4, 0, NOW(3)),
    (700299, 1, 0, NOW(3)),
    (700301, 4, 0, NOW(3)),
    (700302, 4, 0, NOW(3)),
    (700399, 1, 0, NOW(3)),
    (700401, 3, 0, NOW(3)),
    (700402, 3, 0, NOW(3)),
    (700403, 3, 0, NOW(3)),
    (700499, 1, 0, NOW(3)),
    (700501, 4, 0, NOW(3)),
    (700502, 4, 0, NOW(3)),
    (700503, 4, 0, NOW(3)),
    (700504, 4, 0, NOW(3)),
    (700505, 4, 0, NOW(3)),
    (700506, 4, 0, NOW(3)),
    (700599, 1, 0, NOW(3)),
    (700601, 4, 0, NOW(3)),
    (700602, 4, 0, NOW(3)),
    (700603, 4, 0, NOW(3)),
    (700604, 4, 0, NOW(3)),
    (700699, 1, 0, NOW(3)),
    (700701, 3, 0, NOW(3)),
    (700702, 3, 0, NOW(3)),
    (700703, 3, 0, NOW(3)),
    (700704, 3, 0, NOW(3)),
    (700799, 1, 0, NOW(3)),
    (700801, 2, 0, NOW(3)),
    (700802, 2, 0, NOW(3)),
    (700899, 1, 0, NOW(3)),
    (700901, 4, 0, NOW(3)),
    (700902, 4, 0, NOW(3)),
    (700903, 4, 0, NOW(3)),
    (700999, 1, 0, NOW(3));

INSERT INTO md_product_unit_conv (conv_id, product_id, upload_unit, factor, created_by, created_at) VALUES
    (7009011, 700901, '只', 1, 0, NOW(3)),
    (7009012, 700901, '枚', 1, 0, NOW(3)),
    (7009031, 700903, '块', 1, 0, NOW(3));

INSERT INTO md_product_compat (compat_id, product_id, material_code, verdict, spec_range, handling, created_by, created_at) VALUES
    (70010101, 700101, 'HRB400E', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70010102, 700101, 'HRB500E', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70010201, 700102, 'HRB400E', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70010301, 700103, 'HPB300', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70010302, 700103, 'Q195', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70020101, 700201, 'Q235B', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70020102, 700201, 'Q355B', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70020103, 700201, 'SPHC', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70020201, 700202, 'Q195', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70020202, 700202, 'Q235B', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70030101, 700301, 'Q235B', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70030201, 700302, 'Q355B', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70030202, 700302, 'Q390B', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70040101, 700401, 'DC01', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70040102, 700401, 'SPCC', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70040201, 700402, 'DX51D+Z', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70040202, 700402, 'SGCC', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70040301, 700403, 'TDC51D+Z', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70050101, 700501, 'Q195', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70050102, 700501, 'Q235B', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70050201, 700502, 'Q235B', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70050301, 700503, '20#', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70050302, 700503, '45#', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70050303, 700503, 'Q355B', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70050401, 700504, 'Q235B', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70050501, 700505, 'Q235B', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70050601, 700506, 'Q235B', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70060101, 700601, 'Q235B', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70060102, 700601, 'Q355B', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70060201, 700602, 'Q235B', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70060301, 700603, 'Q235B', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70060401, 700604, 'Q235B', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70060402, 700604, 'Q355B', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70070101, 700701, '45#', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70070102, 700701, '20#', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70070201, 700702, '40Cr', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70070202, 700702, '42CrMo', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70070301, 700703, 'GCr15', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70070401, 700704, '20CrMnTi', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70080101, 700801, '304', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70080102, 700801, '201', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70080103, 700801, '316L', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70080201, 700802, '304', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70090101, 700901, '45#', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70090201, 700902, 'KTH330-08', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70090301, 700903, 'Q235B', 'LEGAL', NULL, 'NONE', 0, NOW(3)),
    (70090302, 700903, '20#', 'LEGAL', NULL, 'NONE', 0, NOW(3));
