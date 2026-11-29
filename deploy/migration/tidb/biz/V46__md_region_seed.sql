-- 行政区划的初始数据：省级和地级（T-M1-04）。
-- 来源：开发时凭记忆整理的国家标准行政区划代码（GB/T 2260 的省级、地级代码），没有对照官方文件核对过，
-- 所以这一批在 md_region_sync 里记成 origin = SEED。上线前要用官方清单走一遍“同步行政区划”校正：
-- 代码不变，名称和上级按官方清单改；官方清单里没有的代码只停用、不删除。
-- 一共 376 行：省级 34 个；地级 333 个（地级市 293、地区 7、自治州 30、盟 3）；
-- 另有 9 个不是地级行政区、只为了把县级挂到省下面而设的地级一层的节点：
--   四个直辖市的“市辖区”（110100、120100、310100、500100）和重庆市的“县”（500200）；
--   省或自治区直辖的县级行政区划（419000、429000、469000、659000），这四个代码出自统计用区划代码。
-- 县级没有放：凭记忆写不准，等官方清单同步进来。台湾省、香港、澳门只有省级一行，没有地级。
INSERT INTO md_region_sync (sync_id, sync_seq, version, origin, source_note, added_count, renamed_count, moved_count, disabled_count, reenabled_count, operator_id, operator_name, applied_at) VALUES
    (1, 1, '初始数据', 'SEED', '开发时凭记忆整理的省级、地级代码，没有对照官方文件核对过；县级没有放', 376, 0, 0, 0, 0, 0, '系统', NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('110000', '北京市', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('110100', '市辖区', 2, '110000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('120000', '天津市', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('120100', '市辖区', 2, '120000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('130000', '河北省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('130100', '石家庄市', 2, '130000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('130200', '唐山市', 2, '130000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('130300', '秦皇岛市', 2, '130000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('130400', '邯郸市', 2, '130000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('130500', '邢台市', 2, '130000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('130600', '保定市', 2, '130000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('130700', '张家口市', 2, '130000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('130800', '承德市', 2, '130000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('130900', '沧州市', 2, '130000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('131000', '廊坊市', 2, '130000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('131100', '衡水市', 2, '130000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('140000', '山西省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('140100', '太原市', 2, '140000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('140200', '大同市', 2, '140000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('140300', '阳泉市', 2, '140000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('140400', '长治市', 2, '140000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('140500', '晋城市', 2, '140000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('140600', '朔州市', 2, '140000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('140700', '晋中市', 2, '140000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('140800', '运城市', 2, '140000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('140900', '忻州市', 2, '140000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('141000', '临汾市', 2, '140000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('141100', '吕梁市', 2, '140000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('150000', '内蒙古自治区', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('150100', '呼和浩特市', 2, '150000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('150200', '包头市', 2, '150000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('150300', '乌海市', 2, '150000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('150400', '赤峰市', 2, '150000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('150500', '通辽市', 2, '150000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('150600', '鄂尔多斯市', 2, '150000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('150700', '呼伦贝尔市', 2, '150000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('150800', '巴彦淖尔市', 2, '150000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('150900', '乌兰察布市', 2, '150000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('152200', '兴安盟', 2, '150000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('152500', '锡林郭勒盟', 2, '150000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('152900', '阿拉善盟', 2, '150000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('210000', '辽宁省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('210100', '沈阳市', 2, '210000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('210200', '大连市', 2, '210000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('210300', '鞍山市', 2, '210000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('210400', '抚顺市', 2, '210000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('210500', '本溪市', 2, '210000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('210600', '丹东市', 2, '210000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('210700', '锦州市', 2, '210000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('210800', '营口市', 2, '210000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('210900', '阜新市', 2, '210000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('211000', '辽阳市', 2, '210000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('211100', '盘锦市', 2, '210000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('211200', '铁岭市', 2, '210000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('211300', '朝阳市', 2, '210000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('211400', '葫芦岛市', 2, '210000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('220000', '吉林省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('220100', '长春市', 2, '220000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('220200', '吉林市', 2, '220000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('220300', '四平市', 2, '220000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('220400', '辽源市', 2, '220000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('220500', '通化市', 2, '220000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('220600', '白山市', 2, '220000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('220700', '松原市', 2, '220000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('220800', '白城市', 2, '220000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('222400', '延边朝鲜族自治州', 2, '220000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('230000', '黑龙江省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('230100', '哈尔滨市', 2, '230000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('230200', '齐齐哈尔市', 2, '230000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('230300', '鸡西市', 2, '230000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('230400', '鹤岗市', 2, '230000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('230500', '双鸭山市', 2, '230000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('230600', '大庆市', 2, '230000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('230700', '伊春市', 2, '230000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('230800', '佳木斯市', 2, '230000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('230900', '七台河市', 2, '230000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('231000', '牡丹江市', 2, '230000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('231100', '黑河市', 2, '230000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('231200', '绥化市', 2, '230000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('232700', '大兴安岭地区', 2, '230000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('310000', '上海市', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('310100', '市辖区', 2, '310000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('320000', '江苏省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('320100', '南京市', 2, '320000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('320200', '无锡市', 2, '320000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('320300', '徐州市', 2, '320000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('320400', '常州市', 2, '320000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('320500', '苏州市', 2, '320000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('320600', '南通市', 2, '320000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('320700', '连云港市', 2, '320000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('320800', '淮安市', 2, '320000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('320900', '盐城市', 2, '320000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('321000', '扬州市', 2, '320000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('321100', '镇江市', 2, '320000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('321200', '泰州市', 2, '320000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('321300', '宿迁市', 2, '320000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('330000', '浙江省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('330100', '杭州市', 2, '330000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('330200', '宁波市', 2, '330000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('330300', '温州市', 2, '330000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('330400', '嘉兴市', 2, '330000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('330500', '湖州市', 2, '330000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('330600', '绍兴市', 2, '330000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('330700', '金华市', 2, '330000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('330800', '衢州市', 2, '330000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('330900', '舟山市', 2, '330000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('331000', '台州市', 2, '330000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('331100', '丽水市', 2, '330000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('340000', '安徽省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('340100', '合肥市', 2, '340000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('340200', '芜湖市', 2, '340000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('340300', '蚌埠市', 2, '340000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('340400', '淮南市', 2, '340000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('340500', '马鞍山市', 2, '340000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('340600', '淮北市', 2, '340000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('340700', '铜陵市', 2, '340000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('340800', '安庆市', 2, '340000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('341000', '黄山市', 2, '340000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('341100', '滁州市', 2, '340000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('341200', '阜阳市', 2, '340000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('341300', '宿州市', 2, '340000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('341500', '六安市', 2, '340000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('341600', '亳州市', 2, '340000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('341700', '池州市', 2, '340000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('341800', '宣城市', 2, '340000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('350000', '福建省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('350100', '福州市', 2, '350000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('350200', '厦门市', 2, '350000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('350300', '莆田市', 2, '350000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('350400', '三明市', 2, '350000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('350500', '泉州市', 2, '350000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('350600', '漳州市', 2, '350000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('350700', '南平市', 2, '350000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('350800', '龙岩市', 2, '350000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('350900', '宁德市', 2, '350000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('360000', '江西省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('360100', '南昌市', 2, '360000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('360200', '景德镇市', 2, '360000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('360300', '萍乡市', 2, '360000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('360400', '九江市', 2, '360000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('360500', '新余市', 2, '360000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('360600', '鹰潭市', 2, '360000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('360700', '赣州市', 2, '360000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('360800', '吉安市', 2, '360000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('360900', '宜春市', 2, '360000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('361000', '抚州市', 2, '360000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('361100', '上饶市', 2, '360000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('370000', '山东省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('370100', '济南市', 2, '370000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('370200', '青岛市', 2, '370000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('370300', '淄博市', 2, '370000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('370400', '枣庄市', 2, '370000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('370500', '东营市', 2, '370000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('370600', '烟台市', 2, '370000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('370700', '潍坊市', 2, '370000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('370800', '济宁市', 2, '370000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('370900', '泰安市', 2, '370000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('371000', '威海市', 2, '370000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('371100', '日照市', 2, '370000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('371300', '临沂市', 2, '370000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('371400', '德州市', 2, '370000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('371500', '聊城市', 2, '370000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('371600', '滨州市', 2, '370000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('371700', '菏泽市', 2, '370000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('410000', '河南省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('410100', '郑州市', 2, '410000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('410200', '开封市', 2, '410000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('410300', '洛阳市', 2, '410000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('410400', '平顶山市', 2, '410000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('410500', '安阳市', 2, '410000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('410600', '鹤壁市', 2, '410000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('410700', '新乡市', 2, '410000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('410800', '焦作市', 2, '410000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('410900', '濮阳市', 2, '410000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('411000', '许昌市', 2, '410000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('411100', '漯河市', 2, '410000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('411200', '三门峡市', 2, '410000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('411300', '南阳市', 2, '410000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('411400', '商丘市', 2, '410000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('411500', '信阳市', 2, '410000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('411600', '周口市', 2, '410000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('411700', '驻马店市', 2, '410000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('419000', '省直辖县级行政区划', 2, '410000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('420000', '湖北省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('420100', '武汉市', 2, '420000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('420200', '黄石市', 2, '420000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('420300', '十堰市', 2, '420000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('420500', '宜昌市', 2, '420000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('420600', '襄阳市', 2, '420000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('420700', '鄂州市', 2, '420000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('420800', '荆门市', 2, '420000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('420900', '孝感市', 2, '420000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('421000', '荆州市', 2, '420000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('421100', '黄冈市', 2, '420000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('421200', '咸宁市', 2, '420000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('421300', '随州市', 2, '420000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('422800', '恩施土家族苗族自治州', 2, '420000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('429000', '省直辖县级行政区划', 2, '420000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('430000', '湖南省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('430100', '长沙市', 2, '430000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('430200', '株洲市', 2, '430000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('430300', '湘潭市', 2, '430000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('430400', '衡阳市', 2, '430000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('430500', '邵阳市', 2, '430000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('430600', '岳阳市', 2, '430000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('430700', '常德市', 2, '430000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('430800', '张家界市', 2, '430000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('430900', '益阳市', 2, '430000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('431000', '郴州市', 2, '430000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('431100', '永州市', 2, '430000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('431200', '怀化市', 2, '430000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('431300', '娄底市', 2, '430000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('433100', '湘西土家族苗族自治州', 2, '430000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('440000', '广东省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('440100', '广州市', 2, '440000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('440200', '韶关市', 2, '440000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('440300', '深圳市', 2, '440000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('440400', '珠海市', 2, '440000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('440500', '汕头市', 2, '440000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('440600', '佛山市', 2, '440000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('440700', '江门市', 2, '440000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('440800', '湛江市', 2, '440000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('440900', '茂名市', 2, '440000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('441200', '肇庆市', 2, '440000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('441300', '惠州市', 2, '440000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('441400', '梅州市', 2, '440000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('441500', '汕尾市', 2, '440000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('441600', '河源市', 2, '440000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('441700', '阳江市', 2, '440000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('441800', '清远市', 2, '440000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('441900', '东莞市', 2, '440000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('442000', '中山市', 2, '440000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('445100', '潮州市', 2, '440000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('445200', '揭阳市', 2, '440000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('445300', '云浮市', 2, '440000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('450000', '广西壮族自治区', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('450100', '南宁市', 2, '450000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('450200', '柳州市', 2, '450000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('450300', '桂林市', 2, '450000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('450400', '梧州市', 2, '450000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('450500', '北海市', 2, '450000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('450600', '防城港市', 2, '450000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('450700', '钦州市', 2, '450000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('450800', '贵港市', 2, '450000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('450900', '玉林市', 2, '450000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('451000', '百色市', 2, '450000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('451100', '贺州市', 2, '450000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('451200', '河池市', 2, '450000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('451300', '来宾市', 2, '450000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('451400', '崇左市', 2, '450000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('460000', '海南省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('460100', '海口市', 2, '460000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('460200', '三亚市', 2, '460000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('460300', '三沙市', 2, '460000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('460400', '儋州市', 2, '460000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('469000', '省直辖县级行政区划', 2, '460000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('500000', '重庆市', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('500100', '市辖区', 2, '500000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('500200', '县', 2, '500000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('510000', '四川省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('510100', '成都市', 2, '510000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('510300', '自贡市', 2, '510000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('510400', '攀枝花市', 2, '510000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('510500', '泸州市', 2, '510000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('510600', '德阳市', 2, '510000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('510700', '绵阳市', 2, '510000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('510800', '广元市', 2, '510000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('510900', '遂宁市', 2, '510000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('511000', '内江市', 2, '510000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('511100', '乐山市', 2, '510000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('511300', '南充市', 2, '510000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('511400', '眉山市', 2, '510000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('511500', '宜宾市', 2, '510000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('511600', '广安市', 2, '510000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('511700', '达州市', 2, '510000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('511800', '雅安市', 2, '510000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('511900', '巴中市', 2, '510000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('512000', '资阳市', 2, '510000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('513200', '阿坝藏族羌族自治州', 2, '510000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('513300', '甘孜藏族自治州', 2, '510000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('513400', '凉山彝族自治州', 2, '510000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('520000', '贵州省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('520100', '贵阳市', 2, '520000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('520200', '六盘水市', 2, '520000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('520300', '遵义市', 2, '520000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('520400', '安顺市', 2, '520000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('520500', '毕节市', 2, '520000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('520600', '铜仁市', 2, '520000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('522300', '黔西南布依族苗族自治州', 2, '520000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('522600', '黔东南苗族侗族自治州', 2, '520000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('522700', '黔南布依族苗族自治州', 2, '520000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('530000', '云南省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('530100', '昆明市', 2, '530000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('530300', '曲靖市', 2, '530000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('530400', '玉溪市', 2, '530000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('530500', '保山市', 2, '530000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('530600', '昭通市', 2, '530000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('530700', '丽江市', 2, '530000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('530800', '普洱市', 2, '530000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('530900', '临沧市', 2, '530000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('532300', '楚雄彝族自治州', 2, '530000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('532500', '红河哈尼族彝族自治州', 2, '530000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('532600', '文山壮族苗族自治州', 2, '530000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('532800', '西双版纳傣族自治州', 2, '530000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('532900', '大理白族自治州', 2, '530000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('533100', '德宏傣族景颇族自治州', 2, '530000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('533300', '怒江傈僳族自治州', 2, '530000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('533400', '迪庆藏族自治州', 2, '530000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('540000', '西藏自治区', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('540100', '拉萨市', 2, '540000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('540200', '日喀则市', 2, '540000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('540300', '昌都市', 2, '540000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('540400', '林芝市', 2, '540000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('540500', '山南市', 2, '540000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('540600', '那曲市', 2, '540000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('542500', '阿里地区', 2, '540000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('610000', '陕西省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('610100', '西安市', 2, '610000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('610200', '铜川市', 2, '610000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('610300', '宝鸡市', 2, '610000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('610400', '咸阳市', 2, '610000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('610500', '渭南市', 2, '610000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('610600', '延安市', 2, '610000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('610700', '汉中市', 2, '610000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('610800', '榆林市', 2, '610000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('610900', '安康市', 2, '610000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('611000', '商洛市', 2, '610000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('620000', '甘肃省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('620100', '兰州市', 2, '620000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('620200', '嘉峪关市', 2, '620000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('620300', '金昌市', 2, '620000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('620400', '白银市', 2, '620000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('620500', '天水市', 2, '620000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('620600', '武威市', 2, '620000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('620700', '张掖市', 2, '620000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('620800', '平凉市', 2, '620000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('620900', '酒泉市', 2, '620000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('621000', '庆阳市', 2, '620000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('621100', '定西市', 2, '620000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('621200', '陇南市', 2, '620000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('622900', '临夏回族自治州', 2, '620000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('623000', '甘南藏族自治州', 2, '620000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('630000', '青海省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('630100', '西宁市', 2, '630000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('630200', '海东市', 2, '630000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('632200', '海北藏族自治州', 2, '630000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('632300', '黄南藏族自治州', 2, '630000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('632500', '海南藏族自治州', 2, '630000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('632600', '果洛藏族自治州', 2, '630000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('632700', '玉树藏族自治州', 2, '630000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('632800', '海西蒙古族藏族自治州', 2, '630000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('640000', '宁夏回族自治区', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('640100', '银川市', 2, '640000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('640200', '石嘴山市', 2, '640000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('640300', '吴忠市', 2, '640000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('640400', '固原市', 2, '640000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('640500', '中卫市', 2, '640000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('650000', '新疆维吾尔自治区', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('650100', '乌鲁木齐市', 2, '650000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('650200', '克拉玛依市', 2, '650000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('650400', '吐鲁番市', 2, '650000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('650500', '哈密市', 2, '650000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('652300', '昌吉回族自治州', 2, '650000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('652700', '博尔塔拉蒙古自治州', 2, '650000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('652800', '巴音郭楞蒙古自治州', 2, '650000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('652900', '阿克苏地区', 2, '650000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('653000', '克孜勒苏柯尔克孜自治州', 2, '650000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('653100', '喀什地区', 2, '650000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('653200', '和田地区', 2, '650000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('654000', '伊犁哈萨克自治州', 2, '650000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('654200', '塔城地区', 2, '650000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('654300', '阿勒泰地区', 2, '650000', 'ENABLED', NULL, 1, NOW(3), NOW(3)),
    ('659000', '自治区直辖县级行政区划', 2, '650000', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('710000', '台湾省', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('810000', '香港特别行政区', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3));

INSERT INTO md_region (region_code, name, level, parent_code, status, successor_code, sync_id, created_at, updated_at) VALUES
    ('820000', '澳门特别行政区', 1, '', 'ENABLED', NULL, 1, NOW(3), NOW(3));
