/* 上游企业名录的模拟数据：企业名录选购（directory.html）与数据来源企业名单（pool.html）共用，
 * 保证两页看到的是同一批企业、同一个数据池。所有企业名称均为虚构。 */
(function () {
  const PLATE = ['热轧板卷', '中厚板', '冷轧及涂镀'];
  /* BUILD_PACKS 只用于生成示例名录（保持各页的示例企业不变）；页面上展示的组合包见下面的 PACKS */
  const BUILD_PACKS = [
    { k: 'east', name: '华东建材样本包', n: 86, desc: '华东七省市 · 主营建筑钢材', test: (e) => e.region === '华东' && e.cat === '建筑钢材', set: { region: ['华东'], cats: ['建筑钢材'] } },
    { k: 'south', name: '华南板材样本包', n: 42, desc: '华南 · 主营热轧板卷、中厚板、冷轧及涂镀', test: (e) => e.region === '华南' && PLATE.indexOf(e.cat) >= 0, set: { region: ['华南'], cats: PLATE } },
    { k: 'special', name: '全国优特钢样本包', n: 38, desc: '全国 · 主营优特钢', test: (e) => e.cat === '优特钢', set: { region: [], cats: ['优特钢'] } },
  ];
  /* 池可用性提示用到的“省 × 大类”缺口（预估示例） */
  const GAPS = [
    { prov: '湖南', cat: '建筑钢材', abbr: '建材', need: 3 },
    { prov: '四川', cat: '热轧板卷', abbr: '热卷', need: 2 },
    { prov: '辽宁', cat: '建筑钢材', abbr: '建材', need: 2 },
  ];
  const BUILD_GAPS = GAPS.slice();
  const inPoolAt = (i) => (i * 163) % 420 < 186;

  /* 名录数据：以 M.enterprises(420, 11) 为基础。为了让预置组合包的家数与卡片一致、提示可被满足，
   * 用另一组种子生成的企业替换少量条目（总数保持 420），再用确定性规则标出 186 家“已在池”。 */
  const LIST = (function build() {
    const list = M.enterprises(420, 11), extra = M.enterprises(1600, 12);
    const names = {}; list.forEach((e) => { names[e.name] = 1; });
    const PACKS = BUILD_PACKS;
    const inPack = (e) => PACKS.some((q) => q.test(e));
    const isGap = (e) => GAPS.some((g) => g.prov === e.prov && g.cat === e.cat);
    const take = (fn) => { const r = extra.find((x) => !names[x.name] && fn(x)); if (r) names[r.name] = 1; return r; };
    PACKS.forEach((p) => {
      let have = list.filter(p.test).length;
      for (let i = list.length - 1; i >= 0 && have !== p.n; i--) {
        const e = list[i];
        if (have > p.n) { if (!p.test(e)) continue; const r = take((x) => !inPack(x) && !isGap(x)); list[i] = r; have--; }
        else { if (inPack(e) || isGap(e)) continue; const r = take((x) => p.test(x) && !PACKS.some((q) => q !== p && q.test(x))); if (!r) break; list[i] = r; have++; }
      }
    });
    GAPS.forEach((g) => {
      const test = (e) => e.prov === g.prov && e.cat === g.cat;
      let have = list.filter((e, i) => test(e) && !inPoolAt(i)).length;
      for (let i = list.length - 1; i >= 0 && have < g.need + 1; i--) {
        if (inPoolAt(i) || inPack(list[i]) || isGap(list[i])) continue;
        const r = take(test); if (!r) break; list[i] = r; have++;
      }
    });
    /* 在池企业的固定设定（与数据来源企业名单、下游端示例企业一致）：
     * 第 183 家为下游示例企业苏州恒运；连续断传而冻结的 2 家活跃等级为“停更”，其余在池企业不为“停更”。 */
    const pool = list.filter((e, i) => inPoolAt(i));
    Object.assign(pool[182], { name: '苏州恒运钢铁贸易有限公司', main: '建筑钢材', cats: ['建筑钢材', '热轧板卷', '配套辅材'], scaleNs: '500 万元以下', mode: '实名', quality: 'A', scale: '50–100 万吨', cover: '部分上传：仅主营大类', months: 14, grain: '单据行级', brands: ['东岳钢铁', '金江钢铁'], priceOn: false, related: false });
    pool.forEach((e, i) => { e.activity = i === 23 || i === 97 ? '停更' : e.activity === '停更' ? '一般' : e.activity; e.frozen = i === 23 || i === 97 || i === 151; });
    const anon = {};
    list.forEach((e, i) => {
      e.id = 'E' + (200001 + i); e.inPool = inPoolAt(i);
      while (anon[e.anon]) e.anon = e.anon.slice(0, -4) + String(1000 + (M.hash(e.anon) % 8999)).slice(-4);
      anon[e.anon] = 1; e.display = e.mode === '实名' ? e.name : e.anon;
    });
    return list;
  })();
  /* ---------------- V0.11：经营大类、名录范围与品类有效池（AUTH-13、UP-116、PV-119）
     cats 是企业在画像里申报的经营大类（M.enterprises 生成，企业自主申报，不来自上传数据），own 是其中与本厂资格大类重合的部分。
     名录只列 own 不为空的企业（UP-116，推断，N-79；开关 STP.SCOPE_OPT.dirByDecl）；页面上只显示重合的部分。
     这份示例名录设定为东岳钢铁的名录范围：每家企业至少申报了东岳的一个资格大类。示例厂家切到“非钢材厂家”时，
     数据池里的企业、名额和订单仍沿用这一份，并设定名单里的企业都申报经营配套辅材（只有一个资格大类的厂家，品类有效池就是整个数据池，PV-119）。 */
  /* 运营后台的数据池管理页也用这份名单：那里固定按东岳钢铁的范围，不跟随“示例厂家”的切换，也不收窄后台的品类 */
  const ADMIN = /\/admin\//.test(location.pathname);
  const NS = STP.NS_CAT, MFR = ADMIN ? STP.MFRS.steel : STP.mfrNow(), QUALS = MFR.quals;
  if (MFR.k === 'ns') LIST.forEach((e) => { if (e.cats.indexOf(NS) < 0) { e.cats = e.cats.concat([NS]); e.scaleNs = M.SCALE_NS[Math.min(3, M.hash(e.name + 'sn') % 5)]; } });
  LIST.forEach((e) => { e.own = QUALS.filter((c) => e.cats.indexOf(c) >= 0); e.ns = e.cats.indexOf(NS) >= 0; e.ownMain = e.own.indexOf(e.main) >= 0; });
  if (STP.SCOPE_OPT.dirByDecl) for (let i = LIST.length - 1; i >= 0; i--) if (!LIST[i].own.length) LIST.splice(i, 1);
  /* 品类有效池：在池（不含冻结）企业里申报经营该资格大类的家数；少于最小规模的大类暂不提供数据（PV-119，推断，N-79） */
  const effOf = (list) => QUALS.map((name) => {
    const n = list.filter((e) => e.cats.indexOf(name) >= 0).length, short = Math.max(0, STP.PV.nMin - n);
    return { name, n, min: STP.PV.nMin, short, ok: !STP.SCOPE_OPT.poolByCat || short === 0, ns: name === NS, src: MFR.src[name] || MFR.org };
  });
  if (!ADMIN) STP.setScope(effOf(LIST.filter((e) => e.inPool && !e.frozen)));
  /* 页面上展示的预置组合包：只含本厂资格大类范围内的（UP-115）。不锈钢样本包可以补足东岳“不锈钢”的品类有效池 */
  const PACKS = [
    { k: 'east', name: '华东建材样本包', desc: '华东七省市 · 主营建筑钢材', cats: ['建筑钢材'], test: BUILD_PACKS[0].test },
    { k: 'south', name: '华南板材样本包', desc: '华南 · 经营热轧板卷或中厚板', cats: ['热轧板卷', '中厚板'], test: BUILD_PACKS[1].test },
    { k: 'stainless', name: '全国不锈钢样本包', desc: '全国 · 主营不锈钢', cats: ['不锈钢'], test: (e) => e.cat === '不锈钢' },
  ].filter((p) => p.cats.every((c) => QUALS.indexOf(c) >= 0));
  PACKS.forEach((p) => { p.n = LIST.filter(p.test).length; p.inPool = LIST.filter((e) => p.test(e) && e.inPool).length; });
  for (let i = GAPS.length - 1; i >= 0; i--) if (QUALS.indexOf(GAPS[i].cat) < 0) GAPS.splice(i, 1);
  /* 数据池调整已提交、将于 2026-12-01 生效的入池企业（替换 5 家、新增 1 家）：名录中不可重复选购 */
  const inPack = (e) => BUILD_PACKS.some((q) => q.test(e));
  const isGap = (e) => BUILD_GAPS.some((g) => g.prov === e.prov && g.cat === e.cat);
  const PENDING_ADJ = LIST.filter((e) => !e.inPool && e.activity === '活跃' && !inPack(e) && !isGap(e)).filter((e, i) => i % 9 === 4).slice(0, 6);
  PENDING_ADJ.forEach((e) => { e.pendIn = true; });
  /* 2026-11-20 的企业名录选购共选 43 家（对应加购订单 DO-20261120-0052）：
   * 13 家使用名额包内的未分配名额，不产生费用，已列为待生效；其余 30 家为加购（实名 22 家、匿名 8 家），订单待核销。
   * 至此东岳 200 个名额 = 在池 186 + 待生效 14（上面的新增 1 家 + 这 13 家）+ 未分配 0。 */
  const REST = LIST.filter((e) => !e.inPool && !e.pendIn && e.activity !== '停更' && !inPack(e) && !isGap(e));
  const PENDING_FREE = REST.filter((e, i) => i % 8 === 2).slice(0, 13);
  PENDING_FREE.forEach((e) => { e.pendIn = true; });
  const REST2 = REST.filter((e) => !e.pendIn);
  const PENDING_ORDER = REST2.filter((e) => e.mode === '实名').filter((e, i) => i % 2 === 0).slice(0, 22).concat(REST2.filter((e) => e.mode === '匿名').filter((e, i) => i % 4 === 1).slice(0, 8));
  PENDING_ORDER.forEach((e) => { e.pendOrder = true; });
  /* PENDING_IN：全部待生效入池企业，前 6 家为数据池调整（替换 5 家、新增 1 家），后 13 家为名录选购时用未分配名额分配的 */
  const PENDING_IN = PENDING_ADJ.concat(PENDING_FREE);
  window.UpDir = { PLATE, PACKS, GAPS, LIST, PENDING_IN, PENDING_FREE, PENDING_ORDER, effOf };
})();
