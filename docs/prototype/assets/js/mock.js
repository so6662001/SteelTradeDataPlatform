/* 钢贸上下游数据平台 · 原型模拟数据。所有企业名称、数值均为虚构，仅用于演示。 */
(function () {
  const rngOf = (seed) => {
    let a = seed >>> 0;
    return () => {
      a = (a + 0x6d2b79f5) >>> 0;
      let t = a;
      t = Math.imul(t ^ (t >>> 15), t | 1);
      t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
  };
  const hash = (s) => { let h = 2166136261; for (let i = 0; i < s.length; i++) { h ^= s.charCodeAt(i); h = Math.imul(h, 16777619); } return h >>> 0; };

  const TODAY = '2026-11-24';
  const DATA_DATE = '2026-11-23';

  /* ---------------- 品类树：大类 → 品名 →（材质、规格段、参考含税价 元/吨） */
  const categories = [
    { name: '建筑钢材', depth: 'L4', geo: '市', time: '日', share: 0.37, products: [
      { name: '螺纹钢', share: 0.68, materials: ['HRB400E', 'HRB500E'], bands: ['Φ12–14', 'Φ16–25', 'Φ28–40'], bandShare: [0.2, 0.62, 0.18], price: 3420, attrs: '直径、长度' },
      { name: '盘螺', share: 0.2, materials: ['HRB400E'], bands: ['Φ6–8', 'Φ10–12'], bandShare: [0.55, 0.45], price: 3630, attrs: '直径' },
      { name: '高线', share: 0.12, materials: ['HPB300', 'Q195'], bands: ['Φ6.5', 'Φ8–10'], bandShare: [0.4, 0.6], price: 3590, attrs: '直径' } ] },
    { name: '热轧板卷', depth: 'L4', geo: '市', time: '日', share: 0.21, products: [
      { name: '热轧卷板', share: 0.84, materials: ['Q235B', 'Q355B', 'SPHC'], bands: ['1.5–3.0mm', '3.0–6.0mm', '6.0–12.0mm', '12.0mm 以上'], bandShare: [0.18, 0.46, 0.28, 0.08], price: 3560, attrs: '厚度、宽度' },
      { name: '热轧带钢', share: 0.16, materials: ['Q195', 'Q235B'], bands: ['2.0–4.0mm', '4.0mm 以上'], bandShare: [0.7, 0.3], price: 3480, attrs: '厚度、宽度' } ] },
    { name: '中厚板', depth: 'L4', geo: '市', time: '日', share: 0.1, products: [
      { name: '普碳中厚板', share: 0.58, materials: ['Q235B'], bands: ['8–20mm', '20–40mm', '40mm 以上'], bandShare: [0.56, 0.32, 0.12], price: 3680, attrs: '厚度、宽度、长度' },
      { name: '低合金中厚板', share: 0.42, materials: ['Q355B', 'Q390B'], bands: ['8–20mm', '20–40mm', '40mm 以上'], bandShare: [0.5, 0.34, 0.16], price: 3870, attrs: '厚度、宽度、长度' } ] },
    { name: '冷轧及涂镀', depth: 'L3', geo: '市', time: '日', share: 0.09, products: [
      { name: '冷轧卷板', share: 0.45, materials: ['DC01', 'SPCC'], bands: ['0.3–0.5mm', '0.5–1.0mm', '1.0–2.0mm'], bandShare: [0.15, 0.5, 0.35], price: 4180, attrs: '厚度、宽度' },
      { name: '镀锌板卷', share: 0.4, materials: ['DX51D+Z', 'SGCC'], bands: ['0.4–0.8mm', '0.8–1.5mm', '1.5mm 以上'], bandShare: [0.4, 0.45, 0.15], price: 4390, attrs: '厚度、宽度、锌层' },
      { name: '彩涂板卷', share: 0.15, materials: ['TDC51D+Z'], bands: ['0.3–0.5mm', '0.5mm 以上'], bandShare: [0.6, 0.4], price: 5650, attrs: '厚度、宽度、涂层' } ] },
    { name: '管材', depth: 'L4', geo: '市', time: '日', share: 0.08, products: [
      { name: '焊管', share: 0.3, materials: ['Q195', 'Q235B'], bands: ['DN15–50', 'DN65–150', 'DN200 以上'], bandShare: [0.45, 0.4, 0.15], price: 3790, attrs: '外径、壁厚' },
      { name: '镀锌管', share: 0.18, materials: ['Q235B'], bands: ['DN15–50', 'DN65–150'], bandShare: [0.6, 0.4], price: 4480, attrs: '外径、壁厚' },
      { name: '无缝管', share: 0.2, materials: ['20#', '45#', 'Q355B'], bands: ['Φ57 以下', 'Φ57–159', 'Φ159 以上'], bandShare: [0.25, 0.5, 0.25], price: 4620, attrs: '外径、壁厚' },
      { name: '方矩管', share: 0.16, materials: ['Q235B'], bands: ['边长 100 以下', '边长 100 以上'], bandShare: [0.6, 0.4], price: 3760, attrs: '边长、壁厚' },
      { name: '镀锌带方矩管', share: 0.09, materials: ['Q235B'], bands: ['边长 100 以下', '边长 100 以上'], bandShare: [0.7, 0.3], price: 4120, attrs: '边长、壁厚' },
      { name: '热镀锌方矩管', share: 0.07, materials: ['Q235B'], bands: ['边长 100 以下', '边长 100 以上'], bandShare: [0.55, 0.45], price: 4560, attrs: '边长、壁厚' } ] },
    { name: '型钢', depth: 'L4', geo: '市', time: '日', share: 0.07, products: [
      { name: 'H 型钢', share: 0.46, materials: ['Q235B', 'Q355B'], bands: ['HW 系列', 'HM 系列', 'HN 系列'], bandShare: [0.3, 0.25, 0.45], price: 3520, attrs: '型号' },
      { name: '工字钢', share: 0.18, materials: ['Q235B'], bands: ['10#–25#', '28#–63#'], bandShare: [0.6, 0.4], price: 3610, attrs: '型号' },
      { name: '槽钢', share: 0.18, materials: ['Q235B'], bands: ['5#–16#', '18#–40#'], bandShare: [0.65, 0.35], price: 3600, attrs: '型号' },
      { name: '角钢', share: 0.18, materials: ['Q235B', 'Q355B'], bands: ['边宽 75 以下', '边宽 80 以上'], bandShare: [0.6, 0.4], price: 3640, attrs: '型号' } ] },
    { name: '优特钢', depth: 'L3', geo: '省', time: '旬', share: 0.06, products: [
      { name: '碳结钢', share: 0.42, materials: ['45#', '20#'], bands: ['Φ16–50', 'Φ55–120', 'Φ130 以上'], bandShare: [0.35, 0.45, 0.2], price: 3890, attrs: '直径' },
      { name: '合结钢', share: 0.3, materials: ['40Cr', '42CrMo'], bands: ['Φ16–50', 'Φ55–120', 'Φ130 以上'], bandShare: [0.3, 0.45, 0.25], price: 4350, attrs: '直径' },
      { name: '轴承钢', share: 0.14, materials: ['GCr15'], bands: ['Φ16–50', 'Φ55 以上'], bandShare: [0.55, 0.45], price: 4720, attrs: '直径' },
      { name: '齿轮钢', share: 0.14, materials: ['20CrMnTi'], bands: ['Φ16–50', 'Φ55 以上'], bandShare: [0.5, 0.5], price: 4480, attrs: '直径' } ] },
    { name: '不锈钢', depth: 'L2', geo: '省', time: '旬', share: 0.02, products: [
      { name: '不锈钢冷轧卷板', share: 0.7, materials: ['304', '201', '316L'], bands: ['0.5–1.0mm', '1.0–2.0mm', '2.0–3.0mm'], bandShare: [0.4, 0.42, 0.18], price: 13450, attrs: '厚度、宽度' },
      { name: '不锈钢热轧卷板', share: 0.3, materials: ['304'], bands: ['3.0–6.0mm', '6.0mm 以上'], bandShare: [0.6, 0.4], price: 12980, attrs: '厚度、宽度' } ] },
  ];

  /* ---------------- 地区：share 为示例数据池内的销量占比，ent 为池内企业数（仅内部用于生成区间） */
  const provinces = [
    { name: '江苏', file: 'jiangsu', region: '华东', share: 0.168, ent: 34, cities: [['苏州市', 0.24, 9], ['无锡市', 0.2, 8], ['南京市', 0.16, 7], ['常州市', 0.11, 6], ['徐州市', 0.09, 5], ['南通市', 0.08, 5], ['扬州市', 0.05, 5], ['连云港市', 0.04, 5], ['宿迁市', 0.03, 2]] },
    { name: '浙江', file: 'zhejiang', region: '华东', share: 0.122, ent: 24, cities: [['杭州市', 0.34, 8], ['宁波市', 0.28, 7], ['绍兴市', 0.14, 5], ['温州市', 0.12, 5], ['嘉兴市', 0.08, 3], ['金华市', 0.04, 2]] },
    { name: '上海', file: 'shanghai', muni: true, region: '华东', share: 0.108, ent: 19, cities: [['上海市', 1, 19]] },
    { name: '山东', file: 'shandong', region: '华东', share: 0.098, ent: 18, cities: [['济南市', 0.3, 6], ['青岛市', 0.26, 6], ['临沂市', 0.2, 5], ['潍坊市', 0.14, 5], ['淄博市', 0.1, 3]] },
    { name: '广东', file: 'guangdong', region: '华南', share: 0.092, ent: 17, cities: [['佛山市', 0.42, 8], ['广州市', 0.3, 6], ['东莞市', 0.16, 5], ['深圳市', 0.12, 4]] },
    { name: '河北', file: 'hebei', region: '华北', share: 0.071, ent: 13, cities: [['唐山市', 0.44, 6], ['石家庄市', 0.3, 5], ['邯郸市', 0.26, 5]] },
    { name: '安徽', file: 'anhui', region: '华东', share: 0.058, ent: 11, cities: [['合肥市', 0.52, 6], ['马鞍山市', 0.3, 5], ['芜湖市', 0.18, 3]] },
    { name: '河南', file: 'henan', region: '华中', share: 0.049, ent: 9, cities: [['郑州市', 0.7, 6], ['洛阳市', 0.3, 3]] },
    { name: '天津', file: 'tianjin', muni: true, region: '华北', share: 0.044, ent: 8, cities: [['天津市', 1, 8]] },
    { name: '湖北', file: 'hubei', region: '华中', share: 0.041, ent: 7, cities: [['武汉市', 1, 7]] },
    { name: '福建', file: 'fujian', region: '华东', share: 0.036, ent: 7, cities: [['福州市', 0.55, 5], ['厦门市', 0.45, 3]] },
    { name: '四川', file: 'sichuan', region: '西南', share: 0.031, ent: 6, cities: [['成都市', 1, 6]] },
    { name: '湖南', file: 'hunan', region: '华中', share: 0.026, ent: 5, cities: [['长沙市', 1, 5]] },
    { name: '陕西', file: 'shanxi1', region: '西北', share: 0.021, ent: 5, cities: [['西安市', 1, 5]] },
    { name: '辽宁', file: 'liaoning', region: '东北', share: 0.014, ent: 5, cities: [['沈阳市', 0.6, 3], ['大连市', 0.4, 2]] },
    { name: '江西', file: 'jiangxi', region: '华东', share: 0.009, ent: 4, cities: [['南昌市', 1, 4]] },
    { name: '重庆', file: 'chongqing', muni: true, region: '西南', share: 0.007, ent: 3, cities: [['重庆市', 1, 3]] },
    { name: '甘肃', file: 'gansu', region: '西北', share: 0.005, ent: 2, cities: [['兰州市', 1, 2]] },
  ];
  const allProvinceNames = ['北京', '天津', '河北', '山西', '内蒙古', '辽宁', '吉林', '黑龙江', '上海', '江苏', '浙江', '安徽', '福建', '江西', '山东', '河南', '湖北', '湖南', '广东', '广西', '海南', '重庆', '四川', '贵州', '云南', '西藏', '陕西', '甘肃', '青海', '宁夏', '新疆', '台湾', '香港', '澳门'];

  /* ---------------- 上游示例：东岳钢铁（虚构） */
  const POOL = { total: 186, active: 183, frozen: 2, paused: 1 };
  /* 环比、同比由 kpiOf 按每日序列计算，这里只放三个基础量 */
  const KPI = { sales: 86420, stock: 1268350, avg7: 81930, days: 15.5 };
  const BRAND = { name: '东岳', sales: 21870, share: 25.3, stock: 286400, days: 13.9 };

  /* 近 n 日销量 / 库存序列（周末走低） */
  const dailySeries = (n, base, seed, opts) => {
    opts = opts || {};
    const r = rngOf(seed);
    const end = new Date(DATA_DATE + 'T00:00:00');
    const out = [];
    for (let i = n - 1; i >= 0; i--) {
      const d = new Date(end); d.setDate(d.getDate() - i);
      const wd = d.getDay();
      const wk = wd === 0 ? 0.62 : wd === 6 ? 0.78 : 1.06;
      const trend = 1 + (opts.trend || 0) * ((n - i) / n);
      out.push({ date: d, label: (d.getMonth() + 1) + '-' + String(d.getDate()).padStart(2, '0'), v: Math.round(base * wk * trend * (0.93 + r() * 0.14)) });
    }
    return out;
  };
  const stockSeries = (n, endVal, seed, drift) => {
    const r = rngOf(seed);
    const out = []; let v = endVal;
    for (let i = 0; i < n; i++) { out.unshift(Math.round(v)); v = v * (1 + (drift || 0.002) + (r() - 0.5) * 0.008); }
    return out;
  };

  /* ---------------- 下游企业生成（虚构名称） */
  const SHOP = ['恒运', '鑫盛', '瑞丰', '华昌', '永泰', '金汇', '同创', '宏达', '顺通', '广源', '嘉禾', '万隆', '正阳', '天润', '久隆', '联众', '佳合', '博远', '裕丰', '兴盛', '东方', '中泰', '海纳', '锦程', '百川', '启航', '国联', '长风', '盛达', '汇通', '鼎力', '安信', '宝源', '协力', '荣昌', '泰和', '志诚', '双赢', '凯达', '明辉'];
  const SUFFIX = ['钢铁贸易有限公司', '物资有限公司', '金属材料有限公司', '钢铁有限公司', '供应链管理有限公司', '实业有限公司', '物贸有限公司'];
  const SCALE = ['5 万吨以下', '5–20 万吨', '20–50 万吨', '50–100 万吨', '100 万吨以上'];
  const MAIN_CAT = ['建筑钢材', '建筑钢材', '建筑钢材', '热轧板卷', '热轧板卷', '中厚板', '冷轧及涂镀', '管材', '型钢', '优特钢', '不锈钢', '综合'];
  const CAT_ABBR = { 建筑钢材: '建材', 热轧板卷: '热卷', 中厚板: '中板', 冷轧及涂镀: '冷镀', 管材: '管材', 型钢: '型钢', 优特钢: '优特', 不锈钢: '不锈', 综合: '综合', 配套辅材: '辅材' };
  const MILLS = ['东岳钢铁', '金江钢铁', '海川特钢', '云岭钢铁', '北辰钢铁', '瀚阳钢铁', '昆仑钢铁', '南粤钢铁', '中洲钢铁', '汉江钢铁'];
  const COVER = ['全量上传', '全量上传', '全量上传', '部分上传：仅主营大类', '部分上传：指定仓库', '部分上传：指定品牌'];
  /* 经营大类（V0.11，DN-129）：企业在画像里申报的、可多选的大类，标出其中的主营。由企业自主申报，不来自上传数据。
     示例按企业名称确定性生成，不占用随机序列（保持各页的示例企业不变）。原“主营大类”为“综合”的企业，申报多个大类。
     scaleNs：非钢材的规模档，按年销售额区间申报（DN-130，档位由运营配置，示例），只有申报了非钢材大类的企业才有。 */
  const NS_CAT_NAME = '配套辅材';
  const SCALE_NS = ['500 万元以下', '500–2000 万元', '2000 万–1 亿元', '1 亿元以上'];
  const DECL_X = { 建筑钢材: ['型钢', '热轧板卷', '管材'], 热轧板卷: ['中厚板', '冷轧及涂镀', '建筑钢材'], 中厚板: ['热轧板卷', '型钢'], 冷轧及涂镀: ['热轧板卷', '中厚板'], 管材: ['型钢', '建筑钢材', '热轧板卷'], 型钢: ['建筑钢材', '管材', '中厚板'], 优特钢: ['型钢', '中厚板', '建筑钢材'], 不锈钢: ['管材', '热轧板卷'] };
  const declOf = (e) => {
    const h = hash(e.name + 'decl'), mix = ['建筑钢材', '热轧板卷', '中厚板', '管材', '型钢'];
    let main = e.cat, cats;
    if (main === '综合') { main = mix[h % 3]; cats = mix.filter((c, i) => c === main || (h >>> (i + 3)) % 3 !== 0); }
    else {
      const x = DECL_X[main], must = main === '冷轧及涂镀' || main === '优特钢';
      cats = [main];
      if (must || h % 20 < 9) cats.push(x[(h >>> 4) % x.length]);
      if (h % 20 < 3) { const y = x[((h >>> 4) + 1) % x.length]; if (cats.indexOf(y) < 0) cats.push(y); }
    }
    cats = [main].concat(cats.filter((c) => c !== main));
    const out = { main, cats };
    if (hash(e.name + 'ns') % 5 === 0) { cats.push(NS_CAT_NAME); out.scaleNs = SCALE_NS[Math.min(3, hash(e.name + 'sn') % 5)]; }
    return out;
  };
  const enterprises = (n, seed) => {
    const r = rngOf(seed || 7);
    const pick = (arr) => arr[Math.floor(r() * arr.length)];
    const flat = [];
    provinces.forEach((p) => p.cities.forEach((c) => { for (let i = 0; i < Math.max(1, Math.round(c[2])); i++) flat.push({ prov: p.name, city: c[0], region: p.region }); }));
    const list = [];
    const used = {};
    for (let i = 0; i < n; i++) {
      const loc = flat[Math.floor(r() * flat.length)];
      const cat = pick(MAIN_CAT);
      let nm;
      do { nm = loc.city.replace(/(市|新区|区)$/, '') + pick(SHOP) + pick(SUFFIX); } while (used[nm]);
      used[nm] = 1;
      const mode = r() < 0.58 ? '实名' : '匿名';
      const sc = r(); const scale = sc < 0.38 ? SCALE[0] : sc < 0.72 ? SCALE[1] : sc < 0.9 ? SCALE[2] : sc < 0.97 ? SCALE[3] : SCALE[4];
      const q = r(); const quality = q < 0.42 ? 'A' : q < 0.82 ? 'B' : 'C';
      const a = r(); const activity = a < 0.8 ? '活跃' : a < 0.95 ? '一般' : '停更';
      const months = 2 + Math.floor(r() * 22);
      const brands = [pick(MILLS)]; if (r() < 0.5) { const b = pick(MILLS); if (b !== brands[0]) brands.push(b); }
      list.push({
        id: 'E' + String(100001 + i), name: nm, mode, anon: loc.region + '·' + CAT_ABBR[cat] + '·A' + String(1000 + Math.floor(r() * 8999)).slice(-4),
        prov: loc.prov, city: loc.city, region: loc.region, cat, scale, quality, activity, months, brands, cover: pick(COVER),
        priceOn: r() < 0.41, grain: r() < 0.66 ? '单据行级' : '按日汇总', related: r() < 0.04,
      });
    }
    list.forEach((e) => { e.display = e.mode === '实名' ? e.name : e.anon; Object.assign(e, declOf(e)); });
    return list;
  };

  /* 计费示例参数（待业务方确定，D-15） */
  const PRICING = {
    base: 400, yearOff: 0.85, quarterOff: 0.95, minQty: 20,
    tiers: [
      { min: 20, max: 49, label: '20–49', off: 1 }, { min: 50, max: 99, label: '50–99', off: 0.95 }, { min: 100, max: 199, label: '100–199', off: 0.9 },
      { min: 200, max: 499, label: '200–499', off: 0.85 }, { min: 500, max: 999, label: '500–999', off: 0.8 }, { min: 1000, max: 1e9, label: '1000+', off: 0.75 }],
  };
  const tierOf = (q) => PRICING.tiers.find((t) => q >= t.min && q <= t.max) || (q < 20 ? null : PRICING.tiers[5]);

  /* 库存拆分：聚合看板与多维查询共用同一套拆分结果，保证同一地区、同一品类在两页的库存一致，且各级合计等于上一级 */
  const split = (total, ws) => {
    const s = ws.reduce((a, b) => a + b, 0);
    if (!s) return ws.map(() => 0);
    const out = ws.map((w) => Math.round(total * w / s));
    out[out.indexOf(Math.max.apply(null, out))] += total - out.reduce((a, b) => a + b, 0);
    return out;
  };
  const stockTree = (total, seed) => {
    const cw = (name) => 0.8 + (hash(name + seed) % 42) / 100;
    const provs = split(total, provinces.map((p) => p.share * (0.78 + (hash(p.name + seed) % 45) / 100)));
    const cats = split(total, categories.map((c) => c.share * cw(c.name)));
    const prods = (c) => split(cats[categories.indexOf(c)], c.products.map((p) => p.share * cw(p.name)));
    return {
      provs, cats, prods,
      prov: (name) => provs[provinces.findIndex((p) => p.name === name)],
      cities: (p) => split(provs[provinces.indexOf(p)], p.cities.map((c) => c[1] * (0.8 + (hash(c[0] + seed) % 40) / 100))),
      leaf: (c, p, names, ws) => split(prods(c)[c.products.indexOf(p)], names.map((n, i) => ws[i] * cw(n))),
    };
  };
  /* ---------------- 销量拆分：聚合看板、多维查询、量价视图共用，保证同一地区、同一品类、同一日期在各页一致 */
  /* 材质权重：单一材质为 1；多材质时首个材质 0.7，其余平分 0.3 */
  const matShare = (p) => p.materials.map((m, i) => (p.materials.length === 1 ? 1 : i === 0 ? 0.7 : 0.3 / (p.materials.length - 1)));
  /* 各省销量占比。流向地为选填字段：只统计已填报流向地的销量（填报覆盖率 DEST_COVER），各省合计小于全口径销量 */
  const DEST_COVER = 0.714;
  const provShares = (mode) => {
    if (mode !== '流向地') return provinces.map((p) => p.share);
    const w = provinces.map((p) => p.share * (0.85 + (hash(p.name + 'd') % 30) / 100));
    const s = w.reduce((a, b) => a + b, 0);
    return w.map((x) => x / s * DEST_COVER);
  };
  /* 本厂品牌在各省的销量份额（与 provinces 顺序一致）：聚合看板“本厂品牌视图”与多维查询的品牌筛选共用 */
  const BRAND_SH = [0.38, 0.31, 0.35, 0.22, 0.08, 0.06, 0.33, 0.12, 0.05, 0.1, 0.16, 0.07, 0.3, 0.2, 0.25, 0.15, 0.1, 0.1];
  const BRAND_F = provinces.reduce((a, p, i) => a + p.share * BRAND_SH[i], 0);
  /* 本厂品牌的贡献企业数：只有经销本厂品牌的企业才计入 */
  const brandN = (n, i) => Math.round(n * (0.25 + BRAND_SH[i] * 1.6));
  /* 销量拆分树。mode：仓库所在地 / 流向地；brand：全部 / 本厂 / 其他；sel：筛选的品名（[{c, p}]），不传为全部品类。
     各级合计严格等于上一级；“其他品牌”= 全部 − 本厂 */
  const salesTree = (total, mode, brand, sel) => {
    const pw = provShares(mode), pwSum = pw.reduce((a, b) => a + b, 0);
    const minus = (a, b) => a.map((v, i) => v - b[i]);
    const pick = (all, own) => (brand === '本厂' ? own : brand === '其他' ? minus(all, own) : all);
    const sum = (a) => a.reduce((x, y) => x + y, 0);
    const catsAll = split(total, categories.map((c) => c.share));
    const ownTot = Math.round(total * BRAND_F), catsOwn = split(ownTot, categories.map((c) => c.share));
    const prodsOf = (cats, c) => split(cats[categories.indexOf(c)], c.products.map((p) => p.share));
    const selOf = (cats) => (sel ? sum(sel.map((s) => prodsOf(cats, s.c)[s.c.products.indexOf(s.p)])) : sum(cats));
    const gAll = selOf(catsAll), gOwn = selOf(catsOwn);
    const provsAll = split(Math.round(gAll * pwSum), pw);
    const provsOwn = mode === '流向地' ? split(Math.round(sum(provsAll.map((v, i) => v * BRAND_SH[i]))), pw.map((w, i) => w * BRAND_SH[i])) : split(gOwn, pw.map((w, i) => w * BRAND_SH[i]));
    const provs = pick(provsAll, provsOwn);
    const cityW = (p) => p.cities.map((c) => c[1]);
    const prods = (c) => pick(prodsOf(catsAll, c), prodsOf(catsOwn, c));
    return {
      provs, total: pick([gAll], [gOwn])[0],
      cats: pick(catsAll, catsOwn), prods,
      prov: (name) => provs[provinces.findIndex((p) => p.name === name)],
      cities: (p) => { const i = provinces.indexOf(p); return pick(split(provsAll[i], cityW(p)), split(provsOwn[i], cityW(p))); },
      leaf: (c, p, ws) => { const j = c.products.indexOf(p); return pick(split(prodsOf(catsAll, c)[j], ws), split(prodsOf(catsOwn, c)[j], ws)); },
    };
  };
  /* 本厂品牌的渠道库存：各省 = 该省库存 × 本厂份额 × 库存偏离系数 */
  const brandStock = (tree, seed) => provinces.map((p, i) => Math.round(tree.provs[i] * BRAND_SH[i] * (0.72 + (hash(p.name + 'b' + seed) % 40) / 100)));
  /* 行合计、列合计都严格相等的整数交叉表：单元格约等于 行合计 × 列合计 ÷ 总计 */
  const split2 = (rowTot, colTot) => {
    const T = rowTot.reduce((a, b) => a + b, 0);
    if (!T) return rowTot.map(() => colTot.map(() => 0));
    const exact = rowTot.map((r) => colTot.map((c) => r * c / T));
    const cell = exact.map((row) => row.map((v) => Math.floor(v)));
    const rr = rowTot.map((r, i) => r - cell[i].reduce((a, b) => a + b, 0));
    const cc = colTot.map((c, j) => c - cell.reduce((a, row) => a + row[j], 0));
    const order = [];
    exact.forEach((row, i) => row.forEach((v, j) => order.push([v - Math.floor(v), i, j])));
    order.sort((a, b) => b[0] - a[0]);
    for (let pass = 0; pass < 3; pass++) order.forEach(([f, i, j]) => { if (rr[i] > 0 && cc[j] > 0) { cell[i][j]++; rr[i]--; cc[j]--; } });
    return cell;
  };
  const ymd = (d) => d.getFullYear() + '-' + String(d.getMonth() + 1).padStart(2, '0') + '-' + String(d.getDate()).padStart(2, '0');
  const WK = (d) => { const wd = d.getDay(); return wd === 0 ? 0.62 : wd === 6 ? 0.78 : 1.06; };
  /* 近 30 日每日销量与日末库存：最后一天等于“昨日销量”，最近 7 日均值等于“近 7 日日均销量”，最后一天库存等于“昨日日末库存” */
  const dailyCache = {};
  const daily = (K, seed) => {
    const key = seed + '|' + K.sales + '|' + K.avg7 + '|' + K.stock;
    if (dailyCache[key]) return dailyCache[key];
    const ds = dailySeries(30, K.avg7 * 1.02, hash('d' + seed), { trend: 0.04 });
    const v = ds.map((d) => d.v), n = v.length; v[n - 1] = K.sales;
    const want = Math.round(K.avg7 * 7) - K.sales, got = v.slice(n - 7, n - 1).reduce((a, b) => a + b, 0);
    let acc = 0; for (let i = n - 7; i < n - 1; i++) { v[i] = Math.round(v[i] * want / got); acc += v[i]; } v[n - 2] += want - acc;
    const st = stockSeries(30, K.stock, hash('s' + seed), 0.0016);
    const out = ds.map((d, i) => ({ date: d.date, key: ymd(d.date), label: d.label, sales: v[i], stock: st[i] }));
    out.byKey = {}; out.forEach((d) => { out.byKey[d.key] = d; });
    return (dailyCache[key] = out);
  };
  /* 任意一天的全口径销量与日末库存：30 日窗口内取每日序列；窗口外按日均、星期系数、月度季节系数推算，
     周、旬、月各粒度都由同一套每日数据加总，保证不同粒度、不同页面互相对得上 */
  const SEASON = [0.86, 0.7, 0.95, 1, 1.02, 1, 0.97, 0.98, 1.01, 1, 1, 0.93];
  const salesOn = (K, seed, d) => {
    const k = ymd(d), hit = daily(K, seed).byKey[k];
    return hit ? hit.sales : Math.round(K.avg7 * WK(d) * SEASON[d.getMonth()] * 0.985 * (0.93 + (hash(seed + 'v' + k) % 1000) / 1000 * 0.14));
  };
  /* 上年同期销量（按对应日期）：窗口内取同期序列，窗口外按当日销量折算 */
  const yoyOn = (K, seed, d) => {
    const k = ymd(d), dl = daily(K, seed);
    if (!dl.yoy) { dl.yoy = {}; dailySeries(30, K.avg7, hash('y' + seed)).forEach((x, i) => { dl.yoy[dl[i].key] = x.v; }); }
    return dl.yoy[k] != null ? dl.yoy[k] : Math.round(salesOn(K, seed, d) * (0.92 + (hash(seed + 'y' + k) % 600) / 10000));
  };
  const between = (fn) => (K, seed, from, to) => {
    let s = 0; const d = new Date(from + 'T00:00:00'), end = new Date(to + 'T00:00:00');
    for (let i = 0; i < 1200 && d <= end; i++) { s += fn(K, seed, d); d.setDate(d.getDate() + 1); }
    return s;
  };
  const salesBetween = between(salesOn), yoyBetween = between(yoyOn);
  const stockOn = (K, seed, key) => {
    const dl = daily(K, seed);
    if (dl.byKey[key]) return dl.byKey[key].stock;
    if (!dl.old) {
      dl.old = {}; let v = dl[0].stock; const d = new Date(dl[0].date);
      for (let i = 0; i < 800; i++) { d.setDate(d.getDate() - 1); const k = ymd(d); v = v * (1 + 0.00015 + ((hash(seed + 's' + k) % 1000) / 1000 - 0.5) * 0.006); dl.old[k] = Math.round(v); }
    }
    return dl.old[key] == null ? null : dl.old[key];
  };
  /* 趋势图上的“历史数据回补”标注（UP-127、PV-134）：最近几次回补生效日落在哪个周期，就在那个周期标注；同一个周期已有标注的并排写。
     x：横轴标签；ranges：各周期的起止日期；marks：已有的标注（如数据池的口径变更）。只标日期，不显示涉及的企业数、规格写法和格子 */
  const backfillMarks = (x, ranges, marks) => {
    const out = (marks || []).map((m) => Object.assign({}, m));
    BACKFILL.history.forEach((h) => {
      const i = ranges.findIndex((rg) => rg && rg[0] <= h && h <= rg[1]);
      if (i < 0) return;
      const m = out.find((o) => o.x === x[i]);
      if (!m) out.push({ x: x[i], name: '历史数据回补', at: i }); else if (m.name.indexOf('历史数据回补') < 0) { m.name += '\n历史数据回补'; m.at = i; }
    });
    /* 相邻两个周期都有标注时文字会叠在一起：隔一个下移一行 */
    out.filter((m) => m.at != null).sort((a, b) => a.at - b.at).forEach((m, j, a) => { if (j > 0 && m.at - a[j - 1].at === 1 && !a[j - 1].label && m.name.indexOf('\n') < 0) m.label = { offset: [0, 15] }; });
    return out;
  };
  /* 趋势序列（日、周、旬、月）：销量为周期内每日销量之和，期末库存为周期最后一天的日末库存 */
  const trendSeries = (K, seed, g, count) => {
    const dl = daily(K, seed);
    if (g === '日') {
      const x = dl.map((d) => d.label), ranges = dl.map((d) => [d.key, d.key]);
      return { x, sales: dl.map((d) => d.sales), yoy: dl.map((d) => yoyOn(K, seed, d.date)), stock: dl.map((d) => d.stock), marks: backfillMarks(x, ranges, [{ x: '11-01', name: '口径变更' }]), ranges };
    }
    const n = count || 12, x = [], ranges = [];
    const D = (y, m, d) => new Date(y, m - 1, d);
    if (g === '周') for (let i = n - 1; i >= 0; i--) { const a = new Date(DATA_DATE + 'T00:00:00'); a.setDate(a.getDate() - i * 7 - 6); const b = new Date(a); b.setDate(b.getDate() + 6); x.push((a.getMonth() + 1) + '/' + a.getDate() + ' 周'); ranges.push([ymd(a), ymd(b)]); }
    /* 旬只取完整的旬：最新为 11 月中旬（11-11 至 11-20） */
    if (g === '旬') { const names = ['上旬', '中旬', '下旬']; let yr = 2026, mth = 11, t = 1; for (let i = 0; i < n; i++) { x.unshift((yr === 2026 ? '' : yr + ' 年 ') + mth + ' 月' + names[t]); ranges.unshift([ymd(D(yr, mth, t * 10 + 1)), ymd(t === 2 ? D(yr, mth + 1, 0) : D(yr, mth, t * 10 + 10))]); t--; if (t < 0) { t = 2; mth--; if (mth < 1) { mth = 12; yr--; } } } }
    if (g === '月') for (let i = n - 1; i >= 0; i--) { const a = new Date(2026, 10 - i, 1); x.push(a.getFullYear() + '-' + String(a.getMonth() + 1).padStart(2, '0')); ranges.push([ymd(a), i === 0 ? DATA_DATE : ymd(new Date(2026, 11 - i, 0))]); }
    const sales = ranges.map((rg) => salesBetween(K, seed, rg[0], rg[1]));
    const yoy = ranges.map((rg) => yoyBetween(K, seed, rg[0], rg[1]));
    const stock = ranges.map((rg) => stockOn(K, seed, rg[1]));
    const marks = g === '月' ? [{ x: '2026-11', name: '口径变更' }, { x: '2026-08', name: '口径变更' }] : g === '旬' ? [{ x: '11 月上旬', name: '口径变更' }] : [{ x: x[n - 4], name: '口径变更' }];
    return { x, sales, yoy, stock, marks: backfillMarks(x, ranges, marks), ranges };
  };

  /* 指标卡的环比、同比：全部由上面的每日序列算出，与趋势图一致 */
  const kpiOf = (K0, seed) => {
    const K = Object.assign({}, K0), dl = daily(K, seed), n = dl.length, pct = (a, b) => +((a / b - 1) * 100).toFixed(1);
    const yoyD = dl.map((d) => yoyOn(K, seed, d.date));
    const mean = (arr) => arr.reduce((a, b) => a + b, 0) / arr.length;
    const prev7 = mean(dl.slice(n - 14, n - 7).map((d) => d.sales)), yoy7 = mean(yoyD.slice(n - 7));
    const lastYear = new Date(dl[n - 1].date); lastYear.setFullYear(lastYear.getFullYear() - 1);
    const stockLy = stockOn(K, seed, ymd(lastYear));
    K.salesMom = pct(K.sales, dl[n - 8].sales); K.salesYoy = pct(K.sales, yoyD[n - 1]);
    K.stockMom = pct(K.stock, dl[n - 2].stock); K.stockYoy = pct(K.stock, stockLy);
    K.avg7Mom = pct(K.avg7, prev7); K.avg7Yoy = pct(K.avg7, yoy7);
    K.days = +(K.stock / K.avg7).toFixed(1);
    K.daysMom = +(K.stock / K.avg7 - dl[n - 8].stock / prev7).toFixed(1); K.daysYoy = +(K.stock / K.avg7 - stockLy / yoy7).toFixed(1);
    return K;
  };

  /* 示例规格的涨跌（元/吨）：看板“量价速览”与量价视图共用 */
  const DAY_CHG = { 螺纹钢: 10, 热轧卷板: -20, 普碳中厚板: 0, 冷轧卷板: -10 };
  const dayChg = (name) => (name in DAY_CHG ? DAY_CHG[name] : (hash(name) % 5 - 2) * 10);
  const periodChg = (name, g) => ({ 日: dayChg(name), 周: -30, 旬: -20, 月: 40 }[g]);

  /* 价格样本（引擎内部值）：聚合看板“量价速览”、多维查询的价格列、量价视图的指标卡、分地区表、交叉表都从这里取，
     同一品名、材质、规格段、地区的均价、涨跌、覆盖率、有价企业数在各处一致。
     o: { material, band, weight, prov, city, grain }，不传 prov 为全国口径 */
  const nOf = (share, total) => Math.min(total || POOL.total, Math.round((total || POOL.total) * Math.pow(share, 0.55) * 1.1));
  /* 分地区的贡献企业数系数：品类越窄，在该地区有此品类销量的企业越少 */
  const nReg = (sh) => Math.min(1, Math.pow(sh, 0.25) * 1.25);
  const productOf = (name) => { let p; categories.forEach((c) => c.products.forEach((x) => { if (x.name === name) p = Object.assign({ cat: c }, x); })); return p; };
  const priceCell = (name, o) => {
    o = o || {};
    const PV = window.STP.PV, p = productOf(name);
    const mi = p.materials.indexOf(o.material), bi = p.bands.indexOf(o.band);
    const wF = !o.weight || o.weight === '全部' ? 1 : o.weight === '理计' ? 0.62 : 0.38;
    const sh = p.cat.share * p.share * (bi >= 0 ? p.bandShare[bi] : 1) * (mi < 0 ? 1 : matShare(p)[mi]) * wF;
    const prov = o.prov ? provinces.find((x) => x.name === o.prov) : null;
    const city = prov && o.city ? prov.cities.find((c) => c[0] === o.city) : null;
    const rname = city ? city[0] : prov ? prov.name : '全国';
    let n, cover, pn;
    if (!prov) { n = Math.max(1, nOf(sh)); cover = 0.22 + (hash(p.name + '全国') % 30) / 100; pn = Math.round(n * (0.42 + cover * 0.5)); }
    else { const ent = city ? city[2] : prov.ent; n = Math.max(1, Math.round(ent * nReg(sh))); cover = 0.18 + (hash(p.name + rname) % 52) / 100; pn = Math.round(n * (0.5 + cover * 0.6)); }
    /* 样本稀疏、最细时间粒度为旬的品类不提供日、周粒度 */
    const grain = o.grain || (p.cat.time === '旬' ? '旬' : '日');
    const raw = p.price + Math.max(0, mi) * 160 + (bi < 0 ? 0 : (bi - 1) * 30) + (o.weight === '磅计' ? 60 : o.weight === '理计' ? -30 : 0) + (prov ? (hash(prov.name) % 9 - 4) * 10 : 0) + (city ? (hash(city[0]) % 5 - 2) * 10 : 0);
    const okVol = n >= PV.k, ok = okVol && pn >= PV.kPrice;
    return { n, pn, cover, sh, rshare: city ? prov.share * city[1] : prov ? prov.share : 1, grain, raw, price: Math.round(raw / 10) * 10, chg: periodChg(name, grain) + (prov ? (hash(rname + grain) % 3 - 1) * 10 : 0), okVol, ok };
  };
  /* 某地区按规格段（标准化到规格段的品类）或材质展开的一行价格：有价样本不足的屏蔽；
     只剩 1 个被屏蔽时，追加屏蔽有价企业数最少的可见单元格 */
  const priceDim = (p) => (p.cat.depth >= 'L4' ? 'band' : p.cat.depth === 'L3' ? 'material' : '');
  const priceRow = (name, o) => {
    const p = productOf(name), dim = priceDim(p);
    if (!dim) return [];
    const row = (dim === 'band' ? p.bands : p.materials).map((b) => { const q = Object.assign({}, o); q[dim] = b; const cell = priceCell(name, q); return { col: b, cell, show: cell.ok }; });
    if (row.length > 1 && row.filter((c) => !c.show).length === 1) { const v = row.filter((c) => c.show).sort((a, b) => a.cell.pn - b.cell.pn)[0]; if (v) v.show = false; }
    return row;
  };
  /* 带披露结论的价格单元格：show 为 false 时页面一律显示为屏蔽 */
  const priceOf = (name, o) => {
    o = o || {};
    const cell = priceCell(name, o), dim = priceDim(productOf(name));
    let show = cell.ok;
    if (show && dim && o[dim]) { const hit = priceRow(name, o).find((c) => c.col === o[dim]); if (hit) show = hit.show; }
    /* 日粒度下有价样本偏少（不足 16 家）时，周末成交稀疏达不到门槛，上一日价格屏蔽，涨跌随之屏蔽 */
    return Object.assign(cell, { show, chgShow: show && !(cell.grain === '日' && cell.pn < 16) });
  };
  /* 均价的历史序列（长度 n，最后一项为最新一期）：从最新一期往前推，同一条件在任何页面取到的同一期数值相同 */
  const priceTrail = (name, o, n) => {
    o = o || {};
    const c = priceCell(name, o), g = c.grain, r = rngOf(hash('pt' + name + [o.material || '', o.band || '', o.weight || '全部', o.prov || '', o.city || '', g].join('|')));
    const out = [c.price, c.price - c.chg]; let w = 0;
    for (let k = 2; k < n; k++) { w += (r() - 0.54) * (g === '日' ? 36 : 64); out.push(Math.round((c.price - c.chg + w) / 10) * 10); }
    return out.slice(0, n).reverse();
  };
  /* 本厂品牌、其他品牌相对全部品牌均价的差（元/吨）；k 为距最新一期的期数 */
  const brandOff = (name, kind, k) => (kind === '本厂' ? (k === 0 ? 20 : 10 + (hash(name + 'own' + k) % 3) * 10) : (k === 0 ? -10 : -10 + (hash(name + 'oth' + k) % 2) * 10));
  const priceSample = (name, material, band) => priceOf(name, { material, band });
  /* 某品名（可再限定规格段、材质、计重方式）在一个周期内的全国销量：total 为该周期全口径销量 */
  const specSales = (total, name, o) => {
    o = o || {};
    const p = productOf(name), c = p.cat, pp = c.products.find((x) => x.name === name);
    const mi = pp.materials.indexOf(o.material), bi = pp.bands.indexOf(o.band), ms = matShare(pp);
    let v = salesTree(total, '仓库所在地', '全部', [{ c, p: pp }]).total;
    if (bi >= 0) { v = split(v, pp.bandShare)[bi]; if (mi >= 0) v = Math.round(v * ms[mi]); }
    else if (mi >= 0) v = split(v, ms)[mi];
    return !o.weight || o.weight === '全部' ? v : Math.round(v * (o.weight === '理计' ? 0.62 : 0.38));
  };

  /* ---------------- 分品类的统计维度与计量单位（业务方 2026-11-25 确认，对应需求文档 V0.4 的 6.10、9.11、10.5）
   * 管材 = 规格 + 壁厚；板材 = 厚度 + 宽度；建材 = 规格；型材 = 规格 + 公斤段或负差段（N-46 已确认：按品名固定其一，在品类主数据逐个品名配置）；其他品类 = 规格。
   * 钢材按吨位统计，非钢材按数量统计，两者不合并相加；非钢材不同数量单位之间也不相加。
   * 分段方式待业务方确定，下面的分段数值是示例参数。上卷保留成员数取 STP.PV.rollKeep（业务方 2026-12-01 确认取 3）。
   * 上游看板、多维查询、量价视图、导出中心，以及运营后台品类主数据、颗粒度监控共用这一套定义与上卷结果。
   * V0.7（2026-11-26，UP-105、UP-106、PV-106、PV-107）：多维查询的规格段层级带出第二维度，管材为规格段 × 壁厚段，板材为厚度段 × 宽度段；
   * 管材的路径改为 规格 × 壁厚段 → 规格段 × 壁厚段 → 规格段 → 品名。 */
  /* 可调整的口径，集中放在这里；页面上的名称、路径、层级都从这里派生。
     plateSecond：板材在厚度之外的第二个统计维度，即宽度。
     keep2：格子不足时“先把第一维度合并到规格段、保留第二维度”的模板，层级是单链，不提供“规格（不分第二维度）”。
       管材已于 2026-11-26 确认（N-63，PV-106）。从这里去掉管材即回到 V0.4 的顺序（先去掉壁厚），此时管材不提供实际取值层级。
       板材、型材业务方已确认保留合计（N-69、N-70，2026-11-26），不在这里。要改成单链时，把模板名加进来并从 crossBoth 去掉；这种配置下原型没有做“具体规格”一层。
     segSecond：哪些模板在规格段层级带出第二维度。型材已于 2026-11-26 确认带出（UP-112）。
     crossBoth（PV-113，N-62、N-63、N-69、N-70 均已确认）：有并存层级的模板。
       板材：某个厚度段内的“具体厚度（不分宽度）”和“厚度段 × 宽度段”并存；型材：某个规格段内的“规格（不分段）”和“规格段 × 段”并存。
       两者共同的下一级是交叉明细（厚度 × 宽度段、规格 × 段），按 PV-114 整行展开或不展开。
       从这里去掉某个模板，该模板回到单链：有具体取值的品名不再提供“规格段 × 第二维度段”（V0.8 的写法）。
     valueOpen（MD-28，示例；首批开放的品名待 N-64 确定）：哪些品名的哪些维度开放到实际取值，没有列出的只到段。
       板材开放实际取值时厚度和宽度一并开放（V0.9）；只列厚度时最细到厚度 × 宽度段。
     plateSpec（N-69 已确认）：“具体规格”指厚度 × 宽度的具体数值（如 5.75 × 1500）。改为 false 时具体规格一层取消。
     d2Combo（N-63）：设了第二维度条件时，可以组合到多细的地区和时间粒度，按大类配置；地区起步为省，样本够的大类再放开（示例参数）。
       时间这一项同时是品名以下查询的整周期级别（见下面的 wholePeriod），业务方 2026-12-01 确认所有大类都按旬。
     valCombo（PV-112、N-66，示例参数）：按实际取值（含交叉明细、具体规格）设条件时可以组合到多细的地区和时间粒度，按品名配置；起步为省和月。
       V0.21（业务方 2026-12-01，需求 21.21）：品名以下的层级可组合的地区粒度只有全国，d2Combo、valCombo 里的 geo 暂时用不上
       （省、市是临时限制，销售大区是定稿）；页面上“品名以下 × 省、市、销售大区”的请求一律拒绝。下面 geoSup 的规则保留，同样暂时用不上。
     flat（2026-11-26 业务反馈，文档尚未修订）：不分段的模板。厂家看到的直接是单一规格 × 单一壁厚（板材为单一厚度 × 单一宽度），
       不再有规格段、壁厚段、厚度段、宽度段这一层，也不再区分“规格段层级”和“实际取值层级”。
       规格的成员是主数据里的标准规格；主数据可以把几个规格设成一个规格合并组（如方矩管的 40*80/60*60），合并组在厂家端是一行。
       披露门槛不变：样本不足的格子并入同一行的“其他（合并披露）”，或这一行只显示合计；样本不足的规格并入“其他（合并披露）”一行。
       各品名的规格和取值清单见下面的 FLAT。改为 [] 即回到 V0.10 的分段做法（上面各项重新起作用）
     以下两项是业务方 2026-11-30 确认的防反推补充处理（N-86，需求文档 V0.13 的 PV-132、PV-133），数值和开关都是示例，改这里即可：
     geoSup（PV-132 地区方向的追加屏蔽）：品名以下的格子，上级地区可见、有货的下级地区里有不可见的，并且这些不可见的下级合起来不满足披露条件
       （最常见的是只有一个不可见）时，再把它在数值最小的可见下级地区里改为不单独显示，直到被隐藏的各下级合计满足条件，
       使“上级 − 其余下级”只能得到两个或更多地区的合计。on 为 false 时不做这一步。
     wholePeriod（PV-133、UP-126 整周期）：品名以下（规格级）的查询、看板、导出、定时发送，时间的起止只能落在整周期的边界上，不能选任意一天。
       整周期取哪一级按大类配置，就是该品名“可组合的最细时间粒度”，取下面 d2Combo 的 time（业务方 2026-12-01 确认：所有大类都按旬；此前的起步值是月、热轧板卷旬），调整 d2Combo 即同时调整；
       units：整周期这一套互相嵌套的自然周期，从细到粗；控件里可以按配置的那一级和比它粗的各级选。不提供周（周与月不嵌套），不允许到日。
       open：当期还没有结束的周期能不能选。false 为不能选，最晚到上一个已经结束的整周期（文档的写法，推断 N-89）；true 为可以选，截至最新可查日期。
       on 为 false 时不限制起止日期。count 是时间选择器里各级列出多少个周期 */
  const DIM_OPT = {
    geoSup: { on: true },
    wholePeriod: { on: true, open: false, units: ['旬', '月', '季', '年'], count: { 旬: 18, 月: 24, 季: 8, 年: 3 } },
    flat: ['管材', '板材'],
    plateSecond: '宽度',
    keep2: ['管材'],
    segSecond: ['管材', '板材', '型材'],
    crossBoth: ['板材', '型材'],
    valueOpen: { 热轧卷板: ['厚度', '宽度'], 焊管: ['壁厚'] },
    plateSpec: true,
    d2Combo: { def: { geo: '省', time: '旬' }, byCat: { 热轧板卷: { geo: '市', time: '旬' } } },
    /* 整周期：d2Combo.def.time 是全平台默认值（防反推参数页定），wholeOwn 是在全品类主数据工作台按大类单独设的，单独设的不得比默认值更细
       （业务方 2026-12-03）。示例里热轧板卷单独设为旬，和默认值相同，所有大类实际都按旬 */
    wholeOwn: { 热轧板卷: '旬' },
    valCombo: { def: { geo: '省', time: '月' }, byProd: {} },
  };
  const P2 = DIM_OPT.plateSecond, isFlat = (k) => DIM_OPT.flat.indexOf(k) >= 0;
  const DIM_TPL = {
    建材: { key: '建材', name: '建材', measure: '吨位', dims: [{ name: '规格', note: '公称直径', type: '离散', unit: 'mm', key: 'diameter' }], path: ['规格', '规格段', '品名'], eg: '螺纹钢、盘螺、高线' },
    板材: { key: '板材', name: '板材', measure: '吨位', dims: [{ name: '厚度', type: '连续', unit: 'mm', key: 'thickness' }, { name: P2, type: '连续', unit: 'mm', key: 'width' }], path: isFlat('板材') ? ['厚度 × ' + P2, '厚度（不分' + P2 + '）', '品名'] : ['厚度段 × ' + P2 + '段', '厚度段（不分' + P2 + '）', '品名'], valPath: isFlat('板材') ? null : ['具体规格（厚度 × ' + P2 + '）', '厚度 × ' + P2 + '段', '【具体厚度（不分' + P2 + '）、厚度段 × ' + P2 + '段】', '厚度段', '品名'], eg: '热轧、中厚板、冷轧及涂镀' },
    管材: { key: '管材', name: '管材', measure: '吨位', dims: [{ name: '规格', note: '外径或公称口径；方矩管为截面边长', type: '离散', unit: 'mm', key: 'outerDiameter / nominalSize' }, { name: '壁厚', type: '连续', unit: 'mm', key: 'wallThickness' }],
      path: isFlat('管材') ? ['规格 × 壁厚', '规格（不分壁厚）', '品名'] : DIM_OPT.keep2.indexOf('管材') >= 0 ? ['规格 × 壁厚段', '规格段 × 壁厚段', '规格段（不分壁厚）', '品名'] : ['规格 × 壁厚段', '规格（不分壁厚）', '规格段', '品名'],
      valPath: isFlat('管材') ? null : ['规格 × 壁厚', '规格段 × 壁厚', '规格段 × 壁厚段', '规格段（不分壁厚）', '品名'], eg: '焊管、镀锌管、无缝管、方矩管' },
    型材: { key: '型材', name: '型材', measure: '吨位', dims: [{ name: '规格', note: '型号', type: '离散', unit: '', key: 'sectionModel' }, { name: '公斤段或负差段', note: '按品名固定其一，在主数据逐个品名配置', type: '连续', unit: 'kg/m 或 %', key: 'unitWeightKg / negTolerancePct' }], path: ['规格段 × 段', '规格段（型号系列）', '品名'], valPath: ['规格 × 段', '【规格（不分段）、规格段 × 段】', '规格段（型号系列）', '品名'], eg: 'H 型钢、工字钢、槽钢、角钢' },
    其他: { key: '其他', name: '其他品类', measure: '吨位或数量', dims: [{ name: '规格', type: '离散', unit: '', key: 'spec' }], path: ['规格', '规格段（如已定义）', '品名'], eg: '优特钢、不锈钢、非钢材品类' },
  };
  /* 规格段层级在各模板下是什么（UP-105），供页面说明文字使用 */
  const SEG_TIER_TEXT = DIM_OPT.segSecond.map((k) => { const s = isFlat(k) ? '' : '段'; return DIM_TPL[k].name + '为' + DIM_TPL[k].dims[0].name + s + ' × ' + DIM_TPL[k].dims[1].name.replace('公斤段或负差段', '公斤段或负差') + s; }).join('，') + '，建材和其他品类为规格段' + (DIM_OPT.segSecond.indexOf('型材') < 0 ? '，型材为规格段（型号系列）' : '');
  /* 标准取值表（MD-26，示例；首批内容待主数据评审，N-64）。只有表内的取值才作为单独的成员披露，表外的归入所在段的“其他取值”（PV-109）。
     取值所属的段由分段字典自动确定（bandRange）。minN、watch：新取值入表的企业数门槛和观察期（示例参数） */
  const VAL_OTHER = '其他取值';
  const VAL_TBL = {
    热轧卷板: { 厚度: [2.0, 2.5, 2.75, 3.0, 3.5, 3.75, 4.5, 4.75, 5.5, 5.75, 7.5, 7.75, 9.5, 9.75], 宽度: [1010, 1250, 1265, 1500, 1800] },
    焊管: { 壁厚: [2.0, 2.5, 2.75, 3.0, 3.25, 3.5, 3.75, 4.0, 4.5] },
  };
  const VAL_VER = { ver: 'SV-2026.11', eff: '2026-11-01', minN: 8, watch: '近 90 天' };
  const fmtVal = (v) => (v >= 100 ? String(v) : v.toFixed(2).replace(/0$/, ''));
  /* 段的数值范围（左闭右开）：'3.0–6.0mm' → [3, 6)，'2.0mm 以下' → (-∞, 2)，'12.0mm 以上' → [12, +∞)；不是数值段的返回 null */
  const bandRange = (s) => { let m = /^([\d.]+)–([\d.]+)/.exec(s); if (m) return [+m[1], +m[2]]; m = /^([\d.]+)\s*mm\s*(以下|以上|及以上)/.exec(s); return m ? (m[2] === '以下' ? [-Infinity, +m[1]] : [+m[1], Infinity]) : null; };
  /* 某品名某维度已开放的取值，按段分组：每段是 [取值…, '其他取值']；未开放返回 null，不是数值段的（如“未分段”）该项为 null */
  const valGroups = (name, dimName, bands) => {
    const tb = (VAL_TBL[name] || {})[dimName];
    if ((DIM_OPT.valueOpen[name] || []).indexOf(dimName) < 0 || !tb) return null;
    return bands.map((b) => { const r = bandRange(b); return r ? tb.filter((v) => v >= r[0] && v < r[1]).map(fmtVal).concat([VAL_OTHER]) : null; });
  };
  const CAT_TPL = { 建筑钢材: '建材', 热轧板卷: '板材', 中厚板: '板材', 冷轧及涂镀: '板材', 管材: '管材', 型钢: '型材', 优特钢: '其他', 不锈钢: '其他' };
  /* 分段字典版本（示例）。连续型维度的段为左闭右开区间，首段、末段为开口区间 */
  const BAND_VER = { ver: 'BD-2026.11', eff: '2026-11-01', prev: 'BD-2026.08', keep: 2 };
  const WALL = ['2.0mm 以下', '2.0–3.0mm', '3.0–4.5mm', '4.5mm 以上'], NEG = ['3% 以内', '3%–5%', '5%–8%', '8% 以上'];
  /* 型材第二维度按品名固定（N-46，2026-11-25 确认）：有的品名用公斤段，有的用负差段，在品类主数据逐个品名配置；一个品名只有一种，上游不能切换。
     公斤段的定义（示例参数）：各型号的每米公斤数不同，字典按“实际每米重量 ÷ 理论每米重量”归段，再按理论重量表换算出各型号的公斤数区间 */
  const KG_BANDS = ['理重 97% 以上', '理重 95%–97%', '理重 92%–95%', '理重 92% 以下'], KG_CUT = [0.97, 0.95, 0.92];
  const SEC_DIM2 = { 'H 型钢': '负差', 工字钢: '公斤', 槽钢: '公斤', 角钢: '公斤' };
  /* 理论每米重量（kg/m，示例，取自常用型号的国标理论重量） */
  const THEO_KG = { '∠40×4': 2.422, '∠50×5': 3.77, '∠63×6': 5.721, '∠75×7': 7.976, '∠80×8': 9.658, '∠100×10': 15.12, '∠125×12': 22.696, '10# 槽钢': 10.007, '16a 槽钢': 17.24, '20a 工字钢': 27.929, '25a 工字钢': 38.105, 'HW200×200': 49.9, 'HN300×150': 36.7 };
  const kgRange = (model) => { const w = THEO_KG[model]; if (!w) return null; const c = KG_CUT.map((x) => (w * x).toFixed(2)); return [c[0] + ' 以上', c[1] + '–' + c[0], c[2] + '–' + c[1], c[2] + ' 以下']; };
  const W_CR = ['1000mm 以下', '1000–1250mm', '1250mm 及以上'], W_MP = ['2000mm 以下', '2000–2500mm', '2500mm 及以上'];
  /* 第二维度：[维度名, 分段, 各段占比]。连续型维度只披露到段，不披露原始取值。板材的维度名取 DIM_OPT.plateSecond（N-62） */
  const DIM2 = {
    热轧卷板: [P2, ['1250mm 以下', '1250–1500mm', '1500mm 及以上'], [0.34, 0.46, 0.2]], 热轧带钢: [P2, ['355mm 以下', '355–600mm', '600mm 及以上'], [0.45, 0.4, 0.15]],
    普碳中厚板: [P2, W_MP, [0.3, 0.5, 0.2]], 低合金中厚板: [P2, W_MP, [0.26, 0.5, 0.24]],
    冷轧卷板: [P2, W_CR, [0.3, 0.52, 0.18]], 镀锌板卷: [P2, W_CR, [0.36, 0.5, 0.14]], 彩涂板卷: [P2, ['1000mm 以下', '1000mm 及以上'], [0.55, 0.45]],
    焊管: ['壁厚', WALL, [0.14, 0.4, 0.34, 0.12]], 镀锌管: ['壁厚', WALL, [0.1, 0.42, 0.36, 0.12]],
    无缝管: ['壁厚', ['4mm 以下', '4–8mm', '8–16mm', '16mm 以上'], [0.2, 0.42, 0.28, 0.1]], 方矩管: ['壁厚', ['3.0mm 以下', '3.0–6.0mm', '6.0mm 以上'], [0.42, 0.44, 0.14]],
    镀锌带方矩管: ['壁厚', ['3.0mm 以下', '3.0–6.0mm', '6.0mm 以上'], [0.6, 0.34, 0.06]], 热镀锌方矩管: ['壁厚', ['3.0mm 以下', '3.0–6.0mm', '6.0mm 以上'], [0.36, 0.46, 0.18]],
    'H 型钢': ['负差', NEG, [0.34, 0.36, 0.22, 0.08]], 工字钢: ['公斤', KG_BANDS, [0.3, 0.38, 0.24, 0.08]], 槽钢: ['公斤', KG_BANDS, [0.26, 0.4, 0.26, 0.08]], 角钢: ['公斤', KG_BANDS, [0.28, 0.36, 0.26, 0.1]],
  };
  /* 第二维度缺失的数据归入“未分段”，作为该维度下的一个普通成员参与披露判定（PV-80）。占比为示例 */
  const UNBANDED = '未分段', UNBANDED_SH = 0.06;
  /* 单规格（离散的第一维度）：只给示例品名配置，其余品名的第一维度暂到规格段 */
  const DN_S = ['DN15', 'DN20', 'DN25', 'DN32', 'DN40', 'DN50'], DN_M = ['DN65', 'DN80', 'DN100', 'DN125', 'DN150'], DN_L = ['DN200', 'DN250', 'DN300'];
  const FINE = {
    螺纹钢: [['Φ12', 'Φ14'], ['Φ16', 'Φ18', 'Φ20', 'Φ22', 'Φ25'], ['Φ28', 'Φ32', 'Φ36', 'Φ40']],
    焊管: [DN_S, DN_M, DN_L],
    'H 型钢': [['HW100×100', 'HW150×150', 'HW200×200', 'HW250×250', 'HW300×300'], ['HM148×100', 'HM194×150', 'HM244×175', 'HM294×200', 'HM340×250'], ['HN150×75', 'HN200×100', 'HN250×125', 'HN300×150', 'HN350×175', 'HN400×200', 'HN500×200']],
    角钢: [['∠40×4', '∠50×5', '∠63×6', '∠75×7'], ['∠80×8', '∠100×10', '∠125×12']],
    钢筋连接套筒: [['Φ16', 'Φ18', 'Φ20', 'Φ22'], ['Φ25', 'Φ28', 'Φ32'], ['Φ36', 'Φ40']],
  };
  /* 非钢材品类：按数量统计，每个品名一个标准数量单位，不同品名之间不合计，也不计入钢材的吨位合计。
     n 为示例数据池内有该品名销量的企业数（仅内部用于生成区间）；sales、stock 为昨日销量与日末库存；地区只到省，暂不提供价格 */
  const nonSteel = [
    { name: '配套辅材', steel: false, tpl: '其他', depth: 'L4', geo: '省', time: '日', share: 1, products: [
      { name: '钢筋连接套筒', unit: '个', n: 31, sales: 20090, stock: 585700, materials: ['45#'], bands: ['Φ16–22', 'Φ25–32', 'Φ36–40'], bandShare: [0.3, 0.52, 0.18], attrs: '适配钢筋直径' },
      { name: '脚手架扣件', unit: '套', n: 22, sales: 12750, stock: 371700, materials: ['KTH330-08'], bands: ['直角扣件', '旋转扣件', '对接扣件'], bandShare: [0.6, 0.22, 0.18], attrs: '型式' },
      { name: '法兰', unit: '片', n: 12, sales: 5800, stock: 169000, materials: ['Q235B', '20#'], bands: ['DN15–50', 'DN65–150', 'DN200 以上'], bandShare: [0.42, 0.4, 0.18], attrs: '公称通径、压力等级' } ] },
  ];
  categories.forEach((c) => { c.steel = true; c.unit = '吨'; c.tpl = CAT_TPL[c.name]; });
  /* 不分段的模板（DIM_OPT.flat）各品名的标准规格和标准取值，示例。
     管材 d1 是标准规格：焊管、镀锌管按公称口径（内径），企业报外径、英制叫法的由主数据归一到公称口径（PIPE_DN）；
       方矩管按“小边*大边”，100*50 与 50*100 是同一个规格；主数据可以把几个规格设成一个规格合并组（SQ_GROUPS），厂家端显示为一行。
     板材 d1 是厚度、d2 是宽度，都是标准取值表里的数值；表外的数值归“其他厚度”“其他宽度”。 */
  /* 焊管、镀锌管的公称口径对照表（示例，外径取 GB/T 3091 的常用值）：ods 的第一个是标准外径，其余是企业常报的外径写法；names 是英制和俗称 */
  const PIPE_DN = [
    { dn: 'DN15', ods: [21.3, 21, 20], names: ['1/2"', '4分'] }, { dn: 'DN20', ods: [26.9, 27, 26.8], names: ['3/4"', '6分'] }, { dn: 'DN25', ods: [33.7, 33.5, 34], names: ['1"', '1寸'] },
    { dn: 'DN32', ods: [42.4, 42, 42.3], names: ['1 1/4"', '1.2寸', '1寸2'] }, { dn: 'DN40', ods: [48.3, 48, 47.5], names: ['1 1/2"', '1.5寸', '1寸半'] }, { dn: 'DN50', ods: [60.3, 60, 59.5], names: ['2"', '2寸'] },
    { dn: 'DN65', ods: [76.1, 76, 75.5], names: ['2 1/2"', '2.5寸', '2寸半'] }, { dn: 'DN80', ods: [88.9, 89, 88.5], names: ['3"', '3寸'] }, { dn: 'DN100', ods: [114.3, 114, 113.5], names: ['4"', '4寸'] },
    { dn: 'DN125', ods: [139.7, 140], names: ['5"', '5寸'] }, { dn: 'DN150', ods: [168.3, 165, 165.1], names: ['6"', '6寸'] }, { dn: 'DN200', ods: [219.1, 219], names: ['8"', '8寸'] },
  ];
  /* 外径与对照表里的外径相差在这个范围内（mm）就归到该公称口径，示例参数 */
  const DN_TOL = { v: 0.5 };
  const DN_PRODS = ['焊管', '镀锌管'];
  const DN_ALL = PIPE_DN.map((x) => x.dn);
  /* 方矩管的规格合并组（示例）：主数据可以把几个规格设成一组，如 40*80/60*60（周长相同、用同一种带钢生产），厂家端显示为一行。没有列出的规格各自单独一行 */
  const SQ_BASE = ['20*40', '30*30', '25*50', '40*60', '50*50', '40*80', '60*60', '50*100', '80*80', '60*120', '100*100', '100*150', '150*150'];
  /* 标准规格的排列顺序：按两个边长之和从小到大，相同的小边小的在前 */
  const sqCmp = (x, y) => { const a = x.split('*').map(Number), b = y.split('*').map(Number); return a[0] + a[1] - b[0] - b[1] || a[0] - b[0]; };
  const SQ_GROUPS = [['20*40', '30*30'], ['40*60', '50*50'], ['40*80', '60*60']];
  const sqRows = (base) => { const out = []; base.forEach((s) => { const g = SQ_GROUPS.find((x) => x.indexOf(s) >= 0), nm = g ? g.filter((m) => base.indexOf(m) >= 0).join('/') : s; if (out.indexOf(nm) < 0) out.push(nm); }); return out; };
  const SQ_WALL = [1.5, 2.0, 2.5, 2.75, 3.0, 3.5, 3.75, 4.75, 5.75], SQ_PRODS = ['方矩管', '镀锌带方矩管', '热镀锌方矩管'];
  const T_MP = [8, 10, 12, 14, 16, 20, 25, 30, 40, 50], Wd_MP = [1800, 2000, 2200, 2500, 3000], Wd_CR = [1000, 1219, 1250, 1500];
  const FLAT = {
    焊管: { d1: DN_ALL, d2: [2.0, 2.5, 2.75, 3.0, 3.25, 3.5, 3.75, 4.0, 4.5] },
    镀锌管: { d1: DN_ALL.slice(0, 11), d2: [2.0, 2.5, 2.75, 3.0, 3.25, 3.5, 3.75, 4.0] },
    无缝管: { d1: ['Φ32', 'Φ42', 'Φ57', 'Φ76', 'Φ89', 'Φ108', 'Φ133', 'Φ159', 'Φ219', 'Φ273'], d2: [3.5, 4.0, 4.5, 5.0, 6.0, 8.0, 10.0, 12.0] },
    方矩管: { sq: SQ_BASE.slice(), d2: SQ_WALL }, 镀锌带方矩管: { sq: SQ_BASE.slice(0, 10), d2: SQ_WALL.slice(0, 6) }, 热镀锌方矩管: { sq: SQ_BASE.slice(), d2: SQ_WALL.slice(1) },
    热轧卷板: { d1: [2.0, 2.5, 2.75, 3.0, 3.5, 3.75, 4.5, 4.75, 5.5, 5.75, 7.5, 7.75, 9.5, 9.75, 11.5], d2: [1010, 1250, 1265, 1500, 1800] },
    热轧带钢: { d1: [2.0, 2.5, 2.75, 3.0, 3.5, 4.0, 4.75], d2: [232, 295, 355, 485, 600] },
    普碳中厚板: { d1: T_MP, d2: Wd_MP }, 低合金中厚板: { d1: T_MP, d2: Wd_MP },
    冷轧卷板: { d1: [0.3, 0.4, 0.5, 0.6, 0.8, 1.0, 1.2, 1.5, 2.0], d2: Wd_CR }, 镀锌板卷: { d1: [0.4, 0.5, 0.6, 0.8, 1.0, 1.2, 1.5, 2.0], d2: Wd_CR }, 彩涂板卷: { d1: [0.3, 0.4, 0.45, 0.5, 0.6], d2: [1000, 1200, 1250] },
  };
  const otherOf = (dimName) => '其他' + dimName, blankOf = (dimName) => '未填' + dimName;
  /* 把不分段的品名改成“每个规格、每个取值各是一个成员”：p.bands 为单一规格，DIM2 为单一取值；原来的分段留在 p.segBands 备查 */
  const applyFlat = (c, p) => {
    const cfg = FLAT[p.name];
    if (!isFlat(c.tpl) || !cfg) return;
    const plate = c.tpl === '板材', label = (v) => (typeof v === 'number' ? fmtVal(v) : v), d1v = cfg.sq ? sqRows(cfg.sq) : cfg.d1;
    const curve = (vals, peak, key) => { const w = vals.map((v, i) => (0.55 + (hash(p.name + label(v) + key) % 70) / 100) * Math.max(0.25, 1.4 - 1.7 * Math.abs((vals.length > 1 ? i / (vals.length - 1) : 0.5) - peak))); const s = w.reduce((a, b) => a + b, 0); return w.map((x) => x / s); };
    const o1 = plate ? 0.04 : 0, o2 = 0.05, w1 = curve(d1v, 0.32, 'f1'), w2 = curve(cfg.d2, 0.42, 'f2'), d2n = DIM2[p.name][0];
    if (!p.flat) { p.flat = true; p.segBands = p.bands; p.segD2 = DIM2[p.name][1]; }
    p.bands = d1v.map(label).concat(plate ? [otherOf(DIM_TPL[c.tpl].dims[0].name)] : []);
    p.bandShare = w1.map((x) => x * (1 - o1)).concat(plate ? [o1] : []);
    DIM2[p.name] = [d2n, cfg.d2.map(label).concat([otherOf(d2n)]), w2.map((x) => x * (1 - o2)).concat([o2])];
    delete FINE[p.name];
    VAL_TBL[p.name] = plate ? { [DIM_TPL[c.tpl].dims[0].name]: cfg.d1, [d2n]: cfg.d2 } : { [d2n]: cfg.d2 };
  };
  const reflat = () => categories.forEach((c) => c.products.forEach((p) => applyFlat(c, p)));
  reflat();

  /* 规格归一（MD-20）：把企业上传的规格写法拆成模板的两个维度，并对到标准规格和标准取值上。返回每一步做了什么，主数据页“试一试”和各端的说明共用。
     方矩管：边长*边长*壁厚，边长按“小边*大边”归一（100*50 = 50*100），再看是否在某个规格合并组里；
     焊管、镀锌管：标准是公称口径（内径）。写 DN、英制或俗称的直接对照；写外径的按对照表里的外径匹配（相差不超过 DN_TOL）；
     无缝管：按外径；板材：厚度*宽度*长度，长度写 C 表示卷 */
  const numsOf = (s) => (s.match(/\d+(?:\.\d+)?/g) || []).map(Number);
  const matchVal = (name, dimName, v) => {
    const tbl = (VAL_TBL[name] || {})[dimName] || [];
    if (v == null) return { v: blankOf(dimName), note: '没有写' + dimName + '，归“' + blankOf(dimName) + '”' };
    return tbl.indexOf(v) >= 0 ? { v: fmtVal(v), note: dimName + ' ' + fmtVal(v) + ' 在标准取值表内' } : { v: otherOf(dimName), note: dimName + ' ' + v + ' 不在标准取值表内，归“' + otherOf(dimName) + '”，同时进入待归一队列', warn: true };
  };
  const parseSpec = (name, raw) => {
    const h = findProd(name), text = String(raw || '').trim().replace(/[×xX＊]/g, '*').replace(/φ|Ф|ф/g, 'Φ');
    if (!h || !h.p.flat || !text) return null;
    const tpl = DIM_TPL[h.c.tpl], n1 = tpl.dims[0].name, n2 = DIM2[name][0], parts = text.split('*').map((s) => s.trim()).filter((s) => s), steps = [];
    const out = (d1, d2, o) => Object.assign({ name, raw: text, d1Name: n1, d2Name: n2, d1, d2: d2.v, steps: steps.concat([d2.note]), warn: !!d2.warn }, o || {});
    if (h.c.tpl === '板材') {
      const t = numsOf(parts[0] || '')[0], w = numsOf(parts[1] || '')[0], len = (parts[2] || '').toUpperCase();
      if (t == null) return { name, raw: text, fail: '没有识别出厚度，进入待归一队列' };
      steps.push('按“厚度*宽度*长度”拆开：厚度 ' + t + '，宽度 ' + (w == null ? '未填' : w) + (len ? '，长度 ' + (len === 'C' ? 'C（卷，不定尺）' : len + (numsOf(len).length ? ' mm（定尺）' : '')) : ''));
      const m1 = matchVal(name, n1, t);
      steps.push(m1.note);
      const m2 = matchVal(name, n2, w);
      return out(m1.v, m2, { warn: !!m1.warn || !!m2.warn, extra: len ? (len === 'C' ? '卷' : '定尺 ' + len) : '' });
    }
    if (SQ_PRODS.indexOf(name) >= 0) {
      const ns = numsOf(text);
      if (ns.length < 2) return { name, raw: text, fail: '没有识别出两个边长，进入待归一队列' };
      const a = Math.min(ns[0], ns[1]), b = Math.max(ns[0], ns[1]), spec = a + '*' + b, wall = ns.length >= 3 ? ns[2] : null;
      steps.push('按“边长*边长*壁厚”拆开：边长 ' + ns[0] + ' 和 ' + ns[1] + (wall == null ? '' : '，壁厚 ' + wall));
      steps.push(ns[0] > ns[1] ? '边长按“小边*大边”归一：' + ns[0] + '*' + ns[1] + ' 与 ' + spec + ' 是同一个规格' : '边长已是“小边*大边”的写法：' + spec);
      const g = SQ_GROUPS.find((x) => x.indexOf(spec) >= 0), inList = FLAT[name].sq.indexOf(spec) >= 0;
      if (!inList) return { name, raw: text, fail: spec + ' 不在' + name + '的标准规格清单内，进入待归一队列，由运营人员新增规格或对到已有规格', steps };
      if (g) steps.push(spec + ' 在规格合并组“' + g.join('/') + '”里，厂家端显示为“' + g.join('/') + '”一行');
      return out(g ? g.filter((m) => FLAT[name].sq.indexOf(m) >= 0).join('/') : spec, matchVal(name, n2, wall), { spec });
    }
    if (DN_PRODS.indexOf(name) >= 0) {
      const head = parts[0] || '', wall = parts.length >= 2 ? numsOf(parts[1])[0] : null, key = head.replace(/\s+/g, '').replace(/英寸|吋/g, '寸').replace(/″|”/g, '"');
      let hit = null, how = '';
      if (/^DN/i.test(key)) { hit = PIPE_DN.find((x) => x.dn === 'DN' + numsOf(key)[0]); how = '写的是公称口径，直接对到 ' + (hit ? hit.dn : ''); }
      else if (/寸|分|"/.test(key)) { hit = PIPE_DN.find((x) => x.names.some((nm) => nm.replace(/\s+/g, '') === key)); how = '写的是英制或俗称“' + head + '”，按对照表对到 ' + (hit ? hit.dn : ''); }
      else {
        const v = numsOf(key)[0], od = /^(Φ|外径|OD)/i.test(key);
        if (v != null) {
          const byOd = PIPE_DN.find((x) => x.ods.some((o) => Math.abs(o - v) <= DN_TOL.v + 1e-9)), byDn = od ? null : PIPE_DN.find((x) => x.dn === 'DN' + v);
          if (byOd && !byDn) { hit = byOd; how = '写的是外径 ' + v + '，与 ' + hit.dn + ' 的外径 ' + hit.ods.find((o) => Math.abs(o - v) <= DN_TOL.v + 1e-9) + ' 相差在 ±' + DN_TOL.v + ' mm 内，归到 ' + hit.dn + '（标准外径 ' + hit.ods[0] + '）'; }
          else if (byDn && !byOd) { hit = byDn; how = '数值 ' + v + ' 不是对照表里的外径，是公称口径的数值，对到 ' + hit.dn; }
          else if (byDn && byOd) return { name, raw: text, fail: '数值 ' + v + ' 既可能是公称口径 ' + byDn.dn + '，也可能是 ' + byOd.dn + ' 的外径，不自动归一，进入待归一队列，由运营人员确认', steps };
        }
      }
      if (!hit) return { name, raw: text, fail: '“' + head + '”没有对到公称口径：不是 DN、英制写法，也不在外径对照表的范围内，进入待归一队列', steps };
      if (FLAT[name].d1.indexOf(hit.dn) < 0) return { name, raw: text, fail: hit.dn + ' 不在' + name + '的标准规格清单内，进入待归一队列', steps: [how] };
      steps.push(how);
      return out(hit.dn, matchVal(name, n2, wall), { od: hit.ods[0] });
    }
    const od = numsOf(parts[0] || '')[0], wall = parts.length >= 2 ? numsOf(parts[1])[0] : null, spec = 'Φ' + od;
    if (od == null || FLAT[name].d1.indexOf(spec) < 0) return { name, raw: text, fail: (od == null ? '没有识别出外径' : '外径 ' + od + ' 不在' + name + '的标准规格清单内') + '，进入待归一队列' };
    steps.push(name + '按外径：外径 ' + od + ' 对到 ' + spec);
    return out(spec, matchVal(name, n2, wall));
  };
  /* 各品名的规格怎么定（给各端的说明用） */
  const flatRule = (name) => {
    const h = findProd(name);
    if (!h || !h.p.flat) return null;
    if (h.c.tpl === '板材') return { kind: 'plate', std: '厚度、宽度各按实际数值', text: '规格写法是“厚度*宽度*长度”，如 2.0*1250*C：厚度 2.0、宽度 1250，C 表示卷。厚度和宽度分开统计，都按标准取值表里的实际数值。', eg: ['2.0*1250*C', '5.75*1500*C'] };
    if (SQ_PRODS.indexOf(name) >= 0) return { kind: 'sq', std: '边长（小边*大边）', text: '规格写法是“边长*边长*壁厚”，如 50*100*2.75：规格 50*100、壁厚 2.75。100*50 与 50*100 是同一个规格，统一写成小边在前。用“/”连起来的（如 40*80/60*60）是平台设定的规格合并组，组内规格合在一行。', eg: ['50*100*2.75', '100*50*2.75', '60*60*2.75'] };
    if (DN_PRODS.indexOf(name) >= 0) return { kind: 'dn', std: '公称口径（内径）', text: '规格以公称口径（内径）为准，如 DN50。企业报外径（如 60*3.5、Φ60.3*3.5）或英制、俗称（如 2 寸）的，平台按对照表归到同一个公称口径。', eg: ['DN50*3.5', '60.3*3.5', '2寸*3.5'] };
    return { kind: 'od', std: '外径', text: '规格按外径，如 Φ108*4.5：规格 Φ108、壁厚 4.5。', eg: ['Φ108*4.5'] };
  };
  const allCats = categories.concat(nonSteel);
  const findProd = (name) => { let hit = null; allCats.forEach((c) => c.products.forEach((p) => { if (p.name === name) hit = { c, p }; })); return hit; };
  const unitOf = (name) => { const h = findProd(name); return h ? h.p.unit || h.c.unit : '吨'; };
  /* 某品名的统计维度。
     d1 为第一维度（建材、管材、型材、其他为规格，板材为厚度），fine 为单规格；d2 为第二维度的段（含“未分段”），没有则为 null。
     open：该大类标准化深度达到 L4 后，才按模板维度对上游披露（MD-23）；未达到的先采集、暂不披露。
     levels：披露层级，只沿模板的固定路径由细到粗（PV-77），不提供其他划分方式。每个层级带 tier：
       'seg' 属于多维查询的“规格段层级”，'spec' 属于“单规格层级”（UP-105）；cross 表示带第二维度，以交叉表展示。
       k 的取值：'x' 单规格 × 第二维度段；'spec' 单规格（不分第二维度）；'sx' 规格段 × 第二维度段；'seg' 规格段（不分第二维度）。
     segLevel：进入规格段层级时默认展示的层级。管材、板材带第二维度（'sx'），其余为 'seg'；没有配置单规格的型材品名以规格段 × 段为最细一层，也是 'sx'。
     specLevel：单规格层级默认展示的层级，没有配置单规格的品名为 null。defLevel：看板品类结构默认展示的层级。
     keepWall（PV-106，N-63）：管材先把规格合并到规格段、保留壁厚；此时不提供“规格（不分壁厚）” */
  const dimsOf = (name) => {
    const h = findProd(name);
    if (!h) return null;
    const { c, p } = h, tpl = DIM_TPL[c.tpl], x = DIM2[name], plate = c.tpl === '板材', flat = !!p.flat, sn = (nm) => (flat ? nm : nm + '段');
    const fineV = plate && !flat ? valGroups(name, tpl.dims[0].name, p.bands) : null, fine = flat ? null : plate ? fineV : FINE[name] || null;
    const d1 = { name: tpl.dims[0].name, segName: sn(tpl.dims[0].name), bands: p.bands, share: p.bandShare, fine, valOpen: !!fineV, unit: tpl.dims[0].unit };
    const d2 = x ? { name: x[0], segName: sn(x[0]), bands: x[1].concat([flat ? blankOf(x[0]) : UNBANDED]), share: x[2].map((s) => s * (1 - UNBANDED_SH)).concat([UNBANDED_SH]), unit: tpl.dims[1].unit } : null;
    if (d2) { d2.vals = flat ? null : valGroups(name, x[0], d2.bands); d2.valOpen = !!d2.vals; }
    const rowName = fine ? d1.name : d1.segName;
    const segX = !!d2 && DIM_OPT.segSecond.indexOf(c.tpl) >= 0, keepWall = !!d2 && !!fine && DIM_OPT.keep2.indexOf(c.tpl) >= 0;
    /* pipeVal：管材已开放壁厚取值；both：规格段 × 第二维度段与第一维度的具体取值两层都提供（DIM_OPT.crossBoth） */
    const pipeVal = keepWall && c.tpl === '管材' && d2.valOpen, both = !!d2 && !!fine && !keepWall && segX && DIM_OPT.crossBoth.indexOf(c.tpl) >= 0;
    const sxOn = !!d2 && (!fine || keepWall || both), valName = plate ? '厚度' : '';
    const levels = [];
    if (pipeVal) levels.push({ k: 'xv', t: d1.name + ' × ' + d2.name, tier: 'spec', cross: true, val: true, pick: 'd1' });
    if (plate && fine && d2 && d2.valOpen && DIM_OPT.plateSpec && both) levels.push({ k: 'xv', t: d1.name + ' × ' + d2.name, tier: 'spec', cross: true, val: true, pick: 'd2' });
    if (d2 && fine && !pipeVal) levels.push({ k: 'x', t: d1.name + ' × ' + d2.segName, tier: 'spec', cross: true, val: plate });
    if (fine && !keepWall) levels.push({ k: 'spec', t: d1.name + (d2 ? '（不分' + d2.name + '）' : ''), tier: 'spec', val: plate });
    if (pipeVal) levels.push({ k: 'sv', t: d1.segName + ' × ' + d2.name, tier: 'seg', cross: true, val: true });
    if (sxOn) levels.push({ k: 'sx', t: d1.segName + ' × ' + d2.segName, tier: 'seg', cross: true });
    levels.push({ k: 'seg', t: d1.segName + (d2 ? '（不分' + d2.name + '）' : ''), tier: 'seg' });
    const segLevel = sxOn ? 'sx' : 'seg', sp = levels.find((l) => l.tier === 'spec'), valOpen = pipeVal || (plate && !!fine);
    const specLevel = plate && fine ? 'spec' : sp ? sp.k : null;
    /* 该品名的披露层级路径（单链，自细到粗）；side 是与路径交叉、另外提供的一层（crossBoth） */
    const lt = (k) => levels.find((l) => l.k === k).t;
    const chain = both ? levels.filter((l) => l.k === 'xv' || l.k === 'x').map((l) => (l.k === 'xv' ? '具体规格（' + l.t + '）' : l.t)).concat(['【' + lt('spec') + '、' + lt('sx') + '】', lt('seg'), '品名']) : levels.map((l) => l.t).concat(['品名']);
    /* 开放到实际取值的维度名（MD-28）；valDim：页面上“按具体数值查看”的那个维度 */
    const valDims = [d1.valOpen ? d1.name : null, d2 && d2.valOpen ? d2.name : null].filter((v) => v);
    return { name, cat: c, p, tplKey: c.tpl, tpl, unit: p.unit || c.unit, steel: c.steel !== false, open: c.depth >= 'L4', d1, d2, rowName, levels, segX, keepWall, pipeVal, both, valOpen, valDims, flat,
      /* 品名之下这一级在页面上的叫法：不分段的品名直接叫“规格 × 壁厚”，其余叫规格段层级 */
      tierName: flat ? levels[0].t : '规格段层级', blank: d2 ? d2.bands[d2.bands.length - 1] : '',
      valDim: pipeVal ? d2.name : plate && fine ? d1.name : '', chain, pathText: chain.join(' → '), side: both ? lt('sx') : '',
      /* 并存层级中不能展开的行的标识（UP-98，V0.9）：板材“未按宽度展开”，型材“未按段展开” */
      closedText: both ? '未按' + (plate ? d2.name : '段') + '展开' : '', detailName: both ? lt('x') : '',
      segLevel, specLevel, defLevel: pipeVal ? 'sv' : valOpen ? specLevel : segX ? segLevel : levels[0].k,
      combo: DIM_OPT.d2Combo.byCat[c.name] || DIM_OPT.d2Combo.def, vcombo: DIM_OPT.valCombo.byProd[name] || DIM_OPT.valCombo.def };
  };
  const dimK = () => (window.STP && window.STP.PV ? window.STP.PV.k : 5);
  const sumOf = (a) => a.reduce((x, y) => x + y, 0);
  const pos2 = (i, len) => (len > 1 ? i / (len - 1) : 0.5);
  /* 某品名在示例数据池内的贡献企业数：钢材按品类占比推算，非钢材取配置值 */
  const dimN = (name) => { const d = dimsOf(name); return !d ? 0 : d.steel ? nOf(d.cat.share * d.p.share) : d.p.n; };
  /* 一组同父节点的成员做披露判定（PV-82）：
     全部满足则逐个披露；有不满足的，把它们与最小的可见成员合并为“其他（合并披露）”；
     合并后可单独展示的成员少于“上卷保留成员数”，或合并项仍不满足，则整组上卷到父节点（返回 rolled）。
     成员：{ v, n }。结果写回成员的 state：'ok' 或 'merged'。
     成员带 sup 的（PV-132：这个格子在这个地区被追加屏蔽）当作样本不足的成员处理，页面上不区分 */
  const judge = (items, nParent, k, keep) => {
    const bad = items.filter((x) => x.n < k || x.sup);
    items.forEach((x) => { x.state = 'ok'; });
    if (!bad.length) return { rolled: false, other: null };
    const vis = items.filter((x) => x.n >= k && !x.sup).sort((a, b) => a.v - b.v), grp = bad.slice();
    if (vis.length) grp.push(vis.shift());
    while (Math.min(nParent, sumOf(grp.map((x) => x.n))) < k && vis.length) grp.push(vis.shift());
    const nO = Math.min(nParent, sumOf(grp.map((x) => x.n)));
    if (vis.length < keep || nO < k) return { rolled: true, other: null };
    grp.forEach((x) => { x.state = 'merged'; });
    return { rolled: false, other: { v: sumOf(grp.map((x) => x.v)), n: nO, members: grp.map((x) => x.name) } };
  };
  /* 行合计、列合计都与给定值严格相等的整数交叉表，单元格的相对大小按权重 W（迭代比例拟合后取整）。
     用于“取值 × 第二维度段”与“规格段 × 第二维度段”两层同时提供的品名：两层的数必须对得上 */
  const fit2 = (W, R, C) => {
    let A = W.map((row) => row.slice());
    for (let it = 0; it < 24; it++) {
      A = A.map((row, r) => { const s = sumOf(row); return row.map((v) => (s ? v * R[r] / s : 0)); });
      const cs = C.map((_, j) => sumOf(A.map((row) => row[j])));
      A = A.map((row) => row.map((v, j) => (cs[j] ? v * C[j] / cs[j] : 0)));
    }
    const F = A.map((row) => row.map((v) => Math.floor(v + 1e-7)));
    const rd = R.map((v, r) => v - sumOf(F[r])), cd = C.map((v, j) => v - sumOf(F.map((row) => row[j])));
    const order = [];
    A.forEach((row, r) => row.forEach((v, j) => order.push([v - F[r][j], r, j])));
    order.sort((a, b) => b[0] - a[0]);
    for (let pass = 0; pass < 6; pass++) order.forEach(([f, r, j]) => { if (rd[r] > 0 && cd[j] > 0) { F[r][j]++; rd[r]--; cd[j]--; } });
    return F;
  };
  /* 按模板的固定路径生成披露结果。
     total、n：该品名在查询范围内的合计与贡献企业数；o.level：请求的层级（见 dimsOf 的 levels，缺省为最细；旧的 'x' 在没有单规格的品名上等同 'sx'）；
     o.segW：规格段的拆分权重（缺省为销量占比，库存传库存的占比）；o.nScale：地区、品牌筛选对企业数的缩放；o.seed：区分指标。
     o.sup：{ '第一维度成员|第二维度成员': 1 }，这个地区范围内被追加屏蔽的格子（PV-132），当作样本不足的格子合并或上卷；只对第一维度一级和它与第二维度的交叉起作用。
     相同的范围和层级得到相同的划分（PV-87），看板、查询、导出取同一结果。
     管材的单规格层级（keepWall，PV-106）：“规格 × 壁厚段”格子的父节点是它所在的“规格段 × 壁厚段”格子。
     先算出上一级的结果，再在每个可见的父格子之下判定各规格：不足的规格与同一规格段、同一壁厚段下最小的可见规格合并，
     或整组上卷到父格子。结果按规格段分组，组内按壁厚段逐列判定（colwise），不提供“规格（不分壁厚）”的行合计 */
  const dimTree = (name, total, n, o) => {
    o = o || {};
    const d = dimsOf(name), k = o.k || dimK(), keep = o.keep || window.STP.PV.rollKeep, sd = o.seed || '';
    if (!d) return null;
    const lv = d.levels.find((l) => l.k === o.level) || d.levels[0], level = lv.k, cross = !!lv.cross, bySpec = lv.tier === 'spec', colwise = cross && bySpec && d.keepWall;
    const nBase = dimN(name), sc = o.nScale != null ? o.nScale : (nBase ? n / nBase : 1);
    const segTot = split(total, o.segW || d.d1.share);
    const sh0 = d.steel ? d.cat.share * d.p.share : 0;
    /* 不分段的品名：每个规格的企业数按它在品名里的占比估算（示例），热门规格的企业多，冷门规格的少 */
    const segN = d.d1.share.map((s) => Math.min(n, d.flat ? Math.max(1, Math.round(n * Math.pow(s, 0.25) * 1.2)) : d.steel ? Math.round(nOf(sh0 * s) * sc) : Math.max(1, Math.round(n * Math.pow(s, 0.45)))));
    const cellsOf = (rowName, rowTot, rowN, i, len) => {
      const w = d.d2.bands.map((b, j) => (b === UNBANDED ? d.d2.share[j] * (0.7 + (hash(name + rowName + sd + 'u') % 60) / 100) : d.d2.share[j] * (0.6 + (hash(name + rowName + b + sd) % 80) / 100) * (0.4 + 1.4 * (1 - Math.abs(pos2(i, len) - pos2(j, d.d2.bands.length - 1))))));
      const vs = split(rowTot, w);
      return d.d2.bands.map((b, j) => ({ name: b, v: vs[j], n: vs[j] > 0 && rowTot > 0 ? Math.min(rowN, Math.max(1, Math.round(rowN * Math.pow(vs[j] / rowTot, 0.42)))) : 0 }));
    };
    const stat = { cellAll: 0, cellOk: 0, rowAll: 0, rowSplit: 0, rowRolled: 0, specAll: 0, specOk: 0, segAll: d.d1.bands.length, segRolled: 0 };
    const mkRow = (rowName, v, rn, i, len, kind) => {
      const r = { name: rowName, kind, total: v, n: rn, state: 'plain' };
      if (cross) {
        r.cells = cellsOf(rowName, v, rn, i, len);
        if (o.sup) r.cells.forEach((c) => { if (o.sup[rowName + '|' + c.name]) c.sup = true; });
        stat.rowAll++; stat.cellAll += r.cells.length; stat.cellOk += r.cells.filter((c) => c.n >= k && !c.sup).length;
        const j = judge(r.cells, rn, k, keep);
        if (j.rolled) { r.state = 'rolled'; stat.rowRolled++; } else { r.state = 'cells'; r.other = j.other; stat.rowSplit++; }
      }
      return r;
    };
    let groups;
    const nSpecAll = d.d1.fine ? sumOf(d.d1.fine.map((f) => f.length)) : 0;
    const specW = (vals) => vals.map((v, j) => (0.55 + (hash(name + v + sd) % 90) / 100) * (1.3 - Math.abs(pos2(j, vals.length) - 0.4)));
    /* ---- V0.8 实际取值（PV-108）。父节点下的各取值照常判定：不足的与最小的可见取值合并，或整组退回父节点；门槛不变（PV-111） */
    const vst = { all: 0, ok: 0 }, xst = { rows: 0, open: 0 };
    const childItems = (pc, names, key, ex) => {
      const ws = names.map((v) => (v === VAL_OTHER ? 0.2 : 0.5 + (hash(name + v + key + sd) % 120) / 100));
      const vs = split(pc.v, ws);
      return names.map((v, a) => ({ name: v, v: vs[a], n: vs[a] > 0 && pc.v > 0 ? Math.min(pc.n, Math.max(1, Math.round(pc.n * Math.pow(vs[a] / pc.v, ex || 0.38)))) : 0, state: 'up' }));
    };
    /* 一行（父节点）展开为若干取值格子，逐行判定 */
    const rowV = (rowName, v, rn, names, key, kind) => {
      const r = { name: rowName, kind, total: v, n: rn, state: 'cells', cells: childItems({ v, n: rn }, names, rowName + key, 0.3) };
      const j = judge(r.cells, rn, k, keep);
      if (j.rolled) r.state = 'rolled'; else { r.other = j.other; vst.ok += r.cells.filter((c) => c.state === 'ok').length; }
      return r;
    };
    if (level === 'sv') {
      /* 管材 规格段 × 壁厚：父节点是“规格段 × 壁厚段”的格子。按壁厚段分组，行是壁厚的具体数值，列是规格段，逐列判定 */
      const up = dimTree(name, total, n, Object.assign({}, o, { level: 'sx' }));
      if (up.prodRolled) return Object.assign(up, { level });
      const prow = up.groups[0].rows;
      groups = d.d2.bands.map((b, j) => {
        const mem = d.d2.vals[j], plain = !mem || mem.length < 2;
        const g = { seg: b, colwise: true, plain, noVal: plain && b !== UNBANDED, parent: { cells: prow.map((r) => (r.state === 'cells' ? r.cells[j] : { v: 0, n: 0, state: 'up' })) }, rows: plain ? [] : mem.map((v) => ({ name: v, kind: 'val', cells: [] })), others: [], colState: [] };
        prow.forEach((r, c) => {
          const pc = g.parent.cells[c];
          if (plain) { g.colState[c] = pc.state === 'ok' ? 'plain' : 'up'; g.others[c] = null; return; }
          const items = childItems(pc, mem, r.name + b);
          vst.all += items.length;
          if (pc.state !== 'ok') { g.colState[c] = 'up'; g.others[c] = null; }
          else {
            const jr = judge(items, pc.n, k, keep);
            if (jr.rolled) { items.forEach((x) => { x.state = 'up'; }); g.colState[c] = 'rolled'; g.others[c] = null; }
            else { g.colState[c] = jr.other ? 'merged' : 'ok'; g.others[c] = jr.other; vst.ok += items.filter((x) => x.state === 'ok').length; }
          }
          items.forEach((x, a) => g.rows[a].cells.push(x));
        });
        return g;
      });
      return { d, unit: d.unit, level, levelName: lv.t, upName: up.levelName, kind: 'sv', groups, prow, total, n, prodRolled: false, cols: prow.map((r) => r.name),
        hasOther: groups.some((g) => g.others.some((x) => x)) || prow.some((r) => r.other), anyRolled: groups.some((g) => g.colState.some((s) => s === 'rolled' || s === 'up')) || prow.some((r) => r.state === 'rolled'), stat: up.stat, vshare: vst };
    }
    if (level === 'xv' && d.pipeVal) {
      /* 管材 规格 × 壁厚：父节点是“规格段 × 壁厚”的格子。一次看一个规格段（pick）：行是壁厚的具体数值，列是该规格段下的各规格，逐行判定 */
      const sv = dimTree(name, total, n, Object.assign({}, o, { level: 'sv' }));
      if (sv.prodRolled) return Object.assign(sv, { level });
      const picks = sv.prow.filter((r) => !r.merged).map((r) => r.name), pick = picks.indexOf(o.pick) >= 0 ? o.pick : picks[0];
      const ci = sv.cols.indexOf(pick), pr = sv.prow[ci], specs = d.d1.fine[d.d1.bands.indexOf(pick)], sxName = sv.upName, segName = d.levels.find((l) => l.k === 'seg').t;
      const hd = { grp: d.d2.segName, row: d.d2.name, col: d.d1.name, grpUp: sxName, rowUp: sv.levelName, rowTotal: pick + ' × ' + d.d2.name, foot: pick + '（不分' + d.d2.name + '）合计', segUp: segName };
      if (pr.state !== 'cells') groups = [{ seg: pick, rolled: true, whole: true, total: pr.total, n: pr.n }];
      else {
        groups = sv.groups.map((g) => {
          const pc = g.parent.cells[ci], G = { seg: g.seg, total: pc.v, n: pc.n, rows: [] };
          vst.all += (g.plain ? 1 : g.rows.length) * specs.length;
          if (pc.state !== 'ok') return Object.assign(G, { rolled: true, gone: true });
          if (g.plain || g.colState[ci] === 'rolled') return Object.assign(G, { rolled: true, plain: g.plain });
          g.rows.forEach((r) => { const c = r.cells[ci]; if (c.state === 'ok') G.rows.push(rowV(r.name, c.v, c.n, specs, pick, 'val')); });
          if (g.others[ci]) G.rows.push({ name: '其他（合并披露）', kind: 'other', merged: true, members: g.others[ci].members, total: g.others[ci].v, n: g.others[ci].n, state: 'rolled' });
          return G;
        }).filter((G) => !G.gone);
        if (pr.other) groups.push({ seg: '其他' + d.d2.segName, rolled: true, merged: true, members: pr.other.members, total: pr.other.v, n: pr.other.n });
      }
      return { d, unit: d.unit, level, levelName: lv.t, kind: 'pxv', pick, picks, hd, groups, total: pr.total, n: pr.n, prodRolled: false, cols: specs,
        hasOther: groups.some((g) => (g.rows || []).some((r) => r.other)), anyRolled: groups.some((g) => g.rolled || g.rows.some((r) => r.state === 'rolled' || r.merged)), stat, vshare: vst };
    }
    if (level === 'xv') {
      /* 板材 厚度 × 宽度（具体规格，如 5.75 × 1500）：父节点是“厚度 × 宽度段”的格子。一次看一个宽度段（pick）：行是具体厚度，列是该宽度段下的各宽度，逐行判定 */
      const xt = dimTree(name, total, n, Object.assign({}, o, { level: 'x' }));
      if (xt.prodRolled) return Object.assign(xt, { level });
      const picks = d.d2.bands.filter((b, j) => d.d2.vals[j] && d.d2.vals[j].length > 1), pick = picks.indexOf(o.pick) >= 0 ? o.pick : picks[0], j = d.d2.bands.indexOf(pick), mem = d.d2.vals[j];
      const hd = { grp: d.d1.segName, row: d.d1.name, col: d.d2.name, grpUp: d.levels.find((l) => l.k === 'seg').t, rowUp: xt.levelName, rowTotal: d.d1.name + ' × ' + pick, noFoot: true };
      groups = xt.groups.map((g) => {
        vst.all += d.d1.fine[d.d1.bands.indexOf(g.seg)].length * mem.length;
        if (g.rolled) return Object.assign({}, g);
        return { seg: g.seg, total: g.total, n: g.n, rows: g.rows.map((r) => {
          const c = r.state === 'cells' ? r.cells[j] : null;
          xst.rows += r.state === 'cells' ? 1 : 0;
          if (r.state === 'closed') return { name: r.name, kind: r.kind, merged: r.merged, members: r.members, total: r.total, n: r.n, state: 'closed' };
          if (!c) return { name: r.name, kind: r.kind, merged: r.merged, members: r.members, total: r.total, n: r.n, state: 'rolled', up2: true };
          if (c.state !== 'ok') return { name: r.name, kind: r.kind, merged: r.merged, members: r.members, total: 0, n: 0, state: 'rolled', na: true };
          const rv = Object.assign(rowV(r.name, c.v, c.n, mem, pick, r.kind), { merged: r.merged, members: r.members });
          if (rv.state === 'cells') xst.open++;
          return rv;
        }) };
      });
      return { d, unit: d.unit, level, levelName: lv.t, kind: 'bxv', pick, picks, hd, groups, total, n, prodRolled: false, cols: mem,
        hasOther: groups.some((g) => (g.rows || []).some((r) => r.other)), anyRolled: groups.some((g) => g.rolled || g.rows.some((r) => r.state === 'rolled' || r.merged)), stat, vshare: vst, expand: xst };
    }
    if (colwise) {
      const up = dimTree(name, total, n, Object.assign({}, o, { level: 'sx' }));
      if (up.prodRolled) return Object.assign(up, { level, colwise: true });
      const nb = d.d2.bands.length;
      groups = up.groups[0].rows.map((pr) => {
        if (pr.merged) return { seg: '其他（合并披露）', merged: true, members: pr.members, total: pr.total, n: pr.n, rolled: true, colwise: true };
        const i = d.d1.bands.indexOf(pr.name), vals = d.d1.fine[i], ws = specW(vals);
        const g = { seg: pr.name, total: pr.total, n: pr.n, colwise: true, parent: pr, rows: [], others: [], colState: [] };
        stat.specAll += vals.length;
        if (pr.state === 'rolled') { g.rolled = true; stat.segRolled++; stat.rowAll += nb; stat.rowRolled += nb; stat.cellAll += vals.length * nb; return g; }
        g.rows = vals.map((v) => ({ name: v, kind: 'spec', cells: [] }));
        d.d2.bands.forEach((b, j) => {
          const pc = pr.cells[j], tilt = (a) => 0.45 + 1.3 * (1 - Math.abs(pos2(a, vals.length) - pos2(j, nb - 1)));
          const vs = split(pc.v, vals.map((v, a) => ws[a] * (0.5 + (hash(name + v + b + sd + 'c') % 100) / 100) * (b === UNBANDED ? 1 : tilt(a))));
          const items = vals.map((v, a) => ({ name: v, v: vs[a], n: vs[a] > 0 && pc.v > 0 ? Math.min(pc.n, Math.max(1, Math.round(pc.n * Math.pow(vs[a] / pc.v, 0.4)))) : 0, state: 'up' }));
          stat.rowAll++; stat.cellAll += items.length;
          if (pc.state !== 'ok') { g.colState[j] = 'up'; g.others[j] = null; stat.rowRolled++; }
          else {
            const jr = judge(items, pc.n, k, keep);
            if (jr.rolled) { items.forEach((c) => { c.state = 'up'; }); g.colState[j] = 'rolled'; g.others[j] = null; stat.rowRolled++; }
            else { g.colState[j] = jr.other ? 'merged' : 'ok'; g.others[j] = jr.other; stat.rowSplit++; stat.cellOk += items.filter((c) => c.state === 'ok').length; }
          }
          items.forEach((c, a) => g.rows[a].cells.push(c));
        });
        stat.specOk += g.rows.filter((r) => r.cells.some((c) => c.state === 'ok')).length;
        return g;
      });
      return { d, unit: d.unit, level, levelName: lv.t, upName: d.levels.find((l) => l.k === 'sx').t, colwise: true, groups, total, n, prodRolled: false, cols: d.d2.bands,
        hasOther: groups.some((g) => g.parent && g.parent.other), anyRolled: groups.some((g) => g.rolled || g.colState.some((s) => s !== 'ok')), stat };
    }
    if (bySpec) {
      /* 第一维度到单规格：逐个规格段处理其下的规格 */
      let idx = 0;
      /* 各规格段在品名之下是否单独可见（列方向的“规格段 × 第二维度段”只对可见的规格段提供） */
      const segVis = (() => { const ss = d.d1.bands.map((b, i) => ({ name: b, v: segTot[i], n: segN[i] })); const jj = judge(ss, n, k, keep); return ss.map((s) => !jj.rolled && s.state === 'ok'); })();
      groups = d.d1.bands.map((b, i) => {
        const vals = d.d1.fine[i];
        const vs = split(segTot[i], specW(vals));
        const specs = vals.map((v, j) => ({ name: v, v: vs[j], n: Math.min(segN[i], Math.max(1, Math.round(segN[i] * Math.pow(vs[j] / Math.max(1, segTot[i]), 0.36)))), at: idx + j }));
        idx += vals.length;
        stat.specAll += specs.length; stat.specOk += specs.filter((s) => s.n >= k).length;
        const g = { seg: b, total: segTot[i], n: segN[i], rows: [] };
        const j = segN[i] < k ? { rolled: true } : judge(specs, segN[i], k, keep);
        vst.all += specs.length * (cross ? d.d2.bands.length : 1);
        if (j.rolled) { g.rolled = true; stat.segRolled++; return g; }
        /* 并存层级（PV-113、PV-114）。两个方向各自判定：行方向是上面的 specs（具体厚度或规格），列方向是“规格段 × 第二维度段”这一行的各段。
           列方向整组上卷，或这个规格段在列方向上没有单独显示时，行方向按单链处理（沿用下面的逐行判定） */
        const colTot = cross && d.both ? cellsOf(b, segTot[i], segN[i], i, d.d1.bands.length) : null;
        if (colTot && segVis[i] && !judge(colTot, segN[i], k, keep).rolled) {
          const disp = specs.filter((s) => s.state === 'ok').map((s) => ({ name: s.name, kind: 'spec', total: s.v, n: s.n, at: s.at }));
          if (j.other) disp.push({ name: '其他（合并披露）', kind: 'other', merged: true, members: j.other.members, total: j.other.v, n: j.other.n, at: idx });
          /* 交叉明细的数：行合计、列合计分别等于两个方向已发布的数 */
          const F = fit2(disp.map((r) => cellsOf(r.name, r.total, r.n, r.at, nSpecAll).map((c) => c.v + 0.5)), disp.map((r) => r.total), colTot.map((c) => c.v));
          const okJ = colTot.map((c, jj) => (c.state === 'ok' ? jj : -1)).filter((v) => v >= 0), mgJ = colTot.map((c, jj) => (c.state === 'merged' ? jj : -1)).filter((v) => v >= 0);
          const nCell = (r, v) => (v > 0 && r.total > 0 ? Math.min(r.n, Math.max(1, Math.round(r.n * Math.pow(v / r.total, 0.3)))) : 0);
          g.rows = disp.map((r, a) => {
            r.cells = d.d2.bands.map((b2, jj) => ({ name: b2, v: F[a][jj], n: nCell(r, F[a][jj]), state: colTot[jj].state }));
            const mv = sumOf(mgJ.map((jj) => F[a][jj]));
            r.other = mgJ.length ? { v: mv, n: nCell(r, mv), members: mgJ.map((jj) => d.d2.bands[jj]) } : null;
            /* 列方向的成员：单独可见的段各算一个，合并披露的段合起来算一个（PV-114 之 1） */
            r.mem = okJ.map((jj) => r.cells[jj]).concat(r.other ? [r.other] : []);
            /* 整行处理（PV-114 之 2）：有数据的格子全部满足门槛，这一行才展开；不做行内合并 */
            r.state = r.mem.every((c) => !c.v || c.n >= k) ? 'cells' : 'closed';
            return r;
          });
          /* 补充处理（PV-114 之 3）：不展开的行不能只有一行，这些行在每个成员列上的合计也要满足门槛；
             不满足时把可以展开的行按合计从小到大逐行改为不展开，直到满足或全部不展开 */
          const closed = () => g.rows.filter((r) => r.state === 'closed');
          const colsOK = () => { const U = closed(); return !U.length || U[0].mem.every((_, c) => { const vs = U.map((r) => r.mem[c]), v = sumOf(vs.map((x) => x.v)); if (!v) return true; const ns = vs.map((x) => x.n), mx = Math.max.apply(null, ns); return mx + Math.round(0.35 * (sumOf(ns) - mx)) >= k; }); };
          let open = g.rows.filter((r) => r.state === 'cells').sort((x, y) => x.total - y.total || x.at - y.at);
          while (open.length && (closed().length === 1 || !colsOK())) { open.shift().state = 'closed'; g.extra = (g.extra || 0) + 1; }
          g.rows.forEach((r) => { if (r.state === 'closed') r.other = null; });
          g.both = true;
          g.rows.forEach((r) => { stat.rowAll++; stat.cellAll += r.mem.length; if (r.state === 'closed') stat.rowRolled++; else { stat.rowSplit++; stat.cellOk += r.mem.length; vst.ok += r.cells.length; } });
          xst.rows += g.rows.length; xst.open += g.rows.filter((r) => r.state === 'cells').length;
          return g;
        }
        g.rows = specs.filter((s) => s.state === 'ok').map((s) => mkRow(s.name, s.v, s.n, s.at, nSpecAll, 'spec'));
        vst.ok += cross ? sumOf(g.rows.map((r) => (r.state === 'cells' ? r.cells.filter((c) => c.state === 'ok').length : 0))) : g.rows.length;
        if (j.other) g.rows.push({ name: '其他（合并披露）', kind: 'other', merged: true, members: j.other.members, total: j.other.v, n: j.other.n, state: cross ? 'rolled' : 'plain' });
        return g;
      });
    } else {
      /* 第一维度到段：各段作为同一父节点（品名）下的成员 */
      const segs = d.d1.bands.map((b, i) => ({ name: b, v: segTot[i], n: segN[i], i, sup: !!(o.sup && o.sup[b + '|']) }));
      const j = judge(segs, n, k, keep);
      if (j.rolled) return { d, unit: d.unit, level, levelName: '品名', prodRolled: true, groups: [], total, n, cols: [], stat: Object.assign(stat, { segRolled: stat.segAll }) };
      const rows = segs.filter((s) => s.state === 'ok').map((s) => mkRow(s.name, s.v, s.n, s.i, segs.length, 'seg'));
      if (j.other) rows.push({ name: '其他（合并披露）', kind: 'other', merged: true, members: j.other.members, total: j.other.v, n: j.other.n, state: cross ? 'rolled' : 'plain' });
      groups = [{ seg: null, total, n, rows }];
    }
    /* 单规格层级下，规格段本身不满足门槛的，整段上卷；全部规格段都上卷时，结果只到规格段 */
    return {
      d, unit: d.unit, level, levelName: lv.t, groups, total, n, prodRolled: false,
      cols: cross ? d.d2.bands : [], hasOther: groups.some((g) => g.rows.some((r) => r.other)),
      anyRolled: groups.some((g) => g.rolled || g.rows.some((r) => r.state === 'rolled' || r.merged)),
      stat, vshare: bySpec ? vst : null, both: bySpec && cross && d.both, extra: sumOf(groups.map((g) => g.extra || 0)), expand: bySpec && cross && d.both ? xst : null,
    };
  };
  /* 把披露结果摊平成行，供导出预览与图表使用：每行带披露层级（单规格、段、已上卷） */
  /* 不分段的品名：每一行就是实际取值，披露层级列不写“段” */
  const dimFlat = (t) => { const out = dimFlatRaw(t); if (t.d.flat) out.forEach((r) => { r.lv = r.lv === '段' ? (r.d2 ? '实际取值' : t.d.d1.name + '合计') : r.lv.replace('段（合并披露）', '合并披露'); }); return out; };
  const dimFlatRaw = (t) => {
    const out = [], d = t.d;
    if (t.prodRolled) return [{ seg: '—', name: d.name, d2: '—', v: t.total, n: t.n, lv: '已上卷（品名）' }];
    const segPlain = d.levels.find((l) => l.k === 'seg').t, okc = (c) => c.state === 'ok';
    if (t.kind === 'sv') {
      t.prow.forEach((pr, c) => {
        const S = pr.name;
        if (pr.state !== 'cells') { out.push({ seg: S, name: '—', d2: '—', v: pr.total, n: pr.n, lv: pr.merged ? '合并披露（' + segPlain + '）' : '已上卷（' + segPlain + '）' }); return; }
        t.groups.forEach((g) => {
          const pc = g.parent.cells[c], cs = g.colState[c];
          if (pc.state !== 'ok') return;
          if (cs === 'plain') out.push({ seg: S, name: '—', d2: g.seg, v: pc.v, n: pc.n, lv: '段' });
          else if (cs === 'rolled') out.push({ seg: S, name: '—', d2: g.seg, v: pc.v, n: pc.n, lv: '已上卷（' + t.upName + '）' });
          else {
            g.rows.forEach((r) => { const x = r.cells[c]; if (okc(x)) out.push({ seg: S, name: '—', d2: r.name === VAL_OTHER ? g.seg + ' ' + VAL_OTHER : r.name, v: x.v, n: x.n, lv: '实际取值' }); });
            if (g.others[c]) out.push({ seg: S, name: '—', d2: g.seg + ' 其他（合并披露）', v: g.others[c].v, n: g.others[c].n, lv: '合并披露' });
          }
        });
        if (pr.other) out.push({ seg: S, name: '—', d2: '其他（合并披露）', v: pr.other.v, n: pr.other.n, lv: '段（合并披露）' });
      });
      return out;
    }
    if (t.kind === 'pxv') {
      t.groups.forEach((g) => {
        if (g.whole) { out.push({ seg: g.seg, name: '—', d2: '—', v: g.total, n: g.n, lv: '已上卷（' + t.hd.segUp + '）' }); return; }
        if (g.rolled) { out.push({ seg: t.pick, name: '—', d2: g.merged ? '其他（合并披露）' : g.seg, v: g.total, n: g.n, lv: g.merged ? '段（合并披露）' : g.plain ? '段' : '已上卷（' + t.hd.grpUp + '）' }); return; }
        g.rows.forEach((r) => {
          const w = r.name === VAL_OTHER ? g.seg + ' ' + VAL_OTHER : r.name;
          if (r.state === 'cells') {
            r.cells.filter(okc).forEach((c) => out.push({ seg: t.pick, name: c.name, d2: w, v: c.v, n: c.n, lv: '实际取值' }));
            if (r.other) out.push({ seg: t.pick, name: '其他（合并披露）', d2: w, v: r.other.v, n: r.other.n, lv: '合并披露' });
          } else out.push({ seg: t.pick, name: '—', d2: r.merged ? g.seg + ' 其他（合并披露）' : w, v: r.total, n: r.n, lv: r.merged ? '合并披露' : '已上卷（' + t.hd.rowUp + '）' });
        });
      });
      return out;
    }
    if (t.kind === 'bxv') {
      t.groups.forEach((g) => {
        if (g.rolled) { out.push({ seg: g.seg, name: '—', d2: '—', v: g.total, n: g.n, lv: '已上卷（' + segPlain + '）' }); return; }
        g.rows.forEach((r) => {
          if (r.na) return;
          if (r.state === 'closed') { out.push({ seg: g.seg, name: r.merged ? '其他（合并披露）' : r.name, d2: '—', v: r.total, n: r.n, lv: '未展开' }); return; }
          if (r.up2) { out.push({ seg: g.seg, name: r.merged ? '其他（合并披露）' : r.name, d2: '—', v: r.total, n: r.n, lv: r.merged ? '合并披露' : '已上卷（' + d.d1.name + '）' }); return; }
          if (r.state === 'cells') {
            r.cells.filter(okc).forEach((c) => out.push({ seg: g.seg, name: r.name, d2: c.name === VAL_OTHER ? t.pick + ' ' + VAL_OTHER : c.name, v: c.v, n: c.n, lv: r.merged ? '合并披露' : c.name === VAL_OTHER ? '实际取值' : '具体规格' }));
            if (r.other) out.push({ seg: g.seg, name: r.name, d2: '其他（合并披露）', v: r.other.v, n: r.other.n, lv: '合并披露' });
          } else out.push({ seg: g.seg, name: r.name, d2: t.pick, v: r.total, n: r.n, lv: '已上卷（' + t.hd.rowUp + '）' });
        });
      });
      return out;
    }
    t.groups.forEach((g) => {
      if (g.rolled) { out.push({ seg: g.seg, name: '—', d2: '—', v: g.total, n: g.n, lv: g.merged ? '合并披露（' + segPlain + '）' : '已上卷（' + segPlain + '）' }); return; }
      if (g.colwise) {
        t.cols.forEach((b, j) => {
          const pc = g.parent.cells[j];
          if (g.colState[j] === 'rolled') out.push({ seg: g.seg, name: '—', d2: b, v: pc.v, n: pc.n, lv: '已上卷（' + t.upName + '）' });
          else if (g.colState[j] !== 'up') {
            g.rows.forEach((r) => { const c = r.cells[j]; if (c.state === 'ok') out.push({ seg: g.seg, name: r.name, d2: b, v: c.v, n: c.n, lv: '实际取值' }); });
            if (g.others[j]) out.push({ seg: g.seg, name: '其他（合并披露）', d2: b, v: g.others[j].v, n: g.others[j].n, lv: '合并披露' });
          }
        });
        if (g.parent.other) out.push({ seg: g.seg, name: '—', d2: '其他（合并披露）', v: g.parent.other.v, n: g.parent.other.n, lv: '已上卷（' + t.upName + '，合并披露）' });
        return;
      }
      g.rows.forEach((r) => {
        const base = { seg: g.seg || (r.kind === 'seg' ? r.name : r.merged ? r.name : '—'), name: r.kind === 'seg' || (r.merged && !g.seg) ? '—' : r.name };
        if (r.state === 'cells') {
          r.cells.filter((c) => c.state === 'ok').forEach((c) => out.push(Object.assign({ d2: c.name, v: c.v, n: c.n, lv: r.kind === 'spec' ? '实际取值' : '段' }, base)));
          if (r.other) out.push(Object.assign({ d2: '其他（合并披露）', v: r.other.v, n: r.other.n, lv: '段（合并披露）' }, base));
        } else if (r.state === 'closed') out.push(Object.assign({ d2: '—', v: r.total, n: r.n, lv: '未展开' }, base, r.merged ? { name: '其他（合并披露）' } : {}));
        else out.push(Object.assign({ d2: d.d2 && t.cols.length ? '—' : '', v: r.total, n: r.n, lv: r.merged ? '合并披露' : r.state === 'rolled' ? '已上卷（' + (r.kind === 'seg' ? d.d1.segName : d.d1.name) + '）' : r.kind === 'seg' ? '段' : '实际取值' }, base));
      });
    });
    return out;
  };
  /* 品类维度条件与其他行维度组合时，某一行的取值（PV-107）：
     该行范围内，所选成员在路径上各自可见的格子之和；被屏蔽、被合并或已上卷的成员不计入。
     只选第二维度的成员时，按各规格段下可见的格子求和，不另算“品名 × 第二维度段”。所选成员恰好是父节点的全部成员时，按父节点整体计算。
     segs、d2s：所选的规格段和第二维度段（空数组表示不限）。返回 v 合计、n 贡献企业数的估计（只用于区间展示）、
     picked 所选成员数、miss 因样本不足未计入的成员数；whole 表示没有实际收窄 */
  /* 并存层级的展开情况（UP-109、OP-24）：交叉明细有多少行可以展开；已展开的交叉明细格子里，有多少可以看到具体规格 */
  const expandStat = (name, total, n, o) => {
    const d = dimsOf(name);
    if (!d || !d.both) return null;
    const tx = dimTree(name, total, n, Object.assign({}, o || {}, { level: 'x' })), ex = tx.expand || { rows: 0, open: 0 };
    const out = { detail: d.detailName, closedText: d.closedText, rows: ex.rows, open: ex.open, spec: null };
    if (d.levels.some((l) => l.k === 'xv')) {
      out.spec = { name: d.levels.find((l) => l.k === 'xv').t, cells: 0, open: 0 };
      d.d2.bands.forEach((bn, j) => { if (!d.d2.vals || !d.d2.vals[j]) return; const t = dimTree(name, total, n, Object.assign({}, o || {}, { level: 'xv', pick: bn })); if (t.expand) { out.spec.cells += t.expand.rows; out.spec.open += t.expand.open; } });
    }
    return out;
  };
  const dimPick = (name, total, n, o) => {
    o = o || {};
    const d = dimsOf(name), segs = o.segs || [], d2s = o.d2s || [];
    const allSeg = !segs.length || d.d1.bands.every((b) => segs.indexOf(b) >= 0);
    const allD2 = !d.d2 || !d2s.length || d.d2.bands.every((b) => d2s.indexOf(b) >= 0);
    const v1s = d.d1.valOpen ? o.v1s || [] : [], v2s = d.pipeVal ? o.v2s || [] : [], w2s = !d.pipeVal && d.d2 && d.d2.valOpen && d.levels.some((l) => l.k === 'xv') ? o.v2s || [] : [];
    if (allSeg && allD2 && !v1s.length && !v2s.length && !w2s.length) return { v: total, n, picked: 0, miss: 0, whole: true };
    const selSeg = allSeg ? d.d1.bands : d.d1.bands.filter((b) => segs.indexOf(b) >= 0), cells = [], units = {};
    let picked = 0, miss = 0;
    /* 每取一个格子登记一次（N-86 地区方向的追加屏蔽按格子逐个比较各地区）：key 为“第一维度成员|第二维度成员”；
       c 为可见的格子，不可见时传 null。同一个 key 下可以有几个子格子（型材在规格段之下按规格取数时） */
    const take = (key, c) => {
      const u = units[key] || (units[key] = { key, v: 0, ns: [], ok: false, cnt: 0, miss: 0 });
      picked++; u.cnt++;
      if (c) { cells.push(c); u.v += c.v; u.ns.push(c.n); u.ok = true; } else { miss++; u.miss++; }
    };
    const done = () => { const ns = cells.map((c) => c.n), mx = ns.length ? Math.max.apply(null, ns) : 0; return { v: sumOf(cells.map((c) => c.v)), n: cells.length ? Math.min(n, mx + Math.round(0.35 * (sumOf(ns) - mx))) : 0, picked, miss, whole: false, units }; };
    /* 按实际取值设条件（UP-108、PV-116）：所选条件对应哪一层，就取哪一层可见的格子求和；各层之间不互相补差。
       管材选壁厚的具体数值：在“规格段 × 壁厚”上逐格取。
       板材：只选具体厚度，取“具体厚度”；具体厚度加宽度段，取交叉明细，未展开的行不计入；选了具体宽度，取具体规格（没有选厚度的按全部厚度） */
    const inSeg = (u) => { const i = d.d1.fine.findIndex((f) => f.indexOf(u) >= 0); return i >= 0 && (allSeg || segs.indexOf(d.d1.bands[i]) >= 0); };
    if (w2s.length) {
      const byBand = {};
      w2s.forEach((w) => { const j = d.d2.vals.findIndex((m) => m && m.indexOf(w) >= 0); if (j >= 0) (byBand[d.d2.bands[j]] = byBand[d.d2.bands[j]] || []).push(w); });
      Object.keys(byBand).forEach((bn) => {
        const t = dimTree(name, total, n, Object.assign({}, o, { level: 'xv', pick: bn }));
        const thk = v1s.length ? v1s.filter(inSeg) : [].concat.apply([], d.d1.fine.map((f, i) => (allSeg || segs.indexOf(d.d1.bands[i]) >= 0 ? f.filter((u) => u !== VAL_OTHER) : [])));
        thk.forEach((u) => {
          let row = null;
          if (!t.prodRolled) t.groups.forEach((g) => { if (!g.rolled) { const r = g.rows.find((x) => x.name === u && !x.merged); if (r) row = r; } });
          byBand[bn].forEach((w) => { const c = row && row.state === 'cells' ? row.cells.find((x) => x.name === w) : null; take(u + '|' + w, c && c.state === 'ok' ? c : null); });
        });
      });
      return done();
    }
    if (v2s.length) {
      const t = dimTree(name, total, n, Object.assign({}, o, { level: 'sv' }));
      selSeg.forEach((b) => {
        const c = t.prodRolled ? -1 : t.cols.indexOf(b);
        v2s.forEach((u) => { let hit = null; if (c >= 0) t.groups.forEach((g) => { const r = g.rows.find((x) => x.name === u); if (r && r.cells[c].state === 'ok') hit = r.cells[c]; }); take(b + '|' + u, hit); });
      });
      return done();
    }
    if (v1s.length) {
      const sel2 = allD2 ? null : d.d2.bands.filter((b) => d2s.indexOf(b) >= 0), t = dimTree(name, total, n, Object.assign({}, o, { level: sel2 ? 'x' : 'spec' }));
      v1s.filter(inSeg).forEach((u) => {
        let row = null;
        if (!t.prodRolled) t.groups.forEach((g) => { if (!g.rolled) { const r = g.rows.find((x) => x.name === u && !x.merged); if (r) row = r; } });
        if (!sel2) { take(u + '|', row ? { v: row.total, n: row.n } : null); return; }
        sel2.forEach((b2) => { const c = row && row.state === 'cells' ? row.cells.find((x) => x.name === b2) : null; take(u + '|' + b2, c && c.state === 'ok' ? c : null); });
      });
      return done();
    }
    if (allD2) {
      const t = dimTree(name, total, n, Object.assign({}, o, { level: 'seg' }));
      selSeg.forEach((b) => { const r = t.prodRolled ? null : t.groups[0].rows.find((x) => x.name === b); take(b + '|', r ? { v: r.total, n: r.n } : null); });
    } else {
      const sel2 = d.d2.bands.filter((b) => d2s.indexOf(b) >= 0), xl = d.levels.find((l) => l.cross && l.tier === 'seg') || d.levels.find((l) => l.cross);
      const t = dimTree(name, total, n, Object.assign({}, o, { level: xl.k }));
      selSeg.forEach((b) => {
        /* 规格段 × 第二维度段的可见格子。型材配置了单规格的品名，第二维度在单规格一级：成员是该规格段下的各规格 × 所选段，
           整行上卷、被合并的规格和不可见的格子都算未计入；规格段整段上卷时按所选段数计 */
        const rows = t.prodRolled ? [] : xl.tier === 'seg' ? t.groups[0].rows.filter((x) => x.name === b) : (t.groups.find((g) => g.seg === b && !g.rolled) || { rows: [] }).rows;
        if (!rows.length) { sel2.forEach((b2) => take(b + '|' + b2, null)); return; }
        rows.forEach((r) => sel2.forEach((b2) => {
          const c = r.state === 'cells' ? r.cells.find((x) => x.name === b2) : null;
          take(b + '|' + b2, c && c.state === 'ok' ? { v: c.v, n: c.n } : null);
        }));
      });
    }
    return done();
  };
  /* 由 dimPick 登记的格子重新求和，skip 里的格子不计入（N-86 地区方向：被追加屏蔽的格子与样本不足的格子一样算“未计入”） */
  const dimPickSum = (ps, n, skip) => {
    const ns = []; let v = 0, picked = 0, miss = 0;
    Object.keys(ps.units).forEach((k) => { const u = ps.units[k]; picked += u.cnt; if (!u.ok || (skip && skip[k])) { miss += u.cnt; return; } miss += u.miss; v += u.v; u.ns.forEach((x) => ns.push(x)); });
    const mx = ns.length ? Math.max.apply(null, ns) : 0;
    return { v, n: ns.length ? Math.min(n, mx + Math.round(0.35 * (sumOf(ns) - mx))) : 0, picked, miss, whole: false, units: ps.units };
  };
  /* 一个品名在一个范围内全部“第一维度成员”和“第一维度成员 × 第二维度成员”格子的可见情况，结构同 dimPick 的 units（PV-132 逐格比较上下级地区用） */
  const dimCells = (name, total, n, o) => {
    o = o || {};
    const d = dimsOf(name), units = {};
    const put = (key, c) => { units[key] = { key, v: c ? c.v : 0, ns: c ? [c.n] : [], ok: !!c, cnt: 1, miss: c ? 0 : 1 }; };
    const t = dimTree(name, total, n, Object.assign({}, o, { level: 'seg' }));
    d.d1.bands.forEach((b) => { const r = t.prodRolled ? null : t.groups[0].rows.find((x) => x.name === b); put(b + '|', r ? { v: r.total, n: r.n } : null); });
    const xl = d.d2 ? d.levels.find((l) => l.cross && l.tier === 'seg') : null;
    if (xl) {
      const tx = dimTree(name, total, n, Object.assign({}, o, { level: xl.k }));
      d.d1.bands.forEach((b) => {
        const r = tx.prodRolled ? null : tx.groups[0].rows.find((x) => x.name === b);
        d.d2.bands.forEach((b2) => { const c = r && r.state === 'cells' ? r.cells.find((x) => x.name === b2) : null; put(b + '|' + b2, c && c.state === 'ok' ? { v: c.v, n: c.n } : null); });
      });
    }
    return { whole: false, units };
  };
  /* PV-132 地区方向的追加屏蔽（已确认 N-86）。parent：上级地区的取数结果；rows：[{ name, ps, raw }]，同一上级之下全部下级地区，
     ps 是按披露规则取到的结果，raw 是不做披露判定时的结果（只在这里用来判断“有没有货”和估算被隐藏部分的企业数，不展示）。都是 dimPick 或 dimCells 的返回值。
     一个格子在上级可见，有货的下级里有不可见的，并且这些不可见的下级不足两个、或合起来的企业数达不到 k 时：
     把它在数值最小的可见下级里也标为不单独显示，仍不满足的继续隐藏下一个最小的，直到被隐藏的下级不少于两个并且合计达到 k。数值相同的取排在前面的地区，结果固定。
     pre：{ 格子 key: 1 }，上级自己被追加屏蔽的格子，下级一律跟着不显示（PV-132 之 3）。
     返回 { 地区名: { 格子 key: 1 } }。页面上不区分一个格子是样本不足还是被追加屏蔽。
     示例数据没有单家企业的数，优势度门槛（PV-03）在这里不模拟 */
  const geoExtra = (parent, rows, pre) => {
    const out = {}, K = dimK(), mark = (nm, k) => { (out[nm] = out[nm] || {})[k] = 1; };
    if (!DIM_OPT.geoSup.on || !parent || parent.whole) return out;
    const nOfU = (u) => (u && u.ns.length ? Math.max.apply(null, u.ns) : 0);
    Object.keys(parent.units).forEach((k) => {
      const has = rows.filter((r) => r.ps && !r.ps.whole && r.ps.units[k]);
      if (!parent.units[k].ok || (pre && pre[k])) { has.forEach((r) => { if (r.ps.units[k].ok) mark(r.name, k); }); return; }
      const hid = has.filter((r) => !r.ps.units[k].ok && (!r.raw || (r.raw.units[k] && r.raw.units[k].v > 0)));
      if (!hid.length) return;
      const vis = has.map((r, i) => ({ r, i })).filter((x) => x.r.ps.units[k].ok).sort((a, b) => a.r.ps.units[k].v - b.r.ps.units[k].v || a.i - b.i);
      let cnt = hid.length, nH = hid.reduce((s, r) => s + (r.raw ? nOfU(r.raw.units[k]) : 1), 0);
      while ((cnt < 2 || nH < K) && vis.length) { const x = vis.shift().r; mark(x.name, k); cnt++; nH += nOfU(x.ps.units[k]); }
    });
    return out;
  };
  /* ---------------- PV-133、UP-126 整周期（已确认 N-86）：品名以下的查询，时间范围的起止只能落在整周期的边界上。
     整周期取哪一级（level）按大类配置，取该品名可组合的最细时间粒度（d2Combo 的 time）；控件里可以按这一级和比它粗的各级选（units） */
  const periodLevel = (name) => { const d = name ? dimsOf(name) : null; return (d ? d.combo : DIM_OPT.d2Combo.def).time; };
  const periodUnits = (name) => { const u = DIM_OPT.wholePeriod.units, i = u.indexOf(periodLevel(name)); return u.slice(i < 0 ? 1 : i); };
  const pDate = (s) => new Date(s + 'T00:00:00');
  /* 某一天所在的整周期 [起, 止]。旬为每月 1 至 10 日、11 至 20 日、21 日至月末 */
  const periodOf = (key, level) => {
    const t = pDate(key), y = t.getFullYear(), m = t.getMonth(), dd = t.getDate();
    if (level === '年') return [y + '-01-01', y + '-12-31'];
    if (level === '季') { const q = Math.floor(m / 3); return [ymd(new Date(y, q * 3, 1)), ymd(new Date(y, q * 3 + 3, 0))]; }
    if (level === '月') return [ymd(new Date(y, m, 1)), ymd(new Date(y, m + 1, 0))];
    if (level === '旬') { const k = dd <= 10 ? 0 : dd <= 20 ? 1 : 2; return [ymd(new Date(y, m, k * 10 + 1)), ymd(k === 2 ? new Date(y, m + 1, 0) : new Date(y, m, k * 10 + 10))]; }
    return [key, key];
  };
  const periodName = (rg, level) => {
    const y = rg[0].slice(0, 4), m = +rg[0].slice(5, 7), dd = +rg[0].slice(8);
    if (level === '年') return y + ' 年';
    if (level === '季') return y + ' 年第 ' + (Math.floor((m - 1) / 3) + 1) + ' 季度';
    if (level === '月') return y + '-' + rg[0].slice(5, 7);
    if (level === '旬') return y + '-' + rg[0].slice(5, 7) + ' ' + (dd === 1 ? '上旬' : dd === 11 ? '中旬' : '下旬');
    return rg[0];
  };
  const dayShift = (key, n) => { const t = pDate(key); t.setDate(t.getDate() + n); return ymd(t); };
  /* 时间选择器里某一级的整周期清单，从早到晚。done：周期已经结束（最后一天不晚于最新可查日期）；
     没有结束的周期只在 wholePeriod.open 为 true 时可选，止于最新可查日期；不可选的在控件里置灰，写“本期结束后可查” */
  const periodList = (level) => {
    const out = [], cnt = DIM_OPT.wholePeriod.count[level] || 12;
    let rg = periodOf(DATA_DATE, level);
    for (let i = 0; i < cnt; i++) {
      const done = rg[1] <= DATA_DATE, can = done || DIM_OPT.wholePeriod.open;
      out.unshift({ k: rg[0], from: rg[0], to: done ? rg[1] : DATA_DATE, end: rg[1], name: periodName(rg, level), done, can });
      rg = periodOf(dayShift(rg[0], -1), level);
    }
    return out;
  };
  /* 最近 count 个可选的整周期合起来的起止日期 */
  const lastWhole = (level, count) => { const ok = periodList(level).filter((p) => p.can), a = ok.slice(-(count || 1)); return [a[0].from, a[a.length - 1].to]; };
  /* 最晚可选到哪一天：上一个已经结束的整周期的最后一天（open 为 true 时是最新可查日期） */
  const lastEnd = (level) => { const p = periodOf(DATA_DATE, level); return DIM_OPT.wholePeriod.open || p[1] <= DATA_DATE ? DATA_DATE : dayShift(p[0], -1); };
  /* 起止日期是不是落在整周期的边界上：起点是某个整周期的首日，终点是某个已经结束的整周期的末日，可以跨多个周期 */
  const isWhole = (range, level) => {
    if (!DIM_OPT.wholePeriod.on || level === '日') return true;
    if (!range || !range[0] || !range[1] || range[0] > range[1]) return false;
    const endOK = periodOf(range[1], level)[1] === range[1] ? range[1] <= DATA_DATE : DIM_OPT.wholePeriod.open && range[1] === DATA_DATE;
    return periodOf(range[0], level)[0] === range[0] && endOK;
  };
  /* 一键对齐：取范围内所含的整周期（起点往后、终点往前收到周期的边界）；范围内不含任何一个整周期的返回 null，页面提示改选 */
  const alignRange = (range, level) => {
    if (isWhole(range, level)) return range.slice();
    if (!range || !range[0] || !range[1]) return null;
    const a = periodOf(range[0], level), from = a[0] === range[0] ? a[0] : dayShift(a[1], 1);
    const cap = lastEnd(level), e = range[1] > cap ? cap : range[1], b = periodOf(e, level), to = b[1] === e || (DIM_OPT.wholePeriod.open && e === DATA_DATE) ? e : dayShift(b[0], -1);
    return from <= to ? [from, to] : null;
  };
  /* 范围含几个整周期 */
  const periodCount = (range, level) => { let c = 0, p = periodOf(range[0], level); while (p[0] <= range[1] && c < 400) { c++; p = periodOf(dayShift(p[1], 1), level); } return c; };
  const rangeText = (range, level) => {
    if (!isWhole(range, level)) return range[0] + ' 至 ' + range[1];
    const a = periodName(periodOf(range[0], level), level), b = periodName(periodOf(range[1], level), level);
    return a === b ? a : a + ' 至 ' + b;
  };
  /* ---------------- PV-134、MD-42 归一回补（已确认 N-87）：规格归一引起的历史回补不立即执行，统一在回补生效日生效。
     生效日及以后的数据按新规则归一，不设条件；生效日之前的历史逐个历史格子判定，一个格子里本次待回补的数据涉及的企业数达到最小回补批量、
     并满足优势度门槛的才回补，没有达到的留到下一个回补生效日，与新累计的一并重新判定；没有提前回补和强制回补。
     业务方 2026-12-01 确认的数值：回补生效周期每旬 1 次，生效日取每旬首日（1 日、11 日、21 日）；最小回补批量 5 家，等于格子阈值 k，不得小于 k。
     cycle：回补生效周期，可取 旬、月、季；生效日取这个周期的首日（BF_CYCLE）。minBatch：最小回补批量。改这两项即可，下面几项由它们算出：
     next：下一个回补生效日；history：最近三次回补生效日，厂家端的趋势图在这些日期标注“历史数据回补”，说明里列出；
     cycleText、dayText：页面上写回补生效周期和生效日的文字 */
  const BF_CYCLE = {
    旬: { days: [1, 11, 21], step: 1, text: '每旬 1 次', dayText: '每旬首日（1 日、11 日、21 日）' },
    月: { days: [1], step: 1, text: '每自然月 1 次', dayText: '每月 1 日' },
    季: { days: [1], step: 3, text: '每季度 1 次', dayText: '每季度首月 1 日' },
  };
  const BACKFILL = { cycle: '旬', minBatch: 5 };
  const bfIsEff = (key) => { const c = BF_CYCLE[BACKFILL.cycle], t = pDate(key); return c.days.indexOf(t.getDate()) >= 0 && t.getMonth() % c.step === 0; };
  /* 某一天之后（不含当天）的第一个回补生效日；backfillBefore 为某一天及以前最近的一个 */
  const backfillAfter = (key) => { let k = key; for (let i = 0; i < 100; i++) { k = dayShift(k, 1); if (bfIsEff(k)) return k; } return k; };
  const backfillBefore = (key) => { let k = key; for (let i = 0; i < 100; i++) { if (bfIsEff(k)) return k; k = dayShift(k, -1); } return k; };
  BACKFILL.days = BF_CYCLE[BACKFILL.cycle].days; BACKFILL.cycleText = BF_CYCLE[BACKFILL.cycle].text; BACKFILL.dayText = BF_CYCLE[BACKFILL.cycle].dayText;
  BACKFILL.next = backfillAfter(DATA_DATE);
  BACKFILL.history = [0, 1, 2].reduce((a) => a.concat([backfillBefore(a.length ? dayShift(a[a.length - 1], -1) : DATA_DATE)]), []);
  /* 非钢材的每日销量、日末库存：沿用钢材每日序列的形状，按各品名“昨日”数值等比换算，看板、查询、导出取到同一个数 */
  const nsBetween = (name, from, to) => { const p = findProd(name).p; return Math.round(salesBetween(KPI, 'real', from, to) * p.sales / KPI.sales); };
  const nsStockOn = (name, key) => { const p = findProd(name).p; return Math.round(stockOn(KPI, 'real', key) * p.stock / KPI.stock); };
  const nsKpi = (name) => { const p = findProd(name).p, avg7 = Math.round(nsBetween(name, '2026-11-17', '2026-11-23') / 7); return { name, unit: p.unit, n: p.n, sales: p.sales, stock: p.stock, avg7, days: +(p.stock / avg7).toFixed(1) }; };

  /* ---------------- 厂家带动（协议户邀请与接入、带动关系与报送达标、邀请下级经销商、带动奖励规则与运营工作台、企业管理共用）
   * 业务方 2026-11-25 决定：取消下游现金分成，激励改为“厂家带动 + 免费行业对标数据”，原分成预算改为奖励带动入驻的厂家（名额或折扣）。
   * 对应需求文档 V0.4 的 6.9、7.10、8.10、9.10。以下规则数值全部是示例参数，待业务方确定。 */
  const REF = {
    /* 报送达标参数（示例参数，N-34 待定）：按达标周期给出达标、未达标（N-36 已确认二值），不满评定条件的周期为不适用；周期结束后在固定日期统一发布。
       报送的认定（N-35，业务方 2026-11-25 确认不认可零申报）：截止时点前平台收到该业务日期的实际数据才算报送，
       实际数据 = 经上传条件过滤后入库、通过字段校验且量不为零的记录（PV-93）；库存快照或销售数据任一即可（PV-94），当天没有销售的报了库存快照就算。
       N-53 已确认（2026-11-25）：库存快照或销售数据任一即可，库存快照不是必要条件。
       N-54 已确认（2026-11-25）：常年不落库的企业由企业申报、运营核实后标记为“无库存经营”，达标显示“不适用”，见下方 noStock。
       评定只用“有或没有”，不使用任何数量；厂家端不显示单家的及时率数值。
       rateMinN（示例参数）：参与评定的协议户不足这个户数时，厂家端不显示汇总达标率，只显示户数（PV-97）。
       参数取需求文档 V0.6 第 9.10 末“达标参数的建议取值范围”的起步建议：应报送日为工作日（周一至周五，剔除法定节假日，含调休上班日；日历由运营维护，可设免评日）、
       及时率 80%、最长连续缺报 3 个应报送日、周期内最少 10 个应报送日、次月 5 日发布、汇总达标率最小户数 5。仍是示例参数（N-34 待定）。
       截止时点文档建议与每日聚合的数据截取时点一致（约次日 06:00），原型沿用次日 08:00，在建议范围 06:00 至 10:00 之内。
       offDays 是示例日历里周一至周五中的法定节假日，workDays 是调休上班的周末；isDue 判断某个业务日期是不是应报送日 */
    std: {
      ver: 'RC-V2', eff: '2026-07-01', cycle: '自然月', dayType: '工作日', dayNote: '周一至周五，剔除法定节假日，含调休上班日', cutoff: '次日 08:00', rate: 80, gap: 3, minDays: 10, publish: '次月 5 日', breakDays: 10, rateMinN: 5,
      offDays: ['2026-10-01', '2026-10-02', '2026-10-05', '2026-10-06', '2026-10-07'], workDays: ['2026-10-10'],
      cycles: ['2026-06', '2026-07', '2026-08', '2026-09', '2026-10'], last: '2026-10', lastPub: '2026-11-05', cur: '2026-11', nextPub: '2026-12-05',
    },
    /* 带动奖励规则（示例参数，N-30 至 N-33 待定）：一期为奖励名额，折扣为二期 */
    rule: {
      ver: 'RR-V2', eff: '2026-07-01', period: '自然季度', form: '奖励名额', needCycles: 2, quotaPer: 10, quotaMonths: 12, capPerMill: 30, budget: 1500,
      /* 二期：奖励折扣的分档（示例） */
      tiers: [{ min: 50, max: 99, label: '50–99 户', off: 0.98 }, { min: 100, max: 199, label: '100–199 户', off: 0.95 }, { min: 200, max: 1e9, label: '200 户及以上', off: 0.92 }],
    },
    /* 上游示例企业东岳钢铁的协议户带动情况（截至 2026-11-24；接入状态每日更新一次）
       邀请状态：待发送 2 + 已发送 57 + 已确认带动关系 248 + 已拒绝 4 + 已过期 9 = 320；
       已确认的 248 户按接入状态：未接入 21 + 接入中 31 + 已接入 183 + 报送中断 8 + 已暂停 5，其中后三项合计 196 户为已接入过；
       N-36 确认厂家可见已接入、报送中断、已暂停、已退出；“未接入”是已接入的反面，“接入中”“已解除关联”按 UP-85 沿用原设计。
       2026-10 达标周期：达标 173 + 未达标 8 + 不适用 67（未接入与接入中 52 + 带动关系在周期中途成立或应报送天数不足 9 + 无库存经营 6）= 248；
       参与评定 181 户，汇总达标率 173 ÷ 181 = 95.6%。数字按 V0.6 的起步参数（工作日、及时率 80%、最少 10 个应报送日）重算。
       无库存经营的 6 户都在已接入的 183 户之内，接入状态照常显示。
       协议户占用名额（N-29 已确认：照常占用付费名额，带动奖励可抵用）：已接入过的 196 户 = 已选入本厂数据池 142（各占 1 个付费名额，含待生效）
       + 已对本厂上架、尚未选入 38 + 未对本厂上架或匿名上架未确认对应关系 16。
       东岳已购 200 个名额已全部分配（在池 186 + 待生效 14），把 38 户全部选入需 38 个名额：奖励名额 4 个可抵用，其余 34 个须加购 */
    dy: {
      invited: 320, toSend: 2, sent: 57, confirmed: 248, refused: 4, expired: 9, certified: 236, signed: 221,
      access: [['未接入', 21], ['接入中', 31], ['已接入', 183], ['报送中断', 8], ['已暂停', 5]], connected: 196, left: [['已退出', 2], ['已解除关联', 3]],
      ok: 173, fail: 8, na: 67, naNotIn: 52, naShort: 9, naNoStock: 6,
      seat: { bought: 200, inPool: 142, listedOut: 38, hidden: 16 },
      /* 二期：经一级代理带动接入的二级经销商，只有全厂汇总户数 */
      subConnected: 86,
      /* 带动奖励：只给计入奖励的汇总户数，不逐户标注 */
      reward: { cur: '2026 Q4', last: '2026 Q3', counted: 41, quota: 4, grantedAt: '2026-10-12', validTo: '2027-10-11', used: 0 },
      regions: [['华东', 142, 118, 101], ['华中', 86, 64, 47], ['华北', 52, 38, 28], ['华南', 40, 28, 20]],
      years: [['2025 年度签约并延续', 180, 161, 145], ['2026 年度新签', 140, 87, 51]],
    },
    /* 无库存经营（N-54，业务方 2026-11-25 确认；需求文档 V0.6 的 7.12、9.12、OP-23、DQ-25）。
       常年不落库的企业由企业申报并逐项确认告知文案、运营核实后生效。生效期间不参加报送达标评定，对带动厂家显示“不适用”并带“无库存经营”标签，
       不计入汇总达标率；接入状态照常显示。标签只对有带动关系的厂家显示，随达标周期结果在发布日更新；不进企业名录，不作为聚合的维度、筛选条件或分组（PV-103、PV-104）。
       状态：未申报、待核实、已生效、已驳回、已撤销、已到期（9.12）。
       参数取文档 N-58 的起步值，都是示例参数：申报截止日为周期第 15 日（之后提交的自下一周期起生效）、核实时限 5 个工作日、有效期 12 个月、
       主动撤销后再次申报间隔 3 个周期、申报不实被撤销后禁止期 6 个周期、一个周期内累计 3 天收到库存快照触发复核、这类企业连续 30 个自然日没有数据才算报送中断。
       核实只用平台内的汇总信号（OP-23）：wh 登记的仓库数、invDays 近 3 个月收到库存快照实际数据的天数、whShare 销售记录中带本企业仓库的比例（%），不打开明细。
       企业名称均为虚构；东岳的 3 家与“协议户邀请与接入”的示例名单一致 */
    noStock: {
      months: 3, sla: 5, deadlineDay: 15, validMonths: 12, reapplyGap: 3, banCycles: 6, recheckInvDays: 3, breakDays: 30, noticeVer: 'NSN-V0.6 草案',
      /* 告知文案（文档 7.12 的 V0.6 草案，上线前须法务审定）；{N} 由系统填入当前有带动关系的厂家家数 */
      notice: [
        '标记生效后，与贵企业有带动关系的厂家（当前 {N} 家，以及今后与贵企业建立带动关系的厂家）会在其协议户列表中看到贵企业带有“无库存经营”标签，报送达标一栏显示“不适用”。',
        '厂家仍然看不到贵企业的销量、库存、价格等任何数据内容，也看不到贵企业哪一天报送了数据。',
        '标记期间贵企业不参加报送达标评定，不会被评为达标或未达标。贵企业与厂家在代理协议中关于数据报送的约定，由双方自行处理，平台不参与。',
        '标记期间贵企业仍应照常上传销售数据。连续多日没有任何数据时，厂家会看到贵企业的状态为“报送中断”。',
        '贵企业开始持有库存后，应及时撤销本标记并上传库存快照。',
        '平台会核实申报内容。标记期间如收到库存数据，或发现情况与申报不符，平台将复核并可能撤销标记；申报不实被撤销的，一段时间内不能再次申报。',
        '贵企业可随时撤销本标记，撤销自下一个达标周期起生效。标记有有效期，到期前需要确认情况未变。',
      ],
      platform: { active: 412, pending: 2, recheck: 3, revoked: 23, rejected: 17, expired: 4 },
      /* 监控（OP-23）：标记企业的占比、申报时点的分布、反复申报与撤销；只在平台内部使用 */
      monitor: {
        share: 1.9, repeat: 3, early: 81, late: 19,
        mills: [['汉江钢铁', 214, 11], ['东岳钢铁', 196, 6], ['金江钢铁', 171, 4], ['北辰钢铁', 158, 9], ['南粤钢铁', 143, 3]],
      },
      list: [
        { id: 'NS-20261123-01', ent: '唐山冀兴钢铁贸易有限公司', loc: '河北 · 唐山', mill: '北辰钢铁', mode: '订单或期货订货', startAt: '2026-09', applyAt: '2026-11-23 16:40', due: '2026-11-30', st: '待核实', wh: 1, invDays: 37, whShare: 41, note: '企业说明：2026-09 起退租自有仓库，改为按订单采购、到货即发' },
        { id: 'NS-20261121-03', ent: '青岛海岳钢铁贸易有限公司', loc: '山东 · 青岛', mill: '东岳钢铁', mode: '厂家直发', startAt: '2024-03', applyAt: '2026-11-21 10:18', due: '2026-11-27', st: '待核实', wh: 0, invDays: 0, whShare: 0, note: '企业说明：货物由厂家直发工地，本企业不设仓库；附 3 份直发合同与发货单样本' },
        { id: 'NS-20260904-02', ent: '广州粤海金属贸易有限公司', loc: '广东 · 广州', mill: '金江钢铁', mode: '订单或期货订货', startAt: '2025-06', applyAt: '2026-09-04 09:12', st: '已生效', since: '2026-09', until: '2027-08-31', at: '2026-09-09 15:02', by: '林若彤', wh: 0, invDays: 5, whShare: 12, recheck: { src: '持续核验信号', text: '2026-11 周期内累计 5 天收到含实际数据的库存快照（复核阈值 3 天）' } },
        { id: 'NS-20260806-01', ent: '嘉兴远航供应链有限公司', loc: '浙江 · 嘉兴', mill: '东岳钢铁', mode: '厂家直发、代理撮合', startAt: '2023-05', applyAt: '2026-08-06 14:25', st: '已生效', since: '2026-08', until: '2027-07-31', at: '2026-08-12 11:30', by: '林若彤', wh: 0, invDays: 0, whShare: 0 },
        { id: 'NS-20260702-04', ent: '襄阳汉江物资贸易有限公司', loc: '湖北 · 襄阳', mill: '东岳钢铁', mode: '订单或期货订货', startAt: '2025-01', applyAt: '2026-07-02 09:48', st: '已生效', since: '2026-07', until: '2027-06-30', at: '2026-07-08 10:16', by: '何志远', wh: 0, invDays: 0, whShare: 0 },
        { id: 'NS-20251203-02', ent: '南通江海钢铁贸易有限公司', loc: '江苏 · 南通', mill: '汉江钢铁', mode: '厂家直发', startAt: '2022-10', applyAt: '2025-12-03 10:05', st: '已生效', since: '2025-12', until: '2026-11-30', at: '2025-12-08 14:40', by: '何志远', wh: 0, invDays: 0, whShare: 0, recheck: { src: '到期抽检', text: '标记 2026-11-30 到期，企业已确认情况未变；按比例抽中回访' } },
        { id: 'NS-20260512-03', ent: '郑州豫北物资有限公司', loc: '河南 · 郑州', mill: '中洲钢铁', mode: '厂家直发', startAt: '2024-08', applyAt: '2026-05-12 15:30', st: '已生效', since: '2026-05', until: '2027-04-30', at: '2026-05-15 09:20', by: '林若彤', wh: 0, invDays: 0, whShare: 0, recheck: { src: '厂家异议', p2: true, text: '中洲钢铁 2026-11-20 提出异议：称该户在郑州有租用库房。平台只回复“维持”或“已撤销”' } },
        { id: 'NS-20260611-02', ent: '泉州闽南钢铁贸易有限公司', loc: '福建 · 泉州', mill: '南粤钢铁', mode: '厂家直发', startAt: '2024-11', applyAt: '2026-06-11 13:05', st: '已撤销', since: '2026-06', at: '2026-10-15 09:40', by: '企业管理员', wh: 1, invDays: 40, whShare: 36, note: '企业主动撤销：2026-10 起租用仓库开始落库。自 2026-11 周期起恢复评定' },
        { id: 'NS-20261026-01', ent: '保定中北物资有限公司', loc: '河北 · 保定', mill: '昆仑钢铁', mode: '订单或期货订货', startAt: '2026-08', applyAt: '2026-10-26 11:20', st: '已驳回', at: '2026-10-28 16:22', by: '何志远', wh: 2, invDays: 86, whShare: 74, note: '驳回理由：登记仓库 2 个，近 3 个月有 86 天收到库存快照，不属于无库存经营' },
      ],
    },
    /* 下游示例企业苏州恒运（东岳的协议户、一级代理）：与厂家的带动关系，以及它邀请下级经销商的情况（二期） */
    hy: { inviter: '东岳钢铁集团有限公司', invitedAt: '2025-09-02', confirmedAt: '2025-09-05', firstReport: '2025-09-26', batch: 'INV-20250902-01', streak: 13, invited: 18 },
    /* 平台入驻下游 21,386 家的来源构成 */
    source: [{ k: '厂家带动', n: 14870 }, { k: '一级代理带动', n: 2316 }, { k: '平台运营邀请', n: 3120 }, { k: '自主注册', n: 1080 }],
  };
  REF.std.isDue = (d) => { const w = new Date(d + 'T00:00:00').getDay(); return REF.std.workDays.indexOf(d) >= 0 || (w >= 1 && w <= 5 && REF.std.offDays.indexOf(d) < 0); };
  REF.dy.accessRate = +(REF.dy.connected / REF.dy.confirmed * 100).toFixed(1);
  REF.dy.okRate = +(REF.dy.ok / (REF.dy.ok + REF.dy.fail) * 100).toFixed(1);
  REF.dy.seat.rewardFree = REF.dy.reward.quota - REF.dy.reward.used;
  REF.dy.seat.needBuy = REF.dy.seat.listedOut - REF.dy.seat.rewardFree;

  /* ---------------- 可见品类范围（V0.11，AUTH-13、UP-115、PV-118）
     厂家只能查看资格品类所在的大类。applyScope 把品类树就地收窄到给定的大类，之后本文件里的全部计算（看板、查询、导出、量价、预估）
     都只含范围内的大类：范围外的品类不进入任何合计、占比的分母和贡献企业数。只在上游厂家端的页面调用（演示看板除外），
     下游端和运营后台使用完整的品类树。fullCats 是完整的品类树（资格申请页选择资格品类时用）。传入 null 恢复完整范围。 */
  const FULL_STEEL = categories.slice(), FULL_NS = nonSteel.slice(), fullCats = allCats.slice();
  const SCOPE = { on: false, names: null };
  const applyScope = (names) => {
    const keep = (arr, full) => { arr.length = 0; full.forEach((c) => { if (!names || names.indexOf(c.name) >= 0) arr.push(c); }); };
    keep(categories, FULL_STEEL); keep(nonSteel, FULL_NS);
    allCats.length = 0; categories.concat(nonSteel).forEach((c) => allCats.push(c));
    SCOPE.on = !!names; SCOPE.names = names ? names.slice() : null;
  };
  window.M = { SCOPE, applyScope, fullCats, SCALE_NS, REF, judge, DIM_OPT, FLAT, PIPE_DN, DN_TOL, DN_PRODS, SQ_BASE, SQ_GROUPS, SQ_PRODS, sqRows, sqCmp, reflat, parseSpec, flatRule, isFlat, otherOf, blankOf, SEG_TIER_TEXT, dimPick, dimPickSum, dimCells, geoExtra, periodLevel, periodUnits, periodOf, periodList, lastWhole, isWhole, alignRange, periodCount, rangeText, periodName, BACKFILL, backfillAfter, backfillBefore, backfillMarks, expandStat, VAL_TBL, VAL_VER, VAL_OTHER, valGroups, bandRange, fmtVal, DIM_TPL, CAT_TPL, BAND_VER, DIM2, FINE, UNBANDED, KG_BANDS, SEC_DIM2, THEO_KG, kgRange, nonSteel, allCats, findProd, unitOf, dimsOf, dimTree, dimFlat, dimN, nsBetween, nsStockOn, nsKpi, TODAY, DATA_DATE, rngOf, hash, split, split2, stockTree, salesTree, brandStock, brandN, BRAND_SH, BRAND_F, yoyOn, yoyBetween, priceOf, priceRow, priceTrail, brandOff, specSales, matShare, provShares, DEST_COVER, daily, salesOn, salesBetween, stockOn, trendSeries, kpiOf, ymd, dayChg, periodChg, priceSample, priceCell, productOf, nOf, nReg, categories, provinces, allProvinceNames, POOL, KPI, BRAND, dailySeries, stockSeries, enterprises, SCALE, MILLS, CAT_ABBR, PRICING, tierOf };
})();
