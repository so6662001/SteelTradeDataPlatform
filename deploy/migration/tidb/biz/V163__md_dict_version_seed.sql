-- 九种字典的初始版本（T-M1-05）：序号 1，版本号 2026.11.01。之后只由主数据变更生效时往上加。
INSERT INTO md_dict_version (dict_type, version_seq, version_label, change_ref, changed_at) VALUES
    ('category', 1, '2026.11.01', NULL, '2026-11-01 00:00:00.000'),
    ('material', 1, '2026.11.01', NULL, '2026-11-01 00:00:00.000'),
    ('mill', 1, '2026.11.01', NULL, '2026-11-01 00:00:00.000'),
    ('region', 1, '2026.11.01', NULL, '2026-11-01 00:00:00.000'),
    ('enum', 1, '2026.11.01', NULL, '2026-11-01 00:00:00.000'),
    ('dimension-templates', 1, '2026.11.01', NULL, '2026-11-01 00:00:00.000'),
    ('bands', 1, '2026.11.01', NULL, '2026-11-01 00:00:00.000'),
    ('units', 1, '2026.11.01', NULL, '2026-11-01 00:00:00.000'),
    ('dimension-values', 1, '2026.11.01', NULL, '2026-11-01 00:00:00.000');

INSERT INTO md_dict_version_log (dict_type, version_seq, version_label, change_ref, changed_at)
SELECT dict_type, version_seq, version_label, change_ref, changed_at FROM md_dict_version;
