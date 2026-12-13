/* 钢铁行业信用数据平台 · 高保真原型 · 公共框架与演示数据
 * 纯静态：Vue 3 全局构建 + Element Plus + ECharts，全部从 assets/lib 本地加载，双击 HTML 即可打开。
 * 口径与设计报告 V0.3 及附件一、二一致；企业名称、代码、金额全部虚构。 */
(function () {
  const { createApp } = Vue;

  const fmt = (n, d = 0) => (n === null || n === undefined || n === '' ? '—' : Number(n).toLocaleString('zh-CN', { minimumFractionDigits: d, maximumFractionDigits: d }));
  const wan = (n, d = 1) => (n === null || n === undefined ? '—' : fmt(n / 10000, d));
  const qs = (k) => new URLSearchParams(location.search).get(k);

  /* ------------------------------------------------------------ 演示开关（跨页保持）
   * phase：p1 第一期“单家自用工具”（不共享）；p2 第二期“圈内互惠共享”已上线（资格已落定）。
   * recip：本企业报送是否达到互惠标准（【待定 5】推荐的严格互惠：不达标只能看公开数据版）。 */
  const STATE_DEFAULT = { phase: 'p2', recip: 'ok' };
  const state = Vue.reactive(Object.assign({}, STATE_DEFAULT));
  try { const s = JSON.parse(localStorage.getItem('scp-proto-state') || '{}'); Object.keys(STATE_DEFAULT).forEach((k) => { if (typeof s[k] === 'string') state[k] = s[k]; }); } catch (e) { /* file:// 下可能不可用 */ }
  const setState = (k, v) => { state[k] = v; try { localStorage.setItem('scp-proto-state', JSON.stringify(state)); } catch (e) { /* ignore */ } };
  const shared = () => state.phase === 'p2' && state.recip === 'ok';

  /* ------------------------------------------------------------ 风险分档（附件一第 6 节） */
  const BANDS = {
    low: { t: '低风险', c: '#18a058', bg: '#e8f7ef', range: '85–100', coef: 1.0, tip: '可按本企业正常的账期政策执行' },
    lower: { t: '较低风险', c: '#2b8fd6', bg: '#e9f3fc', range: '70–84', coef: 0.8, tip: '可给账期，建议定期复查' },
    mid: { t: '中等风险', c: '#d48806', bg: '#fff6e5', range: '55–69', coef: 0.5, tip: '建议缩短账期并设额度上限，或要求部分预付、担保' },
    high: { t: '较高风险', c: '#e8590c', bg: '#fff0e6', range: '40–54', coef: 0.2, tip: '建议不新增赊账，款到发货或货到付款；关注存量欠款回收' },
    top: { t: '高风险', c: '#d93026', bg: '#fdecea', range: '0–39', coef: 0, tip: '建议现款现货；尽快处理存量欠款' },
    none: { t: '暂无付款记录', c: '#7a8699', bg: '#f0f2f5', range: '不出分', coef: null, tip: '建议按新客户政策处理，小额起步，交易后再看' },
  };
  const bandOf = (s) => (s == null ? 'none' : s >= 85 ? 'low' : s >= 70 ? 'lower' : s >= 55 ? 'mid' : s >= 40 ? 'high' : 'top');
  const SUFF = { full: { t: '充分', type: 'success', tip: '除查询方自己外，近 6 个月有 3 家及以上互不关联的供方报送，且覆盖至少 3 个月份' }, limited: { t: '有限', type: 'warning', tip: '有供方报送但不满足“充分”：分数标注“来源有限”，不显示多方统计，单一来源的负面影响封顶' }, public: { t: '仅公开信息', type: 'info', tip: '没有供方报送：不出交易信用分，只给公开信息风险提示' } };
  const PUBLIC_HINT = { major: { t: '存在重大风险', c: '#d93026' }, many: { t: '风险较多', c: '#e8590c' }, watch: { t: '有需关注事项', c: '#d48806' }, clear: { t: '未见明显风险', c: '#18a058' } };
  const DIMS = [
    { k: 'pay', t: '付款行为', w: 45, src: '供方报送' },
    { k: 'debt', t: '欠款压力与扩张', w: 10, src: '供方报送' },
    { k: 'legal', t: '司法与执行', w: 20, src: '公开数据' },
    { k: 'admin', t: '行政与税务合规', w: 10, src: '公开数据' },
    { k: 'entity', t: '主体稳定性', w: 10, src: '公开数据' },
    { k: 'bill', t: '对账与票据配合', w: 5, src: '供方报送' },
  ];
  const AGING = ['未到期', '超期 1–30 天', '31–60 天', '61–90 天', '91–180 天', '181–360 天', '360 天以上'];
  const SEV = { 高: 'danger', 中: 'warning', 提示: 'info', 正面: 'success' };

  /* ------------------------------------------------------------ 演示企业（采购方，全部虚构）
   * my：本供方自己报送的该客户数据（自己的数据，显示精确金额）；multi：多方统计（金额只给区间，报送方不显示名称）。 */
  const C = [
    {
      id: 'c01', name: '常州鼎盛建设工程有限公司', code: '91320400MA1XDS0001', city: '江苏·常州', est: '2014-06', cap: '5000 万元', paid: '1200 万元', rep: '周某', status: '存续',
      score: 42, prev: 61, suff: 'full', payIdx: 38, sup: '5–9 家', debt: '2000 万–5000 万元', overR: 46, sevR: 18, overSup: '5 家中 4 家', trend: 'down', direct: '',
      dims: { pay: 34, debt: 30, legal: 45, admin: 80, entity: 62, bill: 40 },
      reasons: [
        { code: 'PAY-MULTI-SUPPLIER-OVERDUE', t: '多家供方均报告有超期欠款', d: '负面', src: '成员供方报送', date: '2026-11' },
        { code: 'PAY-OVERDUE-RATIO-UP', t: '近 3 个月超期欠款占比上升', d: '负面', src: '成员供方报送', date: '2026-11' },
        { code: 'LEGAL-EXECUTED', t: '有未执行完毕的被执行记录', d: '负面', src: '公开数据（司法）', date: '2026-12-08' },
        { code: 'DEBT-NEW-SUPPLIERS', t: '近 3 个月在多家供方新增赊账', d: '负面', src: '成员供方报送', date: '2026-11' },
        { code: 'BILL-DISHONORED', t: '有到期未兑付的票据', d: '负面', src: '成员供方报送', date: '2026-10' },
        { code: 'ENTITY-AGE', t: '成立 12 年，经营年限较长', d: '正面', src: '公开数据（工商）', date: '2026-12-12' },
      ],
      aging: [54, 12, 9, 7, 11, 5, 2],
      trendPay: [72, 71, 70, 68, 66, 63, 60, 55, 52, 47, 42, 38], trendOver: [12, 13, 14, 16, 19, 22, 25, 30, 34, 39, 43, 46],
      pub: { major: 0, hint: 'many', items: [
        { cat: '被执行人', t: '（2026）苏 0412 执 3381 号，执行标的约 186 万元，执行中', date: '2026-12-08', live: true },
        { cat: '被告诉讼', t: '买卖合同纠纷 3 件（近 24 个月），涉案合计约 420 万元', date: '2026-11-21', live: true },
        { cat: '股权出质', t: '新增股权出质 1 项', date: '2026-09-17', live: true },
        { cat: '行政处罚', t: '安全生产类处罚 1 次（只作风险信号，不计分）', date: '2025-07-02', live: false },
      ] },
      signals: [
        { date: '2026-12-08', cat: '公开数据', t: '新增被执行人（执行标的约 186 万元）', sev: '高' },
        { date: '2026-12-05', cat: '供方报送', t: '报告超期的供方数明显增加（由 2 家增至 4 家）', sev: '高' },
        { date: '2026-12-05', cat: '平台', t: '风险分档由“中等风险”下调为“较高风险”', sev: '高' },
        { date: '2026-11-04', cat: '供方报送', t: '短期内在多家新增赊账', sev: '中' },
        { date: '2026-10-20', cat: '供方报送', t: '票据到期未兑付', sev: '高' },
      ],
      my: { since: '2019-03', sales: '2000 万以上', settle: '账期 + 承兑汇票', bal: 3865000, notDue: 2345000, over: [520000, 380000, 0, 620000, 0, 0], dispute: 0, back: 410000, bill: 1 },
      statement: '',
      dispute: false,
    },
    {
      id: 'c02', name: '无锡恒通钢结构有限公司', code: '91320200MA1XHT0002', city: '江苏·无锡', est: '2009-03', cap: '8000 万元', paid: '8000 万元', rep: '李某', status: '存续',
      score: 88, prev: 87, suff: 'full', payIdx: 82, sup: '10–19 家', debt: '500 万–2000 万元', overR: 4, sevR: 0, overSup: '12 家中 2 家', trend: 'flat', direct: '',
      dims: { pay: 90, debt: 85, legal: 95, admin: 90, entity: 92, bill: 70 },
      reasons: [
        { code: 'PAY-ON-TIME', t: '近 12 个月基本按约定账期付款', d: '正面', src: '成员供方报送', date: '2026-11' },
        { code: 'LEGAL-NONE', t: '无被执行和失信记录', d: '正面', src: '公开数据（司法）', date: '2026-12-12' },
        { code: 'ENTITY-PAID-FULL', t: '注册资本已全部实缴', d: '正面', src: '公开数据（工商）', date: '2026-12-12' },
      ],
      aging: [92, 6, 2, 0, 0, 0, 0], trendPay: [81, 82, 81, 83, 82, 82, 81, 83, 82, 82, 83, 82], trendOver: [5, 4, 5, 4, 4, 5, 4, 3, 4, 4, 4, 4],
      pub: { hint: 'clear', items: [] },
      signals: [{ date: '2026-09-30', cat: '平台', t: '负面记录结清（1 家供方报告的超期已结清）', sev: '正面' }],
      my: { since: '2016-08', sales: '500–2000 万', settle: '账期', bal: 1268000, notDue: 1268000, over: [0, 0, 0, 0, 0, 0], dispute: 0, back: 980000, bill: 0 },
    },
    {
      id: 'c03', name: '南通嘉禾建材贸易有限公司', code: '91320600MA1XJH0003', city: '江苏·南通', est: '2018-11', cap: '1000 万元', paid: '200 万元', rep: '陈某', status: '存续',
      score: 63, prev: 66, suff: 'limited', payIdx: null, sup: '', debt: '', overR: null, trend: 'flat', direct: '',
      dims: { pay: 58, debt: 50, legal: 80, admin: 70, entity: 55, bill: 60 },
      reasons: [
        { code: 'DATA-LIMITED', t: '报送供方较少，结果可靠程度有限', d: '提示', src: '平台', date: '2026-11' },
        { code: 'PAY-OVERDUE-30', t: '有超期 30 天以上的欠款', d: '负面', src: '成员供方报送', date: '2026-11' },
        { code: 'ADMIN-ABNORMAL', t: '当前被列入经营异常名录', d: '负面', src: '公开数据（行政）', date: '2026-08-14' },
      ],
      pub: { hint: 'watch', items: [{ cat: '经营异常', t: '未按规定报送年度报告，列入经营异常名录', date: '2026-08-14', live: true }] },
      signals: [{ date: '2026-08-14', cat: '公开数据', t: '新增经营异常', sev: '中' }],
      my: { since: '2022-04', sales: '100–500 万', settle: '账期', bal: 486000, notDue: 296000, over: [0, 190000, 0, 0, 0, 0], dispute: 0, back: 120000, bill: 0 },
    },
    {
      id: 'c04', name: '苏州宏远管业有限公司', code: '91320500MA1XHY0004', city: '江苏·苏州', est: '2012-05', cap: '3000 万元', paid: '3000 万元', rep: '吴某', status: '存续',
      score: 31, prev: 44, suff: 'full', payIdx: 24, sup: '5–9 家', debt: '500 万–2000 万元', overR: 71, sevR: 52, overSup: '6 家中 6 家', trend: 'down', direct: '当前被列为失信被执行人且未履行',
      dims: { pay: 20, debt: 25, legal: 5, admin: 40, entity: 50, bill: 20 },
      reasons: [
        { code: 'LEGAL-DISHONEST', t: '当前被列为失信被执行人', d: '负面', src: '公开数据（司法）', date: '2026-11-28' },
        { code: 'PAY-MULTI-SUPPLIER-OVERDUE', t: '多家供方均报告有超期欠款', d: '负面', src: '成员供方报送', date: '2026-11' },
        { code: 'PAY-SEVERE', t: '超期 90 天以上的欠款占比较高', d: '负面', src: '成员供方报送', date: '2026-11' },
        { code: 'ENTITY-REP-CHANGED', t: '近 12 个月法定代表人发生变更', d: '负面', src: '公开数据（工商）', date: '2026-07-03' },
      ],
      aging: [29, 6, 5, 8, 22, 21, 9], trendPay: [55, 52, 50, 46, 44, 40, 37, 33, 30, 28, 26, 24], trendOver: [30, 33, 36, 40, 44, 49, 53, 58, 62, 66, 69, 71],
      pub: { hint: 'major', items: [
        { cat: '失信被执行人', t: '（2026）苏 0508 执 5527 号，未履行', date: '2026-11-28', live: true },
        { cat: '限制高消费', t: '法定代表人被限制高消费', date: '2026-11-28', live: true },
        { cat: '工商变更', t: '法定代表人变更', date: '2026-07-03', live: true },
      ] },
      signals: [
        { date: '2026-11-28', cat: '公开数据', t: '新增失信被执行人', sev: '高' },
        { date: '2026-11-28', cat: '平台', t: '直接定为“高风险”', sev: '高' },
        { date: '2026-11-05', cat: '供方报送', t: '有供方报告已提起诉讼或仲裁', sev: '高' },
      ],
      my: { since: '2020-01', sales: '500–2000 万', settle: '承兑汇票', bal: 932000, notDue: 0, over: [0, 0, 0, 412000, 520000, 0], dispute: 0, back: 0, bill: 0 },
    },
    {
      id: 'c05', name: '扬州润丰物资有限公司', code: '91321000MA1XRF0005', city: '江苏·扬州', est: '2025-09', cap: '500 万元', paid: '0 元', rep: '赵某', status: '存续',
      score: null, prev: null, suff: 'public', payIdx: null, trend: 'flat', direct: '',
      reasons: [{ code: 'ENTITY-NEW', t: '成立不满 2 年', d: '负面', src: '公开数据（工商）', date: '2026-12-12' }, { code: 'ENTITY-PAID-LOW', t: '注册资本尚未实缴', d: '提示', src: '公开数据（工商）', date: '2026-12-12' }],
      pub: { hint: 'watch', items: [{ cat: '工商', t: '成立于 2025-09，注册资本尚未实缴', date: '2026-12-12', live: true }] },
      signals: [], my: null,
    },
    {
      id: 'c06', name: '镇江华通机械制造有限公司', code: '91321100MA1XHT0006', city: '江苏·镇江', est: '2011-02', cap: '2000 万元', paid: '2000 万元', rep: '孙某', status: '存续',
      score: 76, prev: 79, suff: 'full', payIdx: 71, sup: '3–4 家', debt: '100 万–500 万元', overR: 11, sevR: 0, overSup: '4 家中 2 家', trend: 'flat', direct: '',
      dims: { pay: 74, debt: 72, legal: 90, admin: 85, entity: 80, bill: 70 },
      reasons: [{ code: 'PAY-SLIGHT', t: '平均超期约 15 天', d: '负面', src: '成员供方报送', date: '2026-11' }, { code: 'LEGAL-NONE', t: '无被执行和失信记录', d: '正面', src: '公开数据（司法）', date: '2026-12-12' }],
      aging: [89, 8, 3, 0, 0, 0, 0], trendPay: [74, 73, 74, 72, 73, 72, 71, 72, 71, 71, 72, 71], trendOver: [9, 10, 9, 11, 10, 11, 12, 11, 11, 12, 11, 11],
      pub: { hint: 'clear', items: [] }, signals: [],
      my: { since: '2018-05', sales: '100–500 万', settle: '账期', bal: 352000, notDue: 318000, over: [34000, 0, 0, 0, 0, 0], dispute: 0, back: 260000, bill: 0 },
    },
    {
      id: 'c07', name: '泰州长江船舶配套有限公司', code: '91321200MA1XCJ0007', city: '江苏·泰州', est: '2015-10', cap: '6000 万元', paid: '3000 万元', rep: '钱某', status: '存续',
      score: 58, prev: 72, suff: 'full', payIdx: 55, sup: '3–4 家', debt: '500 万–2000 万元', overR: 24, sevR: 9, overSup: '4 家中 1 家', trend: 'down', direct: '', single: true,
      dims: { pay: 52, debt: 60, legal: 85, admin: 90, entity: 75, bill: 70 },
      reasons: [{ code: 'DATA-SINGLE-SOURCE', t: '负面记录仅来自单一来源，尚待印证', d: '提示', src: '平台', date: '2026-11' }, { code: 'PAY-OVERDUE-90', t: '有超期 90 天以上的欠款', d: '负面', src: '成员供方报送', date: '2026-11' }, { code: 'LEGAL-NONE', t: '无被执行和失信记录', d: '正面', src: '公开数据（司法）', date: '2026-12-12' }],
      aging: [76, 6, 5, 4, 9, 0, 0], trendPay: [80, 80, 79, 78, 76, 72, 70, 66, 62, 60, 57, 55], trendOver: [5, 5, 6, 8, 10, 12, 15, 18, 20, 22, 23, 24],
      pub: { hint: 'clear', items: [] }, signals: [{ date: '2026-11-06', cat: '供方报送', t: '首次出现超期 60 天以上的欠款', sev: '中' }], my: null,
    },
    {
      id: 'c08', name: '盐城瑞达建设集团有限公司', code: '91320900MA1XRD0008', city: '江苏·盐城', est: '2003-04', cap: '2 亿元', paid: '2 亿元', rep: '郑某', status: '存续',
      score: 91, prev: 90, suff: 'full', payIdx: 84, sup: '20 家及以上', debt: '5000 万元以上', overR: 3, sevR: 0, overSup: '23 家中 2 家', trend: 'up', direct: '',
      dims: { pay: 92, debt: 88, legal: 92, admin: 95, entity: 95, bill: 80 },
      reasons: [{ code: 'PAY-ON-TIME', t: '近 12 个月基本按约定账期付款', d: '正面', src: '成员供方报送', date: '2026-11' }, { code: 'LEGAL-NONE', t: '无被执行和失信记录', d: '正面', src: '公开数据（司法）', date: '2026-12-12' }],
      aging: [95, 4, 1, 0, 0, 0, 0], trendPay: [82, 83, 83, 82, 84, 83, 84, 84, 83, 84, 84, 84], trendOver: [4, 3, 4, 4, 3, 3, 3, 3, 3, 3, 3, 3],
      pub: { hint: 'clear', items: [] }, signals: [],
      my: { since: '2015-02', sales: '2000 万以上', settle: '账期', bal: 5216000, notDue: 5216000, over: [0, 0, 0, 0, 0, 0], dispute: 0, back: 4380000, bill: 0 },
    },
    {
      id: 'c09', name: '宿迁众诚钢材加工有限公司', code: '91321300MA1XZC0009', city: '江苏·宿迁', est: '2017-07', cap: '1500 万元', paid: '500 万元', rep: '冯某', status: '存续',
      score: 49, prev: 53, suff: 'full', payIdx: 46, sup: '3–4 家', debt: '100 万–500 万元', overR: 33, sevR: 12, overSup: '4 家中 3 家', trend: 'down', direct: '',
      dims: { pay: 45, debt: 40, legal: 60, admin: 65, entity: 60, bill: 50 },
      reasons: [{ code: 'PAY-MULTI-SUPPLIER-OVERDUE', t: '多家供方均报告有超期欠款', d: '负面', src: '成员供方报送', date: '2026-11' }, { code: 'LEGAL-DEFENDANT', t: '近 24 个月作为被告的买卖合同纠纷 2 件', d: '负面', src: '公开数据（司法）', date: '2026-10-11' }],
      aging: [67, 10, 6, 5, 9, 3, 0], trendPay: [58, 57, 56, 55, 54, 52, 51, 50, 49, 48, 47, 46], trendOver: [20, 21, 22, 24, 25, 27, 28, 29, 30, 31, 32, 33],
      pub: { hint: 'watch', items: [{ cat: '被告诉讼', t: '买卖合同纠纷 2 件，涉案合计约 96 万元', date: '2026-10-11', live: true }] },
      signals: [{ date: '2026-10-11', cat: '公开数据', t: '新增作为被告的买卖合同纠纷立案', sev: '中' }],
      my: { since: '2021-06', sales: '100–500 万', settle: '账期', bal: 618000, notDue: 402000, over: [86000, 0, 130000, 0, 0, 0], dispute: 0, back: 150000, bill: 0 },
    },
    {
      id: 'c10', name: '淮安金桥市政工程有限公司', code: '91320800MA1XJQ0010', city: '江苏·淮安', est: '2010-12', cap: '1 亿元', paid: '6000 万元', rep: '何某', status: '存续',
      score: 71, prev: 73, suff: 'full', payIdx: 66, sup: '5–9 家', debt: '500 万–2000 万元', overR: 14, sevR: 4, overSup: '7 家中 2 家', trend: 'flat', direct: '',
      dims: { pay: 68, debt: 70, legal: 88, admin: 85, entity: 82, bill: 60 },
      reasons: [{ code: 'DATA-IN-DISPUTE', t: '有 1 条记录正在异议处理中', d: '提示', src: '平台', date: '2026-12-02' }, { code: 'PAY-SLIGHT', t: '平均超期约 18 天', d: '负面', src: '成员供方报送', date: '2026-11' }, { code: 'LEGAL-NONE', t: '无被执行和失信记录', d: '正面', src: '公开数据（司法）', date: '2026-12-12' }],
      aging: [86, 6, 3, 1, 4, 0, 0], trendPay: [70, 69, 70, 68, 69, 67, 68, 67, 66, 67, 66, 66], trendOver: [11, 12, 11, 13, 12, 14, 13, 14, 15, 14, 14, 14],
      pub: { hint: 'clear', items: [] }, signals: [{ date: '2026-12-02', cat: '平台', t: '被评价企业对 1 条记录提出异议', sev: '提示' }],
      my: { since: '2019-09', sales: '500–2000 万', settle: '账期', bal: 1426000, notDue: 1186000, over: [120000, 0, 0, 120000, 0, 0], dispute: 0, back: 520000, bill: 0 },
      statement: '本公司 2026 年 7–9 月部分货款延迟，系因两项市政工程业主方拨款延后所致，相关款项已于 2026 年 11 月陆续结清。（企业声明，不改变分数）',
      dispute: true,
    },
  ];
  C.forEach((c) => { c.band = c.direct ? 'top' : bandOf(c.score); });
  const byId = (id) => C.find((c) => c.id === id) || C[0];
  const MONTHS = ['2025-12', '2026-01', '2026-02', '2026-03', '2026-04', '2026-05', '2026-06', '2026-07', '2026-08', '2026-09', '2026-10', '2026-11'];

  /* ------------------------------------------------------------ 三端菜单
   * ph：该功能在第几期上线（对应设计报告第 8 章）；第一期打开第二期功能时页面给出说明。 */
  const PORTALS = {
    supplier: {
      name: '供方端', sub: '钢贸商 · 钢厂', color: '#2b6fd6', org: '江苏华锦钢铁贸易有限公司', user: '王建国', role: '风控主管', home: 'home.html',
      menu: [
        { group: '总览', items: [{ key: 'home', title: '工作台', icon: 'HomeFilled' }] },
        { group: '应收管理（自用工具）', items: [
          { key: 'receivables', title: '我的应收看板', icon: 'PieChart', ph: 1 },
          { key: 'upload', title: '月度账龄报送', icon: 'Upload', ph: 1 } ] },
        { group: '客户信用', items: [
          { key: 'search', title: '企业信用查询', icon: 'Search', ph: 2 },
          { key: 'report', title: '信用报告', icon: 'Document', ph: 2, hidden: true },
          { key: 'limit', title: '额度测算', icon: 'Coin', ph: 2 },
          { key: 'watchlist', title: '客户监控', icon: 'View', ph: 2 },
          { key: 'alerts', title: '预警中心', icon: 'Bell', ph: 2, badge: 6 } ] },
        { group: '异议与举证', items: [{ key: 'disputes', title: '待举证异议', icon: 'ChatLineSquare', ph: 2, badge: 1 }] },
        { group: '接入与权益', items: [
          { key: 'onboarding', title: '企业认证与协议', icon: 'Stamp', ph: 1 },
          { key: 'api', title: 'ERP 接口对接', icon: 'Connection', ph: 1 },
          { key: 'plan', title: '权益与用量', icon: 'Wallet', ph: 2 } ] },
      ],
    },
    subject: {
      name: '被评价企业端', sub: '采购企业 · 免费', color: '#18a058', org: '淮安金桥市政工程有限公司', user: '刘静', role: '财务经理', home: 'home.html',
      menu: [
        { group: '我的信用档案', items: [
          { key: 'home', title: '档案总览', icon: 'HomeFilled' },
          { key: 'records', title: '付款记录明细', icon: 'List' },
          { key: 'inquiries', title: '被查询记录', icon: 'Search' } ] },
        { group: '异议与声明', items: [
          { key: 'dispute', title: '异议办理', icon: 'EditPen', badge: 1 },
          { key: 'statement', title: '企业声明', icon: 'ChatDotSquare' } ] },
      ],
    },
    ops: {
      name: '运营后台', sub: '平台运营 · 合规', color: '#7044c4', org: '平台运营中心', user: '孙晓雯', role: '异议处理专员', home: 'disputes.html',
      menu: [
        { group: '异议与合规', items: [
          { key: 'disputes', title: '异议处理工作台', icon: 'Stamp', badge: 4 },
          { key: 'quality', title: '报送质量管理', icon: 'DataAnalysis' } ] },
        { group: '规则', items: [{ key: 'rules', title: '评分规则与版本', icon: 'SetUp' }] },
      ],
    },
  };

  /* ------------------------------------------------------------ 组件 */
  const AppLayout = {
    props: { portal: String, active: String, title: String, desc: String, ph: { type: Number, default: 0 } },
    data() { return { P: PORTALS[this.portal], s: state, search: window.location.search }; },
    computed: {
      phaseBlocked() { return this.portal === 'supplier' && this.s.phase === 'p1' && this.ph >= 2; },
    },
    methods: {
      set(k, v) { setState(k, v); },
    },
    template: `
    <div class="stp-shell">
      <aside class="stp-side">
        <a class="stp-logo" href="../index.html"><div class="stp-logo-mark">信</div><div class="stp-logo-text"><b>钢铁行业信用平台</b><span>高保真原型 · 数据均为虚构</span></div></a>
        <div class="stp-portal-badge"><i :style="{background:P.color}"></i>{{ P.name }}<span class="muted small" style="margin-left:auto;color:#8fa1b5">{{ P.sub }}</span></div>
        <template v-for="g in P.menu" :key="g.group">
          <div class="stp-menu-group">{{ g.group }}</div>
          <a v-for="m in g.items.filter(i=>!i.hidden || i.key===active)" :key="m.key" class="stp-menu-item" :class="{active:m.key===active}" :href="m.key + '.html' + (m.key==='report' ? search : '')">
            <el-icon><component :is="m.icon" /></el-icon><span>{{ m.title }}</span>
            <span v-if="portal==='supplier' && m.ph && s.phase==='p1' && m.ph>=2" class="stp-menu-phase">{{ m.ph===2?'二期':'三期' }}</span>
            <span v-else-if="m.badge" class="stp-menu-dot">{{ m.badge }}</span>
          </a>
        </template>
      </aside>
      <main class="stp-main">
        <header class="stp-header">
          <el-breadcrumb separator="/"><el-breadcrumb-item><a href="../index.html">原型入口</a></el-breadcrumb-item><el-breadcrumb-item>{{ P.name }}</el-breadcrumb-item><el-breadcrumb-item>{{ title }}</el-breadcrumb-item></el-breadcrumb>
          <div class="spacer"></div>
          <el-popover v-if="portal==='supplier'" placement="bottom-end" :width="360" trigger="click">
            <template #reference><span class="proto-switch"><el-icon><Operation /></el-icon>演示开关：{{ s.phase==='p1'?'第一期':'第二期' }} · {{ s.recip==='ok'?'报送达标':'报送未达标' }}</span></template>
            <div class="small" style="line-height:1.7">
              <b>上线阶段</b>（设计报告第 8 章）
              <el-radio-group :model-value="s.phase" @change="v=>set('phase',v)" size="small" class="mt8"><el-radio-button value="p1">第一期 单家自用工具</el-radio-button><el-radio-button value="p2">第二期 圈内互惠共享</el-radio-button></el-radio-group>
              <div class="muted mt8">第一期不共享任何一家的数据，只看自己的应收和公开信息；共享功能要等征信资格落定（【待定 1】）。</div>
              <el-divider style="margin:10px 0" />
              <b>本企业报送状态</b>（【待定 5】推荐严格互惠）
              <el-radio-group :model-value="s.recip" @change="v=>set('recip',v)" size="small" class="mt8"><el-radio-button value="ok">达标</el-radio-button><el-radio-button value="no">未达标</el-radio-button></el-radio-group>
              <div class="muted mt8">未达标时只能看公开数据版，看不到多方付款数据。</div>
            </div>
          </el-popover>
          <span class="stp-header-tool" @click="$info('原型演示：消息中心')"><el-badge is-dot><el-icon><Bell /></el-icon></el-badge></span>
          <div class="stp-user"><el-avatar :size="30" :style="{background:P.color}">{{ P.user.slice(0,1) }}</el-avatar><div class="meta"><b>{{ P.user }} · {{ P.role }}</b><span>{{ P.org }}</span></div></div>
        </header>
        <div class="stp-content">
          <div class="stp-page-head">
            <div><h1>{{ title }}</h1><p v-if="desc">{{ desc }}</p></div>
            <div class="actions"><slot name="actions"></slot></div>
          </div>
          <div v-if="phaseBlocked" class="demo-ribbon"><el-icon><InfoFilled /></el-icon><span>当前演示的是<b>第一期“单家自用工具”</b>：本页属于{{ ph===2?'第二期':'第三期' }}功能，资格落定、共享上线后才开放。下面展示的是上线后的样子，可在右上角“演示开关”切换。</span></div>
          <slot></slot>
        </div>
        <div class="stp-footer">钢铁行业信用数据平台 · 高保真原型（对应设计报告 V0.3）· 企业名称、统一社会信用代码、金额全部虚构 · 页面中的【待定 n】对应报告第 10 章需要业务方决定的事项</div>
      </main>
    </div>`,
  };

  const RiskTag = {
    props: { band: String, size: { type: String, default: '' } },
    computed: { b() { return BANDS[this.band] || BANDS.none; } },
    template: `<el-tooltip :content="b.range + ' 分 · 参考做法：' + b.tip + '（仅供参考，由供方自行决定）'" placement="top"><span class="risk-tag" :class="size" :style="{color:b.c, background:b.bg, borderColor:b.c+'55'}">{{ b.t }}</span></el-tooltip>`,
  };

  const ScoreRing = {
    props: { score: Number, band: String, size: { type: Number, default: 132 }, limited: Boolean },
    computed: {
      b() { return BANDS[this.band] || BANDS.none; },
      dash() { const r = 52, L = 2 * Math.PI * r; return { L, v: this.score == null ? 0 : (L * this.score) / 100 }; },
    },
    template: `
    <div class="score-ring" :style="{width:size+'px',height:size+'px'}">
      <svg viewBox="0 0 120 120"><circle cx="60" cy="60" r="52" fill="none" stroke="#eef1f5" stroke-width="10"/>
        <circle cx="60" cy="60" r="52" fill="none" :stroke="b.c" stroke-width="10" stroke-linecap="round" :stroke-dasharray="dash.v + ' ' + dash.L" transform="rotate(-90 60 60)"/></svg>
      <div class="sr-in"><b :style="{color:b.c}">{{ score==null ? '—' : score }}</b><span>{{ score==null ? '不出分' : '交易信用分' }}</span><em v-if="limited">来源有限</em></div>
    </div>`,
  };

  const Tbd = {
    props: { n: [String, Number], t: String },
    template: `<el-tooltip :content="t || ('对应设计报告第 10 章【待定 ' + n + '】，需要业务方决定')" placement="top"><span class="ex-tag">【待定 {{ n }}】</span></el-tooltip>`,
  };

  const VeChart = {
    props: { option: Object, height: { type: Number, default: 260 } },
    mounted() { this.c = echarts.init(this.$el); this.c.setOption(this.option); this._r = () => this.c && this.c.resize(); window.addEventListener('resize', this._r); },
    beforeUnmount() { window.removeEventListener('resize', this._r); this.c && this.c.dispose(); },
    watch: { option: { deep: true, handler(o) { this.c && this.c.setOption(o, true); } } },
    template: `<div :style="{height: height + 'px'}"></div>`,
  };

  const SharedGate = {
    props: { what: { type: String, default: '多方付款数据' } },
    computed: { why() { return state.phase === 'p1' ? 'p1' : state.recip !== 'ok' ? 'recip' : ''; } },
    template: `
    <div class="gate-box">
      <div class="gb-ic"><el-icon><Lock /></el-icon></div>
      <div class="flex1">
        <b>{{ what }}暂不可见</b>
        <p v-if="why==='p1'">第一期是“单家自用工具”，平台不把任何一家供方的数据提供给其他供方。共享功能要等企业征信资格落定后开放（设计报告 6.1、6.8，【待定 1】）。现在可以看到的是公开信息和本企业自己报送的数据。</p>
        <p v-else>本企业近期报送未达到互惠标准（按月报送、覆盖全部赊销客户、抽查无重大差错），按“报了才能看”的规则只能看公开数据版（【待定 5】）。补齐报送后下个工作日恢复。</p>
      </div>
      <el-button v-if="why==='recip'" type="primary" @click="$go('upload.html')">去补报</el-button>
    </div>`,
  };

  const mount = (opts) => {
    const app = createApp(Object.assign({ template: '#page' }, opts));
    app.use(ElementPlus, { locale: window.ElementPlusLocaleZhCn });
    Object.keys(ElementPlusIconsVue).forEach((k) => app.component(k, ElementPlusIconsVue[k]));
    app.component('app-layout', AppLayout);
    app.component('risk-tag', RiskTag);
    app.component('score-ring', ScoreRing);
    app.component('tbd', Tbd);
    app.component('ve-chart', VeChart);
    app.component('shared-gate', SharedGate);
    const g = app.config.globalProperties;
    Object.assign(g, { $fmt: fmt, $wan: wan, $BANDS: BANDS, $SUFF: SUFF, $PUBLIC_HINT: PUBLIC_HINT, $DIMS: DIMS, $AGING: AGING, $SEV: SEV, $state: state });
    g.$shared = shared;
    g.$go = (u) => { window.location.href = u; };
    g.$info = (msg) => ElementPlus.ElMessage({ message: msg, type: 'info' });
    g.$ok = (msg) => ElementPlus.ElMessage({ message: msg || '原型演示：操作已模拟完成', type: 'success' });
    g.$file = (act) => ElementPlus.ElMessage({ message: '静态原型不连后端、不生成真实文件，“' + act + '”只做演示。', type: 'info', duration: 3500, showClose: true });
    return app.mount('#app');
  };

  window.SCP = { fmt, wan, qs, state, setState, shared, BANDS, bandOf, SUFF, PUBLIC_HINT, DIMS, AGING, SEV, C, byId, MONTHS, PORTALS, mount };
})();
