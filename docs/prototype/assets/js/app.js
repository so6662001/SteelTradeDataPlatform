/* 钢贸上下游数据平台 · 高保真原型 · 公共框架（布局、通用组件、工具函数）
 * 纯静态：Vue 3 全局构建 + Element Plus + ECharts，全部从 assets/lib 本地加载。 */
(function () {
  const { createApp } = Vue;

  /* ------------------------------------------------------------------ 工具 */
  const fmt = (n, d = 0) => {
    if (n === null || n === undefined || n === '') return '—';
    return Number(n).toLocaleString('zh-CN', { minimumFractionDigits: d, maximumFractionDigits: d });
  };
  const pct = (n, d = 1) => (n === null || n === undefined ? '—' : (n > 0 ? '+' : '') + Number(n).toFixed(d) + '%');
  const rng = (seed) => {
    let a = seed >>> 0;
    return () => {
      a = (a + 0x6d2b79f5) >>> 0;
      let t = a;
      t = Math.imul(t ^ (t >>> 15), t | 1);
      t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
  };
  const hash = (s) => {
    let h = 2166136261;
    for (let i = 0; i < s.length; i++) { h ^= s.charCodeAt(i); h = Math.imul(h, 16777619); }
    return h >>> 0;
  };
  const pad = (n) => String(n).padStart(2, '0');
  const dateStr = (d) => d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate());
  const addDays = (s, n) => { const d = new Date(s + 'T00:00:00'); d.setDate(d.getDate() + n); return dateStr(d); };
  const dayList = (end, n) => Array.from({ length: n }, (_, i) => addDays(end, i - n + 1));

  /* 防反推展示规则（与运营后台“防反推参数”页的默认值一致）。
     rollKeep：上卷保留成员数，业务方 2026-12-01 14:39 UTC 确认取 3（原示例值 2），以后调小算放宽类变更 */
  const PV = { nMin: 20, k: 5, dom1: 50, dom2: 80, bands: ['5–9', '10–19', '20–49', '50+'], roundTon: 1, roundPrice: 10, kPrice: 8, rollKeep: 3, otherBrands: 3, coverBands: ['低于 30%', '30%–60%', '高于 60%'] };
  /* 价格覆盖率（有价销量 ÷ 全部销量）只以区间展示 */
  const coverBand = (r) => (r == null ? null : r < 0.3 ? '低于 30%' : r <= 0.6 ? '30%–60%' : '高于 60%');
  const band = (n) => (n == null || n < PV.k ? null : n < 10 ? '5–9' : n < 20 ? '10–19' : n < 50 ? '20–49' : '50+');
  const MASK_TIP = '样本不足，不予披露';

  /* 一维列表的披露处理：不满足门槛的成员与最小可见成员合并为“其他（合并披露）”。
   * items: [{name, n, ...数值字段}]，sumKeys: 需要求和的字段。 */
  const disclose = (items, sumKeys, sortKey) => {
    const key = sortKey || sumKeys[0];
    const visible = items.filter((i) => i.n >= PV.k && !i.dom).sort((a, b) => b[key] - a[key]);
    const masked = items.filter((i) => !(i.n >= PV.k && !i.dom));
    if (!masked.length) return { rows: visible, merged: null };
    const group = masked.slice();
    const gN = () => group.reduce((s, i) => s + i.n, 0);
    while ((group.length < 2 || gN() < PV.k) && visible.length > 1) group.push(visible.pop());
    const merged = { name: '其他（合并披露）', merged: true, members: group.map((g) => g.name), n: gN() };
    sumKeys.forEach((k2) => { merged[k2] = group.reduce((s, i) => s + (i[k2] || 0), 0); });
    return { rows: visible.concat([merged]), merged };
  };

  /* ------------------------------------------------------------------ 原型状态（跨页面保持）
   * gate：上游价格功能闸口（运营后台控制，默认关闭）；dnPrice：下游示例企业的价格上传开关（默认关闭）；
   * ns：下游示例企业的无库存经营申报状态（off 未申报、wait 待核实、on 已生效），用于演示标记期间各页面的样子。
   * mfr：上游示例厂家（steel 钢材厂家、ns 非钢材厂家、both 两类都有），用于演示可见范围怎样随资格品类变化（V0.11，AUTH-13、UP-115）；
   * ent：下游示例企业（steel 经营钢材的经销企业、ns 只经营非钢材的经销商），用于演示非钢材经销商的页面（V0.11，AUTH-14、DN-130）；
   * qual：上游示例厂家的资格状态（ok 已通过、none 未申请、wait 审核中、rejected 已驳回），未通过时只能看演示看板（AUTH-12）。
   * 同时写入 localStorage 与链接 hash，保证在各浏览器以 file:// 打开时都能跨页保持。 */
  /* td：导出文件下架的演示状态（业务方 2026-12-03 12:35 UTC）。none 没有下架申请；wait 已申请、待另一人复核，文件仍可下载；down 复核通过，已下架。
     在运营后台“防反推参数”页的“导出文件下架”里操作，上游“导出中心”跟着变 */
  const STATE_DEFAULT = { gate: 'closed', dnPrice: 'off', ns: 'off', mfr: 'steel', qual: 'ok', ent: 'steel', td: 'none' };
  const state = Vue.reactive(Object.assign({}, STATE_DEFAULT));
  const stateHash = () => {
    const diff = Object.keys(STATE_DEFAULT).filter((k) => state[k] !== STATE_DEFAULT[k]).map((k) => k + ':' + state[k]);
    return diff.length ? '#s=' + diff.join(',') : '';
  };
  (function loadState() {
    try { const s = JSON.parse(localStorage.getItem('stp-proto-state') || '{}'); Object.keys(STATE_DEFAULT).forEach((k) => { if (typeof s[k] === 'string') state[k] = s[k]; }); } catch (e) { /* ignore */ }
    const m = /#s=([^&]*)/.exec(location.hash || '');
    if (m) m[1].split(',').forEach((kv) => { const a = kv.split(':'); if (a[0] in STATE_DEFAULT && a[1]) state[a[0]] = a[1]; });
  })();
  const setState = (k, v) => {
    state[k] = v;
    try { localStorage.setItem('stp-proto-state', JSON.stringify(state)); } catch (e) { /* ignore */ }
    try { history.replaceState(null, '', location.pathname + location.search + (stateHash() || '#')); } catch (e) { /* ignore */ }
  };
  const withState = (u) => (/^[^#:?]+\.html(\?[^#]*)?$/.test(u) ? u + stateHash() : u);
  document.addEventListener('click', (e) => {
    const a = e.target.closest && e.target.closest('a[href]');
    if (!a) return;
    const h = a.getAttribute('href');
    if (/^[^#:?]+\.html(\?[^#]*)?$/.test(h) && stateHash()) { e.preventDefault(); location.href = h + stateHash(); }
  });

  /* ------------------------------------------------------------------ 上游示例厂家（V0.10 起；V0.11 按 N-72 的结论改为限定范围）
   * 资格品类按平台的大类登记，可以多个。厂家只能查看资格品类所在大类的数据（已确认 N-72，AUTH-13）：
   * 资格品类就是可见范围，由资格登记决定，不由页面上的筛选决定。
   * prods：资格审核时逐个大类记录的自产品名（OP-25）；src：这项资格来自哪家成员企业，不写的来自购买主体本身（AUTH-13，集团的范围取各成员的并集，已确认 N-80）。
   * 数据池里的企业、名额和订单等示例数据不随示例厂家切换，仍是东岳钢铁的那一份。企业名称均为虚构。 */
  const NS_CAT = '配套辅材';
  const STEEL_Q = ['建筑钢材', '热轧板卷', '中厚板', '管材', '型钢', '不锈钢'];
  const STEEL_P = { 建筑钢材: ['螺纹钢', '盘螺'], 热轧板卷: ['热轧卷板', '热轧带钢'], 中厚板: ['普碳中厚板', '低合金中厚板'], 管材: ['焊管', '镀锌管', '方矩管', '镀锌带方矩管', '热镀锌方矩管'], 型钢: ['H 型钢', '角钢'], 不锈钢: ['不锈钢冷轧卷板'] };
  const MFRS = {
    steel: { k: 'steel', t: '钢材厂家', org: '东岳钢铁集团有限公司', short: '东岳钢铁', brand: '东岳', brands: ['东岳'], quals: STEEL_Q.slice(), prods: STEEL_P, src: { 不锈钢: '东岳特钢有限公司' }, steel: true, ns: false, grp: 'steel', made: '螺纹钢、盘螺、热轧卷板、中厚板、焊管、镀锌管、方矩管、H 型钢、角钢；不锈钢冷轧卷板（东岳特钢有限公司）', members: ['东岳钢铁集团国际贸易有限公司', '东岳特钢有限公司'], validTo: '2027-09-11', passedAt: '2026-09-12' },
    ns: { k: 'ns', t: '非钢材厂家', org: '华固连接件制造有限公司', short: '华固连接件', brand: '华固', brands: ['华固', 'HG-LOCK'], quals: [NS_CAT], prods: { [NS_CAT]: ['钢筋连接套筒', '脚手架扣件'] }, src: {}, steel: false, ns: true, grp: 'ns', made: '钢筋连接套筒、脚手架扣件', members: [], validTo: '2027-11-17', passedAt: '2026-11-18' },
    both: { k: 'both', t: '两类都有', org: '东岳钢铁集团有限公司', short: '东岳钢铁', brand: '东岳', brands: ['东岳', '东岳紧固'], quals: STEEL_Q.concat([NS_CAT]), prods: Object.assign({ [NS_CAT]: ['钢筋连接套筒'] }, STEEL_P), src: { 不锈钢: '东岳特钢有限公司', [NS_CAT]: '东岳紧固件制造有限公司' }, steel: true, ns: true, grp: 'both', made: '螺纹钢、盘螺、热轧卷板、中厚板、焊管、镀锌管、方矩管、H 型钢、角钢；不锈钢冷轧卷板（东岳特钢有限公司）；钢筋连接套筒（东岳紧固件制造有限公司）', members: ['东岳钢铁集团国际贸易有限公司', '东岳特钢有限公司', '东岳紧固件制造有限公司'], validTo: '2027-09-11', passedAt: '2026-09-12' },
  };
  const mfrNow = () => MFRS[state.mfr] || MFRS.steel;

  /* ------------------------------------------------------------------ 可见品类范围（V0.11，AUTH-13、UP-115 至 UP-117、PV-118、PV-119）
   * SCOPE_OPT 是与待确认事项（N-79、N-80 的其余子问题、N-81）有关的开关，业务方的结论不同时改这里即可，不用改各页面：
   *   poolByCat：按资格大类分别判断品类有效池的最小规模（PV-119，推断，N-79）。关掉后只看在池企业总数；
   *   dirByDecl：名录只列申报经营本厂资格大类的企业（UP-116，推断，N-79）。关掉后名录不按经营大类收窄；
   *   history：减少资格大类后是否保留“只看历史”的入口（PV-120，推断，属于 N-80 没有确认的子问题）。当前不保留；
   *   catCounts：透明账本是否按大类显示订阅厂家数（DN-128，推断，N-81）。
   * scope 由 upstream-directory.js 在页面加载时按示例厂家算出（品类有效池的家数来自名录里企业的申报），并调用 M.applyScope 把品类树收窄。
   * eff：各资格大类的品类有效池 { name, n, min, short, ok, ns, src }；cats：当前提供数据的大类（资格大类里有效池满足最小规模的）。 */
  const SCOPE_OPT = { poolByCat: true, dirByDecl: true, history: false, catCounts: true };
  const scope = { on: false, quals: [], eff: [], cats: [], shortCats: [], steel: true, ns: true };
  const setScope = (eff) => {
    const m = mfrNow();
    scope.on = true; scope.quals = m.quals.slice(); scope.eff = eff;
    scope.cats = eff.filter((c) => c.ok).map((c) => c.name); scope.shortCats = eff.filter((c) => !c.ok);
    scope.steel = eff.some((c) => c.ok && !c.ns); scope.ns = eff.some((c) => c.ok && c.ns);
    scope.grp = scope.steel && scope.ns ? 'both' : scope.ns ? 'ns' : 'steel';
    if (window.M && M.applyScope) M.applyScope(scope.cats);
  };

  /* ------------------------------------------------------------------ 下游示例企业（V0.11，AUTH-14、DN-129、DN-130）
   * 下游准入扩大到经营平台受理品类的贸易、经销企业，包括只经营非钢材的经销商（已确认 N-75）。
   * cats 是画像里申报的经营大类（可多选），main 是其中的主营。只经营非钢材的企业：按数量计量，不显示价格上传设置。企业名称均为虚构。 */
  const ENTS = {
    steel: { k: 'steel', t: '钢材经销企业', org: '苏州恒运钢铁贸易有限公司', short: '苏州恒运', cats: ['建筑钢材', '热轧板卷', NS_CAT], main: '建筑钢材', nsOnly: false, scale: '50–100 万吨', scaleNs: '500 万元以下', anon: '华东·建材·A0321', brands: ['东岳', '金江'], unit: '吨' },
    ns: { k: 'ns', t: '非钢材经销商', org: '苏州固联建筑配件有限公司', short: '苏州固联', cats: [NS_CAT], main: NS_CAT, nsOnly: true, scale: '', scaleNs: '2000 万–1 亿元', anon: '华东·辅材·A0518', brands: ['华固'], unit: '个' },
  };
  const entNow = () => ENTS[state.ent] || ENTS.steel;
  /* 只经营非钢材的示例企业的上传情况（DN-130）：一套来源系统、行级模式；按数量计量，按数量单位分列，不同单位之间不合计；没有价格。
     各下游页面共用这一组数字，保持一致。 */
  const NS_ENT = {
    src: { code: 'SRC-HQ', name: '总部进销存软件', mode: '行级模式', from: '2026-08-12' },
    joined: '2026-08-12', months: 3, subs: 6, subsLast: 5, mill: '华固连接件', millAt: '2026-08-05',
    prods: [
      { name: '钢筋连接套筒', unit: '个', rows: 96, qty: 12480, stock: 386200, brand: '华固', n: '20–49' },
      { name: '脚手架扣件', unit: '套', rows: 64, qty: 7960, stock: 214500, brand: '苏北扣件', n: '10–19' },
      { name: '法兰', unit: '片', rows: 26, qty: 1120, stock: 38600, brand: '无品牌', n: '5–9' },
    ],
    rows: 186, filt: 8, fail: 2, pend: 5,
    /* 不必另做一套示例数据的页面：只经营非钢材的企业与经营钢材的经销企业在这一页没有差别 */
    same: ['invite', 'pause-exit'],
    /* 已按非钢材企业另做内容的页面 */
    ready: ['home', 'visibility', 'upload-settings', 'api-access', 'ledger', 'daily-summary'],
    /* 其余页面：示例数据仍是经营钢材的经销企业的，页面顶部说明这类企业在本页的差别 */
    diff: {
      'api-docs': '接口和字段相同。非钢材行 quantity、quantityUnit 必填，weight 选填；material 选填；millName 填生产厂家或品牌，没有的填“无品牌”；价格和金额字段一律丢弃（PRICE_DROPPED）。',
      'data-check': '明细里的重量列是数量和数量单位，没有价格列；与吨位有关的校验（如单笔吨位上限）不适用，改用按品名配置的数量阈值；品名不在平台字典里的进待映射队列，不参与聚合。',
      'upload-rules': '条件里没有吨位，用“单笔数量上下限”；没有材质、壁厚、厚度等钢材维度的条件；试算结果按数量单位分列，不同单位之间不合计。',
      benchmark: '行业对标按数量、到品名一级，没有价格对标；对标群体同样要满足最小贡献企业数。',
      'mill-relations': '报送达标的规则相同，“实际数据”里的量指数量；达标评定不分品类，厂家只看到达标状态。',
    },
  };

  /* ------------------------------------------------------------------ 三端菜单 */
  const PORTALS = {
    upstream: {
      name: '上游厂家端', color: '#409eff', org: '东岳钢铁集团有限公司', user: '周立明', role: '企业管理员', home: 'dashboard.html',
      menu: [
        { group: '数据洞察', items: [
          { key: 'dashboard', title: '聚合看板', icon: 'DataBoard' },
          { key: 'query', title: '多维查询', icon: 'Grid' },
          { key: 'price', title: '量价视图', icon: 'TrendCharts', gate: true },
          { key: 'export', title: '导出中心', icon: 'Download' } ] },
        { group: '数据池与选购', items: [
          { key: 'pool', title: '数据来源企业名单', icon: 'OfficeBuilding' },
          { key: 'directory', title: '企业名录选购', icon: 'ShoppingCart' },
          { key: 'quota-package', title: '批量购买名额包', icon: 'Box' } ] },
        { group: '协议户带动', items: [
          { key: 'dealer-invite', title: '协议户邀请与接入', icon: 'Promotion' } ] },
        { group: '订单与账务', items: [
          { key: 'orders', title: '订单与订阅', icon: 'Tickets' } ] },
        { group: '资格与试用', items: [
          { key: 'qualification', title: '厂家资格认证', icon: 'Medal', free: true },
          { key: 'demo', title: '模拟数据演示看板', icon: 'Monitor', free: true } ] },
      ],
    },
    downstream: {
      name: '下游经销端', color: '#18a058', org: '苏州恒运钢铁贸易有限公司', user: '陈海峰', role: '企业管理员', home: 'home.html',
      menu: [
        { group: '总览', items: [
          { key: 'home', title: '工作台', icon: 'HomeFilled' } ] },
        { group: '数据接入', items: [
          { key: 'api-access', title: 'ERP 接口接入', icon: 'Connection' },
          { key: 'api-docs', title: '接口文档中心', icon: 'Document' },
          { key: 'upload-rules', title: '上传条件规则', icon: 'Filter' },
          { key: 'upload-settings', title: '上传设置', icon: 'SetUp' } ] },
        { group: '数据自查', items: [
          { key: 'daily-summary', title: '每日上传汇总', icon: 'Calendar' },
          { key: 'data-check', title: '已上传数据自查', icon: 'Search' } ] },
        { group: '数据安全中心', items: [
          { key: 'visibility', title: '名称可见性设置', icon: 'View' },
          { key: 'ledger', title: '数据使用透明账本', icon: 'Notebook' },
          { key: 'pause-exit', title: '暂停与退出', icon: 'SwitchButton' } ] },
        { group: '权益与带动', items: [
          { key: 'benchmark', title: '行业对标数据', icon: 'Histogram' },
          { key: 'mill-relations', title: '带动关系与报送达标', icon: 'Link' },
          { key: 'invite', title: '邀请下级经销商', icon: 'Share', phase: '二期' } ] },
      ],
    },
    admin: {
      name: '平台运营后台', color: '#f0a020', org: '货袋子平台 · 数据板块', user: '林若彤', role: '运营主管', home: 'workbench.html',
      menu: [
        { group: '总览', items: [
          { key: 'workbench', title: '运营工作台', icon: 'Odometer' } ] },
        { group: '企业与数据池', items: [
          { key: 'enterprises', title: '企业管理', icon: 'OfficeBuilding' },
          { key: 'qualification-review', title: '厂家资格审核', icon: 'Stamp' },
          { key: 'scope', title: '可见范围管理', icon: 'View' },
          { key: 'ns-downstream', title: '非钢材下游准入与核对', icon: 'Box' },
          { key: 'pools', title: '数据池管理', icon: 'Coin' } ] },
        { group: '主数据', items: [
          { key: 'master-category', title: '全品类主数据工作台', icon: 'Files' },
          { key: 'master-region', title: '地区与仓库', icon: 'MapLocation' } ] },
        { group: '数据治理', items: [
          { key: 'quality', title: '数据质量监控', icon: 'DataLine' },
          { key: 'grain-monitor', title: '上传粒度监控', icon: 'Operation' },
          { key: 'privacy-params', title: '防反推参数', icon: 'Lock' },
          { key: 'price-control', title: '价格数据管控', icon: 'PriceTag' } ] },
        { group: '交易与奖励', items: [
          { key: 'billing', title: '订单与计费', icon: 'Tickets' },
          { key: 'referral-rewards', title: '带动奖励规则', icon: 'Present' } ] },
        { group: '安全审计', items: [
          { key: 'audit', title: '审计日志', icon: 'Memo' } ] },
      ],
    },
  };

  /* ------------------------------------------------------------------ 布局组件 */
  const AppLayout = {
    props: { portal: String, active: String, title: String, desc: String, watermark: Boolean, user: String, role: String },
    data() {
      return { P: PORTALS[this.portal], portals: PORTALS, state, mfrs: MFRS, ents: ENTS };
    },
    computed: {
      mfr() { return mfrNow(); },
      org() { return this.portal === 'upstream' ? this.mfr.org : this.portal === 'downstream' ? entNow().org : this.P.org; },
      /* 厂家资格审核通过前，上游只能看演示看板和资格认证页（AUTH-12、UP-113） */
      noQual() { return this.portal === 'upstream' && state.qual !== 'ok'; },
      nsDiff() { return this.portal === 'downstream' && entNow().nsOnly ? NS_ENT.diff[this.active] || '' : ''; },
      locked() { return this.noQual && !this.P.menu.some((g) => g.items.some((m) => m.key === this.active && m.free)); },
      qualText() { return { none: '尚未申请厂家资格', wait: '厂家资格正在审核', rejected: '厂家资格申请已被驳回' }[state.qual] || ''; },
      wm() {
        if (!this.watermark) return null;
        const text = this.org.replace('集团有限公司', '') + ' zhoulm 2026-11-24';
        const svg = "<svg xmlns='http://www.w3.org/2000/svg' width='320' height='200'><text x='20' y='120' transform='rotate(-22 160 100)' font-size='13' fill='rgba(60,80,110,0.13)' font-family='sans-serif'>" + text + '</text></svg>';
        return { backgroundImage: 'url("data:image/svg+xml;utf8,' + encodeURIComponent(svg) + '")' };
      },
    },
    methods: {
      setState,
      /* 量价视图只含资格大类内的钢材；资格大类全是非钢材的厂家没有量价视图，菜单不显示（UP-114、UP-115） */
      show(m) { return (!m.gate || state.gate === 'open') && !(this.portal === 'upstream' && m.key === 'price' && this.mfr.quals.every((c) => c === NS_CAT)); },
      /* 切换示例厂家、示例企业后重新加载：可见范围在页面加载时确定 */
      pick(k, v) { setState(k, v); location.reload(); },
      go(p) { location.href = withState('../' + p + '/' + PORTALS[p].home); },
      cmd(c) {
        if (c === 'index') location.href = withState('../index.html');
        else if (PORTALS[c]) this.go(c);
        else if (c === 'profile' && this.portal === 'upstream') location.href = withState('qualification.html');
        else ElementPlus.ElMessage({ message: '这是静态原型，没有做“' + ({ msg: '消息中心', member: '成员与角色', profile: '企业认证信息' }[c] || '这一项') + '”的页面：它复用货袋子平台现有的功能，不是数据板块新增的内容，也不是功能故障。', type: 'info', duration: 4500, showClose: true });
      },
    },
    template: `
    <div class="stp-shell">
      <aside class="stp-side">
        <a class="stp-logo" href="../index.html" title="返回原型入口">
          <span class="stp-logo-mark">袋</span>
          <span class="stp-logo-text"><b>货袋子</b><span>钢贸上下游数据平台</span></span>
        </a>
        <div class="stp-portal-badge"><i :style="{background:P.color}"></i>{{ P.name }}</div>
        <template v-for="g in P.menu" :key="g.group">
          <div class="stp-menu-group">{{ g.group }}</div>
          <template v-for="m in g.items" :key="m.key">
            <a v-if="show(m)" class="stp-menu-item" :class="{active: m.key===active}" :href="m.key + '.html'">
              <el-icon><component :is="m.icon" /></el-icon><span>{{ m.title }}</span><span v-if="m.phase" class="stp-menu-phase">{{ m.phase }}</span><el-icon v-if="noQual && !m.free" style="margin-left:auto;font-size:13px;opacity:.6"><Lock /></el-icon>
            </a>
          </template>
        </template>
        <div style="height:24px"></div>
      </aside>
      <div class="stp-main">
        <header class="stp-header">
          <el-breadcrumb separator="/">
            <el-breadcrumb-item>货袋子</el-breadcrumb-item>
            <el-breadcrumb-item>数据板块</el-breadcrumb-item>
            <el-breadcrumb-item>{{ P.name }}</el-breadcrumb-item>
            <el-breadcrumb-item>{{ title }}</el-breadcrumb-item>
          </el-breadcrumb>
          <span class="spacer"></span>
          <el-tooltip v-if="portal==='upstream'" placement="bottom" content="原型演示用：模拟运营后台的“上游价格功能闸口”。默认关闭；关闭时上游侧不出现任何价格入口、指标与导出列。正式环境由运营后台经双人复核后开启。">
            <span class="proto-switch">价格闸口
              <el-switch :model-value="state.gate==='open'" size="small" @change="v => setState('gate', v ? 'open' : 'closed')" />
              <b :style="{color: state.gate==='open' ? '#18a058' : '#8a94a3'}">{{ state.gate==='open' ? '已开放' : '未开放' }}</b>
            </span>
          </el-tooltip>
          <el-tooltip v-if="portal==='upstream'" placement="bottom" content="原型演示用：切换示例厂家，查看可见范围怎样随资格品类变化。厂家只能查看资格品类所在大类的数据，其他大类不出现在筛选项和结果里。数据池里的企业、名额和订单等示例数据不随之切换。切换后页面会重新加载。">
            <span class="proto-switch">示例厂家
              <el-select :model-value="state.mfr" size="small" style="width:124px" @change="v => pick('mfr', v)"><el-option v-for="(v,k) in mfrs" :key="k" :label="v.t" :value="k" /></el-select>
            </span>
          </el-tooltip>
          <el-tooltip v-if="portal==='downstream'" placement="bottom" content="原型演示用：切换示例企业。“非钢材经销商”是只经营非钢材品类的企业：按数量计量，不显示价格上传设置，接入引导用非钢材的示例。切换后页面会重新加载。">
            <span class="proto-switch">示例企业
              <el-select :model-value="state.ent" size="small" style="width:132px" @change="v => pick('ent', v)"><el-option v-for="(v,k) in ents" :key="k" :label="v.t" :value="k" /></el-select>
            </span>
          </el-tooltip>
          <a class="stp-header-tool" href="../index.html"><el-icon><Menu /></el-icon>原型导航</a>
          <el-dropdown @command="cmd">
            <span class="stp-header-tool"><el-icon><Switch /></el-icon>切换身份<el-icon><ArrowDown /></el-icon></span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item v-for="(v,k) in portals" :key="k" :command="k" :disabled="k===portal">
                  <span class="dot" :style="{background:v.color}"></span>{{ v.name }}<span v-if="k===portal" class="muted small">（当前）</span>
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <el-badge :value="portal==='admin'?12:3" :max="99"><el-icon :size="18" style="color:#5b6778;cursor:pointer" @click="cmd('msg')"><Bell /></el-icon></el-badge>
          <el-dropdown @command="cmd">
            <span class="stp-user">
              <el-avatar :size="30" :style="{background:P.color}">{{ (user || P.user).slice(0,1) }}</el-avatar>
              <span class="meta"><b>{{ user || P.user }} · {{ role || P.role }}</b><span>{{ org }}</span></span>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="member">成员与角色</el-dropdown-item>
                <el-dropdown-item command="profile">{{ portal==='upstream' ? '厂家资格认证' : '企业认证信息' }}</el-dropdown-item>
                <el-dropdown-item command="index" divided>返回原型入口</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </header>
        <main class="stp-content">
          <div v-if="wm" class="stp-watermark" :style="wm"></div>
          <div class="stp-page-head">
            <div><h1>{{ title }}</h1><p v-if="desc">{{ desc }}</p></div>
            <div class="actions" v-if="!locked"><slot name="actions"></slot></div>
          </div>
          <div v-if="locked" class="card" style="text-align:center;padding:56px 24px">
            <el-icon :size="44" style="color:#c0c8d4"><Lock /></el-icon>
            <h3 style="margin:14px 0 6px">{{ qualText }}，暂时不能使用“{{ title }}”</h3>
            <p class="muted" style="margin:0 auto 18px;max-width:560px">厂家资格审核通过后，才能浏览名录、下单和查看聚合数据。在此之前可以先看模拟数据的演示看板，了解产品的样子。</p>
            <a href="qualification.html"><el-button type="primary">{{ state.qual === 'wait' ? '查看审核进度' : '去申请厂家资格' }}</el-button></a>
            <a href="demo.html" style="margin-left:10px"><el-button>看演示看板</el-button></a>
            <div class="small muted" style="margin-top:16px">原型演示：资格状态在“厂家资格认证”页右上角切换。<a href="javascript:;" @click="setState('qual', 'ok')">恢复为“已通过”</a></div>
          </div>
          <template v-else>
            <div v-if="nsDiff" class="ns-diff"><el-icon><InfoFilled /></el-icon><div><b>当前示例企业只经营非钢材。</b>本页的示例数据仍是经营钢材的经销企业的，原型没有另做一套。对只经营非钢材的企业，本页的差别是：{{ nsDiff }}</div></div>
            <slot></slot>
          </template>
        </main>
        <op-dialog></op-dialog>
        <footer class="stp-footer">货袋子 · 钢贸上下游数据平台 高保真原型 · 页面数据均为模拟数据，企业名称均为虚构</footer>
      </div>
    </div>`,
  };

  /* ------------------------------------------------------------------ 通用组件 */
  const MaskCell = {
    props: { tip: String, lg: Boolean },
    template: `<el-tooltip placement="top" :content="tip || '样本不足，不予披露'"><span class="mask-cell" :class="{lg}">—</span></el-tooltip>`,
  };
  /* 数值单元格：null 即被屏蔽 */
  const VNum = {
    props: { v: { default: null }, d: { type: Number, default: 0 }, suffix: String, tip: String, signed: Boolean },
    computed: {
      text() { return (this.signed && this.v > 0 ? '+' : '') + fmt(this.v, this.d) + (this.suffix || ''); },
      cls() { return this.signed ? (this.v > 0 ? 'up' : this.v < 0 ? 'down' : '') : ''; },
    },
    template: `<mask-cell v-if="v===null || v===undefined" :tip="tip" /><span v-else class="num" :class="cls">{{ text }}</span>`,
  };
  const ContribTag = {
    props: { n: { default: null }, band: String, label: String },
    computed: { b() { return this.band || band(this.n); } },
    template: `<mask-cell v-if="!b" />
      <el-tooltip v-else placement="top" content="贡献企业数只展示区间，不展示精确家数与企业名称">
        <span class="contrib-tag" :class="{b1: b==='5–9'}"><el-icon><UserFilled /></el-icon>{{ label || '' }}{{ b }} 家</span>
      </el-tooltip>`,
  };
  /* 价格覆盖率区间标签（上游侧每个价格数旁展示） */
  const CoverTag = {
    props: { r: { default: null }, band: String },
    computed: { b() { return this.band || coverBand(this.r); } },
    template: `<mask-cell v-if="!b" />
      <el-tooltip v-else placement="top" content="价格覆盖率 = 有价样本销量 ÷ 全部销量，只展示区间；不披露有价样本的精确销量与金额合计">
        <span class="cover-tag">覆盖率 {{ b }}</span>
      </el-tooltip>`,
  };
  /* 分品类统计维度表：按统计维度模板的固定路径展示。
     披露与上卷结果来自 M.dimTree，看板、查询、导出预览与运营后台共用，同一范围、同一层级只有一种划分。
     segOnly：只看某一个规格段之下的单规格（多维查询从规格段层级下钻到单规格层级时使用）；drill：规格段可点击下钻，触发 drill 事件。
     管材的“规格 × 壁厚段”（PV-106）按规格段分组、按壁厚段逐列判定：每一列的父节点是本规格段的“规格段 × 壁厚段”格子，
     样本不足的列整列上卷到“小计”行；不提供“规格（不分壁厚）”的行合计，也不提供按壁厚段的列合计 */
  const DimTable = {
    props: { name: String, total: { type: Number, default: 0 }, n: { type: Number, default: 0 }, metric: { type: String, default: '销量' }, level: { type: String, default: '' }, seed: { type: String, default: '' },
      segW: Array, nScale: Number, segFilter: { type: Array, default: () => [] }, d2Filter: { type: Array, default: () => [] }, note: { type: Boolean, default: true }, compact: Boolean,
      segOnly: { type: String, default: '' }, drill: Boolean, pick: { type: String, default: '' },
      /* 按具体数值设的条件（UP-108）：v1Filter 第一维度的取值（板材的具体厚度），v2Filter 第二维度的取值（管材的具体壁厚、板材的具体宽度）。只收窄展示，不改变判定 */
      v1Filter: { type: Array, default: () => [] }, v2Filter: { type: Array, default: () => [] },
      /* 这个地区范围内被追加屏蔽的格子（PV-132）：{ '第一维度成员|第二维度成员': 1 }，交给披露判定当作样本不足的格子处理，展示上不区分 */
      sup: { type: Object, default: null } },
    emits: ['drill'],
    computed: {
      d() { return M.dimsOf(this.name); },
      t() { return M.dimTree(this.name, this.total, this.n, { level: this.level, seed: this.seed, segW: this.segW, nScale: this.nScale, pick: this.pick || this.segOnly, sup: this.sup }); },
      grouped() { return this.t.groups.some((g) => g.seg); },
      /* 实际取值层级的三种表（M.dimTree 的 kind）：sv 管材“规格段 × 壁厚”，pxv 管材“规格 × 壁厚”（一次看一个规格段），bxv 板材“厚度 × 宽度”（一次看一个宽度段） */
      kind() { return this.t.prodRolled ? '' : this.t.kind || ''; },
      hd() { return Object.assign({ grp: this.d.d1.segName, row: this.grouped ? this.d.d1.name : this.d.d1.segName, col: this.d2Name }, this.t.hd || {}); },
      cols() {
        const vf = this.kind === 'bxv' && this.v2Filter.some((v) => this.t.cols.indexOf(v) >= 0) ? this.v2Filter : null;
        return this.t.cols.map((c, i) => ({ name: c, label: c, i })).filter((c) => (vf ? vf.indexOf(c.name) >= 0 : this.kind || !this.d2Filter.length || this.d2Filter.indexOf(c.name) >= 0));
      },
      svCols() { const keep = (nm) => (this.segOnly ? nm === this.segOnly : !this.segFilter.length || this.segFilter.indexOf(nm) >= 0); return this.t.prow.map((r, i) => ({ i, name: r.name, merged: r.merged, r })).filter((c) => keep(c.name)); },
      /* 取值条件对行的收窄：管材的行是壁厚取值（按 v2Filter），板材的行是具体厚度（按 v1Filter）。没有所选取值的段不显示 */
      flatHead() { return !!this.d.flat && !this.kind && this.t.cols.length > 0 && !this.grouped; },
      rowVals() { return this.d.pipeVal ? this.v2Filter : this.d.d1.valOpen ? this.v1Filter : []; },
      svGroups() { return this.narrow(this.t.groups.filter((g) => !this.d2Filter.length || this.d2Filter.indexOf(g.seg) >= 0), this.d.d2.bands, this.d.d2.vals); },
      groups() {
        if (this.kind === 'pxv') return this.narrow(this.t.groups.filter((g) => g.whole || g.merged || !this.d2Filter.length || this.d2Filter.indexOf(g.seg) >= 0), this.d.d2.bands, this.d.d2.vals);
        if (this.rowVals.length && this.d.d1.valOpen && this.grouped) return this.narrow(this.groupsBase, this.d.d1.bands, this.d.d1.fine);
        return this.groupsBase;
      },
      groupsBase() {
        const keep = (nm) => (this.segOnly && this.kind !== 'pxv' ? nm === this.segOnly : !this.segFilter.length || this.segFilter.indexOf(nm) >= 0);
        return this.t.groups.filter((g) => !g.seg || keep(g.seg)).map((g) => Object.assign({}, g, { rows: (g.rows || []).filter((r) => g.seg || r.kind !== 'seg' || keep(r.name)) }));
      },
      /* “其他（合并披露）”列：只看一个规格段时，只在该规格段确有合并项时出现 */
      otherCol() { return this.t.colwise ? this.groups.some((g) => g.parent && g.parent.other) : !!this.t.hasOther; },
      span() { return this.cols.length + (this.otherCol ? 1 : 0); },
      d2Name() { return this.d.d2 ? this.d.d2.name : ''; },
      pathText() { return this.d.pathText; },
      filtered() { return this.segFilter.length > 0 || this.d2Filter.length > 0 || this.v1Filter.length > 0 || this.v2Filter.length > 0; },
      segPlain() { return this.d.levels.find((l) => l.k === 'seg').t; },
      canDrill() { return this.drill && !!this.d.specLevel; },
      /* 只看一个规格段时，合计行给出该规格段的合计 */
      foot() { if (this.hd.foot) return { label: this.hd.foot, v: this.t.total, n: this.t.n, seg: true }; const g = this.segOnly ? this.t.groups.find((x) => x.seg === this.segOnly) : null; return g ? { label: g.seg + ' 合计', v: g.total, n: g.n, seg: true } : { label: this.name + '合计', v: this.t.total, n: this.t.n }; },
      /* 按实际取值单独展示的格子占比（UP-109），只给比例，不给企业数 */
      valPct() { const s = this.t.vshare; return s && s.all ? Math.round(s.ok / s.all * 100) : null; },
    },
    methods: {
      fmt, band,
      narrow(gs, bands, vals) {
        const vf = this.rowVals;
        if (!vf.length) return gs;
        return gs.filter((g) => { const m = vals[bands.indexOf(g.seg)]; return g.whole || (m && m.some((v) => vf.indexOf(v) >= 0)); }).map((g) => Object.assign({}, g, { rows: (g.rows || []).filter((r) => r.merged || vf.indexOf(r.name) >= 0) }));
      },
      memberText(ms) { return ms.join('、'); },
      hasOthers(g) { return (g.others || []).some((x) => x); },
    },
    template: `<div class="dim-table">
      <div class="dim-cap">指标：<b>{{ metric }}</b>　单位：<span class="unit-pill" :class="{ns: !d.steel}">{{ t.unit }}</span>　披露层级：<b>{{ t.prodRolled ? '品名' : t.levelName }}</b><template v-if="segOnly">　范围：<b>{{ segOnly }}</b></template></div>
      <table v-if="t.colwise && !t.prodRolled" class="plain-table cross" :class="{compact}">
        <thead><tr>
          <th v-if="!segOnly">{{ d.d1.segName }}</th><th>{{ d.d1.name }}</th>
          <th v-for="c in cols" :key="c.name" class="r">{{ c.label }}</th>
          <th v-if="otherCol" class="r"><el-tooltip placement="top" :content="'同一' + d.d1.segName + '下不满足披露条件的' + d2Name + '段，与最小的可见段合并为一项披露'"><span>其他<br>（合并披露）</span></el-tooltip></th>
          <th class="r nowrap">{{ d.d1.segName }}合计</th>
          <th class="c">贡献企业数</th>
        </tr></thead>
        <tbody>
          <template v-for="g in groups" :key="g.seg">
            <tr v-if="g.rolled" class="roll-row">
              <td v-if="!segOnly" class="nowrap seg-cell"><template v-if="g.merged"><el-tooltip placement="top" :content="'合并成员：' + g.members.join('、')"><span>其他<span class="merged-row-tag">合并披露</span></span></el-tooltip></template><template v-else>{{ g.seg }}</template></td>
              <td :colspan="1 + span" class="roll-cell"><el-tooltip placement="top" content="样本不足，已合并到上一级"><span><el-icon><Top /></el-icon>{{ segPlain }}<span class="roll-tag">已上卷</span></span></el-tooltip></td>
              <td class="r"><b class="num">{{ fmt(g.total) }}</b></td><td class="c"><contrib-tag :n="g.n" /></td>
            </tr>
            <template v-else>
              <tr v-for="(r, ri) in g.rows" :key="g.seg + r.name">
                <td v-if="ri === 0 && !segOnly" :rowspan="g.rows.length + (hasOthers(g) ? 2 : 1)" class="nowrap seg-cell">{{ g.seg }}</td>
                <td class="nowrap">{{ r.name }}</td>
                <td v-for="c in cols" :key="c.name" class="r">
                  <el-tooltip v-if="r.cells[c.i].state === 'ok'" placement="top" :content="'贡献企业数：' + band(r.cells[c.i].n) + ' 家'"><span class="num">{{ fmt(r.cells[c.i].v) }}</span></el-tooltip>
                  <el-tooltip v-else-if="r.cells[c.i].state === 'merged'" placement="top" content="已并入本规格段、本列的“其他（合并披露）”"><span class="merge-mark">已合并</span></el-tooltip>
                  <el-tooltip v-else placement="top" :content="'这一列样本不足，已上卷到本规格段的“' + t.upName + '”，见小计行'"><span class="up-mark"><el-icon><Top /></el-icon></span></el-tooltip>
                </td>
                <td v-if="otherCol" class="r"><span class="muted">—</span></td>
                <td v-if="ri === 0" :rowspan="g.rows.length + (hasOthers(g) ? 1 : 0)" colspan="2" class="c na-cell">不提供<br>“{{ d.d1.name }}（不分{{ d2Name }}）”</td>
              </tr>
              <tr v-if="hasOthers(g)" class="merged">
                <td class="nowrap"><span>其他<span class="merged-row-tag">合并披露</span></span></td>
                <td v-for="c in cols" :key="c.name" class="r"><el-tooltip v-if="g.others[c.i]" placement="top" :content="'合并成员：' + memberText(g.others[c.i].members) + '；贡献企业数：' + band(g.others[c.i].n) + ' 家'"><span class="num">{{ fmt(g.others[c.i].v) }}</span></el-tooltip><span v-else class="muted">—</span></td>
                <td v-if="otherCol" class="r"><span class="muted">—</span></td>
              </tr>
              <tr class="sub-row">
                <td class="nowrap"><b>{{ segOnly ? g.seg + ' ' : '' }}小计</b><div class="small muted">{{ t.upName }}</div></td>
                <td v-for="c in cols" :key="c.name" class="r">
                  <template v-if="g.parent.cells[c.i].state === 'ok'"><el-tooltip placement="top" :content="(g.colState[c.i] === 'rolled' ? '本列的各规格样本不足，已上卷到这一格；' : '') + '贡献企业数：' + band(g.parent.cells[c.i].n) + ' 家'"><span><b class="num">{{ fmt(g.parent.cells[c.i].v) }}</b><span v-if="g.colState[c.i] === 'rolled'" class="roll-tag">已上卷</span></span></el-tooltip></template>
                  <el-tooltip v-else placement="top" content="已并入本行的“其他（合并披露）”"><span class="merge-mark">已合并</span></el-tooltip>
                </td>
                <td v-if="otherCol" class="r"><el-tooltip v-if="g.parent.other" placement="top" :content="'合并成员：' + memberText(g.parent.other.members) + '；贡献企业数：' + band(g.parent.other.n) + ' 家'"><span class="num">{{ fmt(g.parent.other.v) }}</span></el-tooltip><span v-else class="muted">—</span></td>
                <td class="r"><b class="num">{{ fmt(g.total) }}</b></td><td class="c"><contrib-tag :n="g.n" /></td>
              </tr>
            </template>
          </template>
          <tr v-if="!segOnly" class="total"><td :colspan="2 + span">{{ name }}合计<span v-if="filtered" class="muted small">（全部{{ d.d1.name }}、全部{{ d2Name }}，不随筛选变化）</span></td><td class="r"><b class="num">{{ fmt(t.total) }}</b></td><td class="c"><contrib-tag :n="t.n" /></td></tr>
        </tbody>
      </table>
      <table v-else-if="kind === 'sv'" class="plain-table cross" :class="{compact}">
        <thead><tr>
          <th>{{ d.d2.segName }}</th><th>{{ d.d2.name }}<span class="muted small">（{{ d.tpl.dims[1].unit }}）</span></th>
          <th v-for="c in svCols" :key="c.i" class="r">{{ c.name }}</th>
        </tr></thead>
        <tbody>
          <template v-for="g in svGroups" :key="g.seg">
            <tr v-if="g.plain" class="sub-row">
              <td class="nowrap seg-cell">{{ g.seg }}</td><td class="small muted">{{ g.noVal ? '表内没有取值，按段' : '按段' }}</td>
              <td v-for="c in svCols" :key="c.i" class="r">
                <el-tooltip v-if="g.parent.cells[c.i].state === 'ok'" placement="top" :content="'贡献企业数：' + band(g.parent.cells[c.i].n) + ' 家'"><b class="num">{{ fmt(g.parent.cells[c.i].v) }}</b></el-tooltip>
                <el-tooltip v-else-if="g.parent.cells[c.i].state === 'merged'" placement="top" :content="'已并入本列的“其他' + d.d2.segName + '（合并披露）”'"><span class="merge-mark">已合并</span></el-tooltip>
                <span v-else class="muted">—</span>
              </td>
            </tr>
            <template v-else>
              <tr v-for="(r, ri) in g.rows" :key="g.seg + r.name">
                <td v-if="ri === 0" :rowspan="g.rows.length + (hasOthers(g) ? 2 : 1)" class="nowrap seg-cell">{{ g.seg }}</td>
                <td class="nowrap"><el-tooltip v-if="r.name === '其他取值'" placement="top" content="不在标准取值表内的数值，以及按段上传、没有具体数值的数据"><span>{{ r.name }}</span></el-tooltip><b v-else class="num">{{ r.name }}</b></td>
                <td v-for="c in svCols" :key="c.i" class="r">
                  <el-tooltip v-if="r.cells[c.i].state === 'ok'" placement="top" :content="'贡献企业数：' + band(r.cells[c.i].n) + ' 家'"><span class="num">{{ fmt(r.cells[c.i].v) }}</span></el-tooltip>
                  <el-tooltip v-else-if="r.cells[c.i].state === 'merged'" placement="top" content="已并入本段、本列的“其他（合并披露）”"><span class="merge-mark">已合并</span></el-tooltip>
                  <el-tooltip v-else placement="top" :content="'这一列样本不足，已退回“' + t.upName + '”，见小计行'"><span class="up-mark"><el-icon><Top /></el-icon></span></el-tooltip>
                </td>
              </tr>
              <tr v-if="hasOthers(g)" class="merged">
                <td class="nowrap"><span>其他<span class="merged-row-tag">合并披露</span></span></td>
                <td v-for="c in svCols" :key="c.i" class="r"><el-tooltip v-if="g.others[c.i]" placement="top" :content="'合并成员：' + memberText(g.others[c.i].members) + '；贡献企业数：' + band(g.others[c.i].n) + ' 家'"><span class="num">{{ fmt(g.others[c.i].v) }}</span></el-tooltip><span v-else class="muted">—</span></td>
              </tr>
              <tr class="sub-row">
                <td class="nowrap"><b>小计</b><span class="small muted">　{{ t.upName }}</span></td>
                <td v-for="c in svCols" :key="c.i" class="r">
                  <el-tooltip v-if="g.parent.cells[c.i].state === 'ok'" placement="top" :content="(g.colState[c.i] === 'rolled' ? '本段的各取值样本不足，已退回这一格；' : '') + '贡献企业数：' + band(g.parent.cells[c.i].n) + ' 家'"><span><b class="num">{{ fmt(g.parent.cells[c.i].v) }}</b><span v-if="g.colState[c.i] === 'rolled'" class="roll-tag">已上卷</span></span></el-tooltip>
                  <el-tooltip v-else-if="g.parent.cells[c.i].state === 'merged'" placement="top" :content="'已并入本列的“其他' + d.d2.segName + '（合并披露）”'"><span class="merge-mark">已合并</span></el-tooltip>
                  <span v-else class="muted">—</span>
                </td>
              </tr>
            </template>
          </template>
          <tr v-if="svCols.some((c) => c.r.other)" class="merged">
            <td colspan="2">其他{{ d.d2.segName }}<span class="merged-row-tag">合并披露</span></td>
            <td v-for="c in svCols" :key="c.i" class="r"><el-tooltip v-if="c.r.other" placement="top" :content="'合并成员：' + memberText(c.r.other.members) + '；贡献企业数：' + band(c.r.other.n) + ' 家'"><span class="num">{{ fmt(c.r.other.v) }}</span></el-tooltip><span v-else class="muted">—</span></td>
          </tr>
          <tr class="total"><td colspan="2">{{ segPlain }}合计</td>
            <td v-for="c in svCols" :key="c.i" class="r"><b class="num">{{ fmt(c.r.total) }}</b><el-tooltip v-if="c.r.state === 'rolled'" placement="top" content="样本不足，已合并到上一级"><span class="roll-tag">已上卷</span></el-tooltip></td></tr>
          <tr class="total"><td colspan="2">贡献企业数</td><td v-for="c in svCols" :key="c.i" class="r"><contrib-tag :n="c.r.n" /></td></tr>
        </tbody>
      </table>
      <table v-else class="plain-table cross" :class="{compact, 'flat-x': flatHead}">
        <thead v-if="flatHead">
          <tr>
            <th rowspan="2">{{ hd.row }}<span v-if="d.tplKey === '板材'" class="muted small">（{{ d.d1.unit }}）</span></th>
            <th :colspan="cols.length" class="c flat-top">{{ d2Name }}<span class="muted small">（{{ d.d2.unit }}）</span></th>
            <th v-if="otherCol" rowspan="2" class="r"><el-tooltip placement="top" :content="'同一' + hd.row + '下样本不足的' + d2Name + '，与最小的可见项合并为一项披露'"><span>其他<br>（合并披露）</span></el-tooltip></th>
            <th rowspan="2" class="r nowrap">{{ hd.rowTotal || hd.row + '合计' }}（{{ t.unit }}）</th>
            <th rowspan="2" class="c">贡献企业数</th>
          </tr>
          <tr><th v-for="c in cols" :key="c.name" class="r nowrap">{{ c.label }}</th></tr>
        </thead>
        <thead v-else><tr>
          <th v-if="grouped">{{ hd.grp }}</th>
          <th>{{ hd.row }}</th>
          <th v-for="c in cols" :key="c.name" class="r">{{ c.label }}</th>
          <th v-if="t.cols.length && otherCol" class="r"><el-tooltip placement="top" :content="'同一' + hd.row + '下不满足披露条件的' + hd.col + (kind ? '' : '段') + '，与最小的可见项合并为一项披露' + (t.both ? '（与“' + d.side + '”上的合并一致）' : '')"><span>其他<br>（合并披露）</span></el-tooltip></th>
          <th class="r nowrap">{{ t.cols.length ? (hd.rowTotal || hd.row + '合计') : metric }}（{{ t.unit }}）</th>
          <th v-if="!t.cols.length" class="r">占比</th>
          <th class="c">贡献企业数</th>
        </tr></thead>
        <tbody>
          <tr v-if="t.prodRolled">
            <td :colspan="1 + (grouped ? 1 : 0) + span"><b>{{ name }}</b><el-tooltip placement="top" content="样本不足，已合并到上一级"><span class="roll-tag">已上卷</span></el-tooltip></td>
            <td class="r"><b class="num">{{ fmt(t.total) }}</b></td><td v-if="!t.cols.length" class="r">100%</td><td class="c"><contrib-tag :n="t.n" /></td>
          </tr>
          <template v-for="g in groups" :key="g.seg || 'all'">
            <tr v-if="g.rolled" class="roll-row">
              <td class="nowrap seg-cell">{{ g.seg }}</td>
              <td :colspan="1 + span" class="roll-cell"><template v-if="g.merged && kind === 'pxv'"><el-tooltip placement="top" :content="'合并成员：' + g.members.join('、')"><span><span class="merged-row-tag" style="margin-left:0">合并披露</span></span></el-tooltip></template><template v-else-if="g.plain"><span class="muted">{{ hd.grpUp }}，这一段按段展示</span></template><el-tooltip v-else placement="top" content="样本不足，已合并到上一级"><span><el-icon><Top /></el-icon>{{ g.whole ? hd.segUp : hd.grpUp || d.d1.segName }}<span class="roll-tag">已上卷</span></span></el-tooltip></td>
              <td class="r"><b class="num">{{ fmt(g.total) }}</b></td><td v-if="!t.cols.length" class="r"><span class="num">{{ (g.total / t.total * 100).toFixed(1) }}%</span></td><td class="c"><contrib-tag :n="g.n" /></td>
            </tr>
            <tr v-else v-for="(r, ri) in g.rows" :key="g.seg + r.name" :class="{merged: r.merged}">
              <td v-if="grouped && ri === 0" :rowspan="g.rows.length" class="nowrap seg-cell">{{ g.seg }}</td>
              <td class="nowrap"><template v-if="r.merged"><el-tooltip placement="top" :content="'合并成员：' + r.members.join('、')"><span>其他<span class="merged-row-tag">合并披露</span></span></el-tooltip></template>
                <a v-else-if="canDrill && r.kind === 'seg'" class="drill-link" @click="$emit('drill', r.name)">{{ r.name }} ›</a><template v-else>{{ r.name }}</template></td>
              <template v-if="t.cols.length">
                <td v-if="r.state === 'closed'" :colspan="span" class="roll-cell"><span class="closed-tag">{{ d.closedText }}</span></td>
                <td v-else-if="r.na" :colspan="span" class="roll-cell"><el-tooltip placement="top" :content="'这一格在“' + hd.rowUp + '”上没有单独显示，不再往下展开'"><span class="merge-mark">已合并</span></el-tooltip></td>
                <td v-else-if="r.state === 'rolled'" :colspan="span" class="roll-cell"><el-tooltip placement="top" content="样本不足，已合并到上一级"><span><el-icon><Top /></el-icon>{{ kind && !r.up2 ? (r.merged ? hd.grpUp : hd.rowUp) : r.merged ? '不分' + d2Name : (r.kind === 'seg' ? d.d1.segName : d.d1.name) + '（不分' + d2Name + '）' }}<span class="roll-tag">已上卷</span></span></el-tooltip></td>
                <template v-else>
                  <td v-for="c in cols" :key="c.name" class="r">
                    <el-tooltip v-if="r.cells[c.i].state === 'ok'" placement="top" :content="'贡献企业数：' + band(r.cells[c.i].n) + ' 家'"><span class="num">{{ fmt(r.cells[c.i].v) }}</span></el-tooltip>
                    <el-tooltip v-else placement="top" content="已并入本行的“其他（合并披露）”"><span class="merge-mark">已合并</span></el-tooltip>
                  </td>
                  <td v-if="otherCol" class="r"><el-tooltip v-if="r.other" placement="top" :content="'合并成员：' + memberText(r.other.members) + '；贡献企业数：' + band(r.other.n) + ' 家'"><span class="num">{{ fmt(r.other.v) }}</span></el-tooltip><span v-else class="muted">—</span></td>
                </template>
              </template>
              <td class="r"><span v-if="r.na || (kind === 'bxv' && r.state === 'closed')" class="muted">—</span><b v-else class="num">{{ fmt(r.total) }}</b></td>
              <td v-if="!t.cols.length" class="r"><span class="num">{{ (r.total / foot.v * 100).toFixed(1) }}%</span></td>
              <td class="c"><span v-if="r.na || (kind === 'bxv' && r.state === 'closed')" class="muted">—</span><contrib-tag v-else :n="r.n" /></td>
            </tr>
          </template>
          <tr v-if="!hd.noFoot" class="total"><td :colspan="1 + (grouped ? 1 : 0) + span">{{ foot.label }}<span v-if="filtered && !foot.seg" class="muted small">（全部{{ d.d1.name }}{{ d.d2 ? '、全部' + d2Name : '' }}，不随筛选变化）</span></td><td class="r"><b class="num">{{ fmt(foot.v) }}</b></td><td v-if="!t.cols.length" class="r">100%</td><td class="c"><contrib-tag :n="foot.n" /></td></tr>
        </tbody>
      </table>
      <div v-if="note && kind" class="tip-box orange small mt8">
        按具体数值展示的是标准取值表内的取值，表外的数值合在“其他取值”一项。某个取值样本不足时，与同组最小的可见取值合并为“其他（合并披露）”，或整组退回上一级并标<span class="roll-tag" style="margin:0 4px">已上卷</span>；披露门槛与按段查看相同，不因为看的是具体数值而放宽。
        <template v-if="kind === 'bxv'">具体规格只在已展开的“{{ hd.rowUp }}”格子之下提供；标<span class="closed-tag" style="margin:0 4px">{{ d.closedText }}</span>的行不往下展开。</template>层级固定为 <b>{{ pathText }}</b>，由平台统一判定。<template v-if="kind === 'sv'">不提供按{{ d.d2.name }}的行合计（品名 × {{ d.d2.name }}不在路径上）。</template><template v-else>各行的合并方式不同，不提供按{{ hd.col }}的列合计。</template>扩大数据池，或放宽{{ $geo.open ? '地区、' : '' }}时间范围，可以看到更多具体取值。
      </div>
      <div v-else-if="note && (t.anyRolled || t.prodRolled || t.hasOther || t.both)" class="tip-box orange small mt8">
        <template v-if="t.both">标<span class="closed-tag" style="margin:0 4px">{{ d.closedText }}</span>的行只显示合计。</template><template v-if="t.anyRolled || t.prodRolled">带<span class="roll-tag" style="margin:0 4px">已上卷</span>的{{ t.colwise ? '格子或行' : '行' }}：样本不足，已合并到上一级。</template><template v-else-if="t.hasOther">标“已合并”的格子样本不足，并入同一行的“其他（合并披露）”。</template>上卷顺序固定为 <b>{{ pathText }}</b>，由平台统一判定，{{ d.flat ? '不能自选方向' : '不能自选方向或自定分段边界' }}；同一查询范围在看板、查询、导出中的划分完全相同。<template v-if="t.colwise">各{{ d.d1.name }}先合并到{{ d.d1.segName }}、保留{{ d2Name }}，再去掉{{ d2Name }}；不提供“{{ d.d1.name }}（不分{{ d2Name }}）”，也不提供按{{ d2Name }}段的列合计。</template><template v-else-if="t.both">“{{ d.d1.name }}（不分{{ d2Name }}）”与“{{ d.side }}”是并存的两个层级，各自判定、各自披露；本表是两者共同的下一级，按整行展开或不展开，不做行内合并。</template><template v-else-if="t.cols.length">各行的合并方式不同，不提供按{{ d.d2.segName }}的列合计（品名 × {{ d.d2.segName }}不在路径上）。</template>扩大数据池，或放宽{{ $geo.open ? '地区、' : '' }}时间范围，{{ d.flat ? '可以看到更多单独列出的格子。' : '可以看到更细的层级。' }}
      </div>
      <div v-else-if="note" class="small muted mt8">本次查询范围内各行均满足披露条件，按“{{ t.levelName }}”完整展示。<template v-if="t.cols.length">不提供按{{ d.d2 ? d.d2.segName : d2Name }}的列合计。</template>鼠标悬停数值可看贡献企业数区间。</div>
    </div>`,
  };

  const StatCard = {
    props: { label: String, value: { default: null }, unit: String, d: { type: Number, default: 0 }, mom: { default: undefined }, yoy: { default: undefined }, momLabel: { type: String, default: '环比' }, tip: String, icon: String, note: String },
    methods: { pct },
    template: `<div class="stat">
      <div class="label">{{ label }}<el-tooltip v-if="tip" :content="tip" placement="top"><el-icon><QuestionFilled /></el-icon></el-tooltip></div>
      <div class="value num"><mask-cell v-if="value===null" lg /><template v-else>{{ $fmt(value, d) }}<span class="unit">{{ unit }}</span></template></div>
      <div class="foot">
        <span v-if="mom!==undefined">{{ momLabel }} <mask-cell v-if="mom===null" /><b v-else :class="mom>=0?'up':'down'">{{ pct(mom) }}</b></span>
        <span v-if="yoy!==undefined">同比 <mask-cell v-if="yoy===null" /><b v-else :class="yoy>=0?'up':'down'">{{ pct(yoy) }}</b></span>
        <span v-if="note">{{ note }}</span>
        <slot></slot>
      </div>
      <div v-if="icon" class="ico"><el-icon><component :is="icon" /></el-icon></div>
    </div>`,
  };
  const SampleNote = {
    props: { date: { type: String, default: '2026-11-23' }, pool: { type: [Number, String], default: 186 }, region: { type: String, default: '仓库所在地' }, demo: Boolean, price: Boolean },
    data() { return { G: GEO }; },
    template: `<div class="sample-note">
      <span><el-icon><Calendar /></el-icon>数据日期 <b>{{ date }}</b>（T+1，每日 8:00 前发布）</span>
      <span><el-icon><OfficeBuilding /></el-icon>数据池 <b>{{ pool }}</b> 家企业<template v-if="!demo">，名单见 <a href="pool.html">数据来源企业名单</a></template></span>
      <span>销量：销售出库 − 退货<template v-if="G.open">，按<b>{{ region }}</b></template><template v-else>，全国合计</template>；库存：日末账面实物库存；吨位取整到 1 吨</span>
      <span v-if="price">价格：仅统计已选择上传价格的企业，含税加权均价，修约到 10 元/吨</span>
      <span class="warn"><el-icon><Warning /></el-icon>{{ demo ? '演示用模拟数据，不代表任何真实企业或市场' : '样本聚合数据，不代表全市场' }}</span>
      <span><span class="mask-cell" style="min-width:30px;height:18px">—</span> 表示样本不足，不予披露</span>
    </div>`,
  };
  const VeChart = {
    props: { option: Object, height: { type: String, default: '300px' } },
    emits: ['chart-click'],
    template: `<div :style="{height: height, width: '100%'}"></div>`,
    mounted() {
      this._chart = echarts.init(this.$el);
      if (this.option) this._chart.setOption(this.option);
      this._chart.on('click', (p) => this.$emit('chart-click', p));
      this._rs = () => this._chart && this._chart.resize();
      window.addEventListener('resize', this._rs);
      if (window.ResizeObserver) { this._ro = new ResizeObserver(this._rs); this._ro.observe(this.$el); }
    },
    watch: { option(v) { if (this._chart && v) this._chart.setOption(v, true); } },
    beforeUnmount() {
      window.removeEventListener('resize', this._rs);
      if (this._ro) this._ro.disconnect();
      if (this._chart) this._chart.dispose();
    },
  };

  /* ------------------------------------------------------------------ 图表选项辅助 */
  const COLORS = ['#409eff', '#36cfc9', '#f7b500', '#ff7a45', '#9254de', '#73d13d', '#ff85c0', '#5c6bc0', '#8c9bb0'];
  const baseGrid = { left: 8, right: 16, top: 36, bottom: 8, containLabel: true };
  const axisStyle = { axisLine: { lineStyle: { color: '#d5dbe3' } }, axisLabel: { color: '#6b7787' }, splitLine: { lineStyle: { color: '#eef1f5' } } };
  const tipFmt = (unit) => (ps) => {
    ps = Array.isArray(ps) ? ps : [ps];
    let s = '<b>' + (ps[0].axisValueLabel || ps[0].name) + '</b>';
    ps.forEach((p) => {
      const v = Array.isArray(p.value) ? p.value[1] : p.value;
      const u = typeof unit === 'function' ? unit(p) : (unit || '');
      s += '<br>' + p.marker + p.seriesName + '：' + (v === null || v === undefined || v === '-' || Number.isNaN(v) ? '— <span style="color:#999">（' + MASK_TIP + '）</span>' : '<b>' + fmt(v, Math.abs(v) < 100 && v % 1 ? 1 : 0) + '</b> ' + u);
    });
    return s;
  };
  const chart = {
    COLORS, baseGrid, axisStyle, tipFmt,
    line({ x, series, unit, area, yName, y2, smooth = true, marks, legend = true, grid }) {
      /* 有标注线时（口径变更、历史数据回补）：标注文字单独占一行，放在坐标轴名称和绘图区之间，
         不与两端的坐标轴名称叠在一起（回补生效日每旬一次，最近几次总是落在图的右端） */
      const mk = !!(marks && marks.length), g = Object.assign({}, baseGrid, grid), gap = mk ? { nameGap: 31 } : {};
      if (mk) g.top += 16;
      return {
        color: COLORS, grid: g,
        tooltip: { trigger: 'axis', formatter: tipFmt((p) => (p.seriesIndex != null && series[p.seriesIndex] && series[p.seriesIndex].unit) || unit) },
        legend: legend ? { top: 0, right: 0, icon: 'roundRect', itemWidth: 12, itemHeight: 4, textStyle: { color: '#6b7787' } } : undefined,
        xAxis: Object.assign({ type: 'category', data: x, boundaryGap: series.some((s) => s.type === 'bar') }, axisStyle, { splitLine: { show: false } }),
        yAxis: [Object.assign({ type: 'value', name: yName, nameTextStyle: { color: '#8a94a3', align: 'left' }, scale: true }, axisStyle, gap)].concat(
          y2 ? [Object.assign({ type: 'value', name: y2, nameTextStyle: { color: '#8a94a3', align: 'right' }, scale: true }, axisStyle, { splitLine: { show: false } }, gap)] : []),
        series: series.map((s, i) => Object.assign({
          type: 'line', smooth, symbol: 'circle', symbolSize: 4, showSymbol: x.length <= 16, connectNulls: false, lineStyle: { width: 2 },
          areaStyle: area && i === 0 ? { opacity: 0.08 } : undefined,
          markLine: marks && i === 0 ? { symbol: 'none', silent: false, lineStyle: { color: '#9254de', type: 'dashed' }, label: { formatter: '{b}', color: '#7044c4', fontSize: 11 }, data: marks.map((m) => Object.assign({ xAxis: m.x, name: m.name }, m.label ? { label: m.label } : {})) } : undefined,
        }, s)),
      };
    },
    bar({ x, series, unit, horizontal, stack, legend = true, grid }) {
      const cat = Object.assign({ type: 'category', data: x }, axisStyle, { splitLine: { show: false } });
      const val = Object.assign({ type: 'value' }, axisStyle);
      return {
        color: COLORS, grid: Object.assign({}, baseGrid, grid),
        tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' }, formatter: tipFmt(unit) },
        legend: legend && series.length > 1 ? { top: 0, right: 0, icon: 'roundRect', itemWidth: 12, itemHeight: 8, textStyle: { color: '#6b7787' } } : undefined,
        xAxis: horizontal ? val : cat, yAxis: horizontal ? Object.assign(cat, { inverse: true }) : val,
        series: series.map((s) => Object.assign({ type: 'bar', barMaxWidth: 22, stack: stack ? 'a' : undefined, itemStyle: { borderRadius: stack ? 0 : (horizontal ? [0, 3, 3, 0] : [3, 3, 0, 0]) } }, s)),
      };
    },
    pie({ data, unit, name, center = ['38%', '52%'], radius = ['48%', '72%'] }) {
      return {
        color: COLORS,
        tooltip: { trigger: 'item', formatter: (p) => p.marker + p.name + '<br><b>' + fmt(p.value) + '</b> ' + (unit || '') + '（' + p.percent + '%）' },
        legend: { orient: 'vertical', right: 0, top: 'middle', icon: 'circle', itemWidth: 8, itemHeight: 8, textStyle: { color: '#4a5568' } },
        series: [{ name, type: 'pie', center, radius, avoidLabelOverlap: true, itemStyle: { borderColor: '#fff', borderWidth: 2 }, label: { show: false }, data }],
      };
    },
  };

  /* 可见范围说明（UP-115）：上游各页共用。列出资格大类，写明范围来自资格品类，给出申请增加资格品类的入口。
     品类有效池不足最小规模的资格大类单独标出（PV-119）；范围外的大类不列出、不占位。 */
  /* ------------------------------------------------------------------ 通用操作弹窗
     业务操作类按钮（重发、异议、退回、作废、新增等）统一用它：弹窗里填写，确认后由页面的 onOk 改列表和状态。数据不持久，刷新后恢复。
     用法：this.$op({ title, desc, info: [[k, v]], fields: [{ k, label, type, options, value, required, hint, placeholder, show(f) }], tip, okText, danger, onOk(f) })
     字段类型：text、textarea、select、radio、checks、date、number、file（原型里的“选择文件”只填入示例文件名，不读取本机文件） */
  const op = Vue.reactive({ show: false, cfg: null, f: {} });
  const openOp = (cfg) => {
    const f = {};
    (cfg.fields || []).forEach((x) => { f[x.k] = x.value !== undefined ? (Array.isArray(x.value) ? x.value.slice() : x.value) : x.type === 'checks' ? [] : ''; });
    op.cfg = cfg; op.f = f; op.show = true;
  };
  openOp.__f = () => op.f;
  const OpDialog = {
    data() { return { op }; },
    computed: {
      fields() { return ((this.op.cfg && this.op.cfg.fields) || []).filter((x) => !x.show || x.show(this.op.f)); },
      miss() { const m = this.fields.filter((x) => x.required && (Array.isArray(this.op.f[x.k]) ? !this.op.f[x.k].length : !String(this.op.f[x.k] === null || this.op.f[x.k] === undefined ? '' : this.op.f[x.k]).trim())); return m.length ? m.map((x) => x.label).join('、') : ''; },
    },
    methods: {
      ok() { const c = this.op.cfg, f = Object.assign({}, this.op.f); if (c.onOk && c.onOk(f) === false) return; this.op.show = false; },
      pickFile(x) { this.op.f[x.k] = x.sample || '示例文件.xlsx'; },
    },
    template: `
    <el-dialog v-model="op.show" :title="op.cfg ? op.cfg.title : ''" :width="(op.cfg && op.cfg.width) || '580px'" append-to-body class="op-dlg">
      <template v-if="op.cfg">
        <div v-if="op.cfg.desc" class="op-desc">{{ op.cfg.desc }}</div>
        <el-descriptions v-if="op.cfg.info" :column="1" border size="small" style="margin-bottom:14px">
          <el-descriptions-item v-for="r in op.cfg.info" :key="r[0]" :label="r[0]">{{ r[1] }}</el-descriptions-item>
        </el-descriptions>
        <el-form :label-width="op.cfg.labelWidth || '104px'">
          <el-form-item v-for="x in fields" :key="x.k" :label="x.label" :required="x.required">
            <el-input v-if="x.type === 'textarea'" v-model="op.f[x.k]" type="textarea" :rows="x.rows || 3" :placeholder="x.placeholder" />
            <el-select v-else-if="x.type === 'select'" v-model="op.f[x.k]" :multiple="x.multiple" :placeholder="x.placeholder || '请选择'" style="width:100%"><el-option v-for="o in x.options" :key="o.value || o" :label="o.label || o" :value="o.value || o" /></el-select>
            <el-radio-group v-else-if="x.type === 'radio'" v-model="op.f[x.k]"><el-radio v-for="o in x.options" :key="o.value || o" :value="o.value || o">{{ o.label || o }}</el-radio></el-radio-group>
            <el-checkbox-group v-else-if="x.type === 'checks'" v-model="op.f[x.k]"><el-checkbox v-for="o in x.options" :key="o" :value="o">{{ o }}</el-checkbox></el-checkbox-group>
            <el-date-picker v-else-if="x.type === 'date'" v-model="op.f[x.k]" type="date" value-format="YYYY-MM-DD" :placeholder="x.placeholder || '选择日期'" style="width:180px" />
            <el-input-number v-else-if="x.type === 'number'" v-model="op.f[x.k]" :min="x.min" :max="x.max" controls-position="right" style="width:160px" />
            <div v-else-if="x.type === 'file'" class="op-file">
              <el-button size="small" @click="pickFile(x)"><el-icon><Upload /></el-icon>{{ op.f[x.k] ? '重新选择' : '选择文件' }}</el-button>
              <span v-if="op.f[x.k]" class="nm"><el-icon><Document /></el-icon>{{ op.f[x.k] }}<a href="javascript:;" @click="op.f[x.k] = ''">移除</a></span>
              <span v-else class="small muted">尚未选择</span>
              <div class="small muted" style="width:100%">静态原型不读取本机文件：点“选择文件”会填入一个示例文件，后面的结果按这个示例文件演示。</div>
            </div>
            <el-input v-else v-model="op.f[x.k]" :placeholder="x.placeholder" />
            <div v-if="x.hint" class="small muted" style="line-height:1.6;width:100%">{{ x.hint }}</div>
          </el-form-item>
        </el-form>
        <div v-if="op.cfg.tip" class="tip-box small" :class="op.cfg.tipType || 'blue'">{{ op.cfg.tip }}</div>
      </template>
      <template #footer>
        <span v-if="miss" class="small" style="color:#b26a00;margin-right:12px">请填写：{{ miss }}</span>
        <el-button @click="op.show = false">取消</el-button>
        <el-button :type="op.cfg && op.cfg.danger ? 'danger' : 'primary'" :disabled="!!miss" @click="ok">{{ (op.cfg && op.cfg.okText) || '确认' }}</el-button>
      </template>
    </el-dialog>`,
  };

  const ScopeNote = {
    props: { what: { type: String, default: '本页' }, plain: Boolean },
    data() { return { s: scope, NS_CAT }; },
    computed: { mfr() { return mfrNow(); }, nMin() { return PV.nMin; } },
    template: `
    <div class="scope-note" :class="{card: !plain}">
      <span class="sn-h"><el-icon><View /></el-icon>可见范围</span>
      <span class="sn-cats">
        <template v-for="c in s.eff" :key="c.name">
          <el-tooltip v-if="!c.ok" placement="top" :content="'资格大类“' + c.name + '”的品类有效池（数据池里申报经营该大类的企业）只有 ' + c.n + ' 家，少于最小规模 ' + c.min + ' 家，还差 ' + c.short + ' 家。这个大类暂不提供任何聚合数据，也不计入合计；到名录里再选入申报经营该大类的企业即可。'">
            <span class="unit-pill off">{{ c.name }}<i>有效池差 {{ c.short }} 家</i></span>
          </el-tooltip>
          <span v-else class="unit-pill" :class="{ns: c.ns}">{{ c.name }}</span>
        </template>
      </span>
      <span class="sn-t">{{ what }}只显示贵厂资格品类所在的大类；其他大类不在可见范围内，不出现在筛选项、表头、图例和合计里。范围来自厂家资格登记，不能在页面上扩大。<template v-if="s.shortCats.length">标“有效池差 N 家”的大类暂不提供数据。</template></span>
      <a class="sn-a" href="qualification.html">申请增加资格品类 ›</a>
    </div>`,
  };

  /* 分省、分市、销售大区的数暂不提供（需求文档 V0.24 的 21.24 第三部分、V0.25 的 21.25，PRD 09 第 6.4 节第 28 条；V0.26 的 21.26 没有改这条临时限制）。
     品名这一级分地区的数能和全国的数、各地区的合计联立，现有规则挡不住（开发试算证实，没有真实的数发出去过）。
     整张表联立检查做完并通过反推测试以前，“品名 × 省、市、销售大区”和品名以下一样不出数，“省 × 大类”这类两个方向都有合计的表也不打开。
     V0.25（业务方 2026-12-03 14:50、14:58 UTC）：补法已定为整张表联立检查（从严口径），还没有实现；实现并通过反推测试、结果报业务方确认后才放开，
     放开后分地区的品名查询只能选整周期；“省 × 大类”这类表用同一种补法。现在的限制仍是临时的，一条都没有放开，画法不变。
     全国的“品名 × 时间”“大类 × 时间”同样受影响，现在不拦，登记为上线门槛，用哪一种补法没有定（N-105（3），OQ-454）。
     GEO.open 是原型内部的开关，页面上不露出：false 时上游各页分地区的出数全部收起，换成 geo-hold 的说明；
     true 是 V0.21 的“分地区只出到品名”的画法，只为以后恢复时参考，放开时要按那时定下来的补法重画，不能直接改回 true 当成定稿。
     “只按省、不分品类的合计”业务方没有单独说到，原型按最保守也不提供（厂家只有一个资格大类时，它就是“省 × 大类”），仍待确认（N-103（3），OQ-448）。 */
  const GEO = {
    open: false,
    short: '分省、分市、销售大区的数暂不提供',
    scope: '看板、多维查询、导出、定时发送、拉取接口都一样；全国的数照常提供',
    why: '把品名这一级分地区的数和全国的数、各地区的合计放在一起加减，能算出样本不足、本该不显示的数，现有的屏蔽规则挡不住',
    rule: '“品名 × 省、市、销售大区”和品名以下一样不出数；“省 × 大类”这类两个方向都有合计的表和“品名 × 省、市”用同一种补法，补法落地并通过反推测试以前不打开',
    fix: '现在的限制是临时的。补法已定为整张表联立检查（从严口径：假定厂家知道哪些格子本来就没有数据），还没有实现；实现并通过反推测试、结果报业务方确认后才放开；放开后分地区的品名查询只能选整周期',
    brief: '临时限制；补法已定为整张表联立检查，还没有实现，实现并通过反推测试、结果报业务方确认后才放开',
    nat: '全国的“品名 × 时间”“大类 × 时间”同样受影响，现在不拦，登记为上线门槛（上游出数功能上线前必须有补法并通过反推测试），用哪一种补法还没有定',
    /* 销售大区恢复提供以后的规则（需求文档 V0.26 的 21.26，业务方 2026-12-03 15:55 UTC；UP-26、UP-51、PV-23）。只写照答复的五件事；
       21.26 里标“推论”的和 N-106“暂取”的不写在这里（见地区与仓库页的待确认框）。现在销售大区不出数，只写在说明里 */
    zone: '销售大区恢复提供以后（需求 21.26，业务方 2026-12-03 15:55 UTC）：只出到品名；大区的每个成员省、市在同一个品名、同一个周期上都单独显示时，大区这一格才出数，成员本来没有数据的不妨碍，通不过的格不出数；大区不显示贡献企业数区间，也不出价格；保存大区的划分不按数据拦；改划分以后历史周期也按新划分重算，以前查过的结果会变，已经导出的文件不变',
    tbd: '只按省、市、销售大区、不分品类的合计出不出，业务方没有单独说到，这里按最保守也不提供；补法落地以后是否一并放开待确认',
  };
  /* what：这一块原来放的内容（如“地区分布、省级排行”）；brief：同一页里已经有一处完整说明时，其余各处只写结论 */
  const GeoHold = {
    props: { what: { type: String, default: '' }, brief: Boolean, to: { type: String, default: '' } },
    data() { return { G: GEO }; },
    template: `
    <div class="geo-hold" :class="{brief}">
      <div class="gh-title"><el-icon><WarningFilled /></el-icon><span>{{ what ? what + '：' : '' }}{{ G.short }}</span><el-tag size="small" type="warning" effect="plain">临时限制</el-tag></div>
      <div class="gh-text">{{ G.scope }}。<slot></slot></div>
      <template v-if="!brief">
        <div class="gh-text">原因：{{ G.why }}。{{ G.rule }}。披露门槛没有变。</div>
        <div class="gh-text">{{ G.fix }}（业务方 2026-12-03 14:50、14:58 UTC 确认，需求 21.25）。</div>
        <div class="gh-tbd"><el-tag size="small" type="warning">待确认</el-tag>（1）{{ G.tbd }}（需求 N-103（3），OQ-448）。（2）{{ G.nat }}（需求 N-105（3），OQ-454）。</div>
      </template>
      <div v-else class="gh-tbd">{{ G.brief }}。{{ to }}</div>
    </div>`,
  };

  /* 动态加载省级地图（file:// 下可用，不依赖网络请求） */
  const loadGeo = (file) => new Promise((resolve, reject) => {
    const G = (window.__GEO__ = window.__GEO__ || {});
    if (G[file]) return resolve(G[file]);
    const s = document.createElement('script');
    s.src = '../assets/lib/geo/province/' + file + '.js';
    s.onload = () => resolve(G[file]);
    s.onerror = reject;
    document.head.appendChild(s);
  });

  /* ------------------------------------------------------------------ 启动 */
  const mount = (opts) => {
    const app = createApp(Object.assign({ template: '#page' }, opts));
    app.use(ElementPlus, { locale: window.ElementPlusLocaleZhCn });
    Object.keys(ElementPlusIconsVue).forEach((k) => app.component(k, ElementPlusIconsVue[k]));
    app.component('app-layout', AppLayout);
    app.component('mask-cell', MaskCell);
    app.component('v-num', VNum);
    app.component('contrib-tag', ContribTag);
    app.component('cover-tag', CoverTag);
    app.component('stat-card', StatCard);
    app.component('dim-table', DimTable);
    app.component('sample-note', SampleNote);
    app.component('ve-chart', VeChart);
    app.component('scope-note', ScopeNote);
    app.component('op-dialog', OpDialog);
    app.component('geo-hold', GeoHold);
    const g = app.config.globalProperties;
    g.$fmt = fmt; g.$pct = pct; g.$band = band; g.$PV = PV; g.$coverBand = coverBand;
    g.$demo = (msg) => ElementPlus.ElMessage({ message: msg || '原型演示：操作已模拟完成', type: 'success' });
    g.$go = (u) => { window.location.href = withState(u); };
    g.$state = state; g.$setState = setState;
    Object.defineProperty(g, '$mfr', { get: mfrNow, enumerable: true });
    Object.defineProperty(g, '$ent', { get: entNow, enumerable: true });
    g.$nsEnt = NS_ENT;
    g.$scope = scope;
    g.$geo = GEO;
    g.$op = openOp;
    g.$info = (msg) => ElementPlus.ElMessage({ message: msg, type: 'info' });
    /* 导出、下载、预览、复制、刷新一类按钮：静态原型不生成文件、不连后端。提示里写明这一点，避免被当成功能故障。
       act：按钮要做的事；detail：正式系统里会发生什么（可省） */
    g.$file = (act, detail) => ElementPlus.ElMessage({ message: '这是静态原型，不提供真实文件和后端服务，“' + act + '”在这里不会真的执行。' + (detail ? '正式系统中：' + detail : ''), type: 'info', duration: 4500, showClose: true });
    if (window.__GEO__ && window.__GEO__.china && window.echarts) echarts.registerMap('china', window.__GEO__.china);
    const vm = app.mount('#app');
    window.__APP__ = vm;
    return vm;
  };

  window.STP = { fmt, pct, rng, hash, pad, dateStr, addDays, dayList, PV, band, coverBand, MASK_TIP, disclose, PORTALS, chart, loadGeo, mount, state, setState, withState, MFRS, mfrNow, NS_CAT, SCOPE_OPT, scope, setScope, ENTS, entNow, NS_ENT, GEO };
})();
