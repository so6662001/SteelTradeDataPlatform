/* 上游聚合看板组件：正式看板（dashboard.html）与模拟数据演示看板（demo.html）共用。 */
(function () {
  const { fmt, band, disclose, chart, hash, PV, NS_CAT } = STP;
  const nOf = (share, total) => Math.min(total, Math.round(total * Math.pow(share, 0.55) * 1.1));

  window.UpBoard = {
    props: { demo: Boolean },
    data() {
      const s = this.demo ? 0.58 : 1;
      /* 指标卡的环比、同比由每日序列算出，与下方趋势图、多维查询一致 */
      const K = M.kpiOf(this.demo ? { sales: 50120, stock: 742600, avg7: 47380 } : M.KPI, this.demo ? 'demo' : 'real');
      return {
        NS_CAT, K, scale: s, poolTotal: this.demo ? 120 : M.POOL.total,
        brandName: this.demo ? '示例品牌' : M.BRAND.name,
        colors: chart.COLORS, metric: 'sales', mapLevel: 'china', mapProv: null, mapReady: 0,
        catPath: [], grain: '日', showYoy: true, regionMode: '仓库所在地', dimLevel: '', dimPick: '', dimMetric: 'sales', bandVer: M.BAND_VER, valVer: M.VAL_VER,
        metricOpts: [{ k: 'sales', t: '销量' }, { k: 'stock', t: '库存' }, { k: 'days', t: '可销天数' }],
        /* V0.11（UP-115）：正式看板只显示资格大类所在的一组，不能切换；演示看板不区分资格品类，可以切换。
           steel 钢材（吨）、ns 非钢材（数量）、both 两组并列；两组始终分开，不相加 */
        grp: this.demo ? STP.mfrNow().grp : STP.scope.grp, nsProd: M.nonSteel.length ? M.nonSteel[0].products[0].name : '', nsMetric: 'sales',
      };
    },
    computed: {
      mfr() { return STP.mfrNow(); },
      /* 本厂品牌按大类识别（MD-31）：本厂在某一组没有登记品牌时，该组的本厂品牌视图不适用。演示看板不区分 */
      ownSteel() { return this.demo || this.mfr.steel; },
      ownNs() { return this.demo || this.mfr.ns; },
      nsBrand() { return this.demo ? '示例品牌' : this.mfr.brand; },
      nsCur() { return this.nsRows.find((r) => r.name === this.nsProd); },
      nsCatName() { return M.nonSteel.map((c) => c.name).join('、'); },
      /* 口径说明（PV-119）：合计只含资格大类里已满足最小规模的大类 */
      steelCats() { return M.categories.map((c) => c.name); },
      shortCats() { return this.demo ? [] : STP.scope.shortCats; },
      /* 非钢材分省：地区最细到省；贡献企业数不足的省合并披露。各省企业数由该品名的池内企业数按省份权重估出（示例） */
      nsProvRaw() {
        const r = this.nsCur, pw = M.provinces.map((p) => p.share), sa = M.split(r.sales, pw), st = M.split(r.stock, pw.map((w, i) => w * (0.82 + (hash(r.name + M.provinces[i].name) % 36) / 100))), av = M.split(r.avg7, pw);
        return M.provinces.map((p, i) => ({ name: p.name, i, n: Math.round(r.n * p.share * 2.6), sales: sa[i], stock: st[i], avg: av[i] })).filter((x) => x.n > 0);
      },
      nsProvRows() {
        const d = disclose(this.nsProvRaw, ['sales', 'stock', 'avg'], this.nsMetric);
        d.rows.forEach((x) => { x.days = x.avg ? +(x.stock / x.avg).toFixed(1) : null; });
        return d.rows;
      },
      /* 非钢材的本厂品牌：份额只在同一品名、同一数量单位内计算；没有品牌的货物计入“其他品牌”（MD-31） */
      nsBrandRows() {
        return this.nsProvRows.filter((x) => !x.merged).map((x) => {
          const sh = 0.16 + (hash(this.nsProd + x.name + 'nb') % 26) / 100, n = Math.round(x.n * (0.45 + sh)), ok = n >= PV.k;
          const sales = Math.round(x.sales * sh), stock = Math.round(x.stock * sh * (0.8 + (hash(x.name + 'ns') % 30) / 100));
          return { name: x.name, ok, sales: ok ? sales : null, share: ok ? +(sales / x.sales * 100).toFixed(1) : null, stock: ok ? stock : null, days: ok ? +(stock / (x.avg * sh)).toFixed(1) : null };
        });
      },
      metricName() { return { sales: '昨日销量', stock: '日末库存', days: '库存可销天数' }[this.metric]; },
      metricUnit() { return this.metric === 'days' ? '天' : '吨'; },
      seed() { return this.demo ? 'demo' : 'real'; },
      backfillDates() { return M.BACKFILL.history.join('、'); },
      /* 库存始终按仓库所在地拆分；销量按所选地区口径拆分（流向地只含已填报流向地的部分） */
      tree() { return M.stockTree(this.K.stock, this.seed); },
      sTree() { return M.salesTree(this.K.sales, this.regionMode); },
      sTreeAll() { return M.salesTree(this.K.sales); },
      /* 省级原始行（引擎内部口径，页面只展示披露结果） */
      provRaw() {
        const K = this.K;
        const pw = M.provShares(this.regionMode), sa = this.sTree.provs, st = this.tree.provs;
        /* avgWh：按仓库所在地的近 7 日日均销量，只用于计算可销天数（库存与可销天数始终按仓库所在地） */
        return M.provinces.map((p, i) => ({ name: p.name, file: p.file, muni: p.muni, n: Math.max(1, Math.round(p.ent * (this.demo ? 0.65 : 1))), sales: sa[i], avg: K.avg7 * pw[i], avgWh: K.avg7 * p.share, stock: st[i], cities: p.cities }));
      },
      cityRaw() {
        if (!this.mapProv) return [];
        const p = this.provRaw.find((r) => r.name === this.mapProv);
        const pv = M.provinces.find((x) => x.name === p.name), st = this.tree.cities(pv), sa = this.sTree.cities(pv);
        return p.cities.map((c, i) => ({ name: c[0], n: Math.max(1, Math.round(c[2] * (this.demo ? 0.7 : 1))), sales: sa[i], avg: p.avg * c[1], avgWh: p.avgWh * c[1], stock: st[i] }));
      },
      regionRows() {
        const raw = this.mapLevel === 'china' ? this.provRaw : this.cityRaw;
        const d = disclose(raw, ['sales', 'stock', 'avg', 'avgWh'], this.metric === 'stock' ? 'stock' : 'sales');
        d.rows.forEach((r) => { r.days = r.avgWh ? +(r.stock / r.avgWh).toFixed(1) : null; });
        if (this.metric === 'days') d.rows.sort((a, b) => (a.merged ? 1 : b.merged ? -1 : b.days - a.days));
        const total = d.rows.reduce((a, r) => a + r.sales, 0);
        d.rows.forEach((r) => { r.share = +(r.sales / total * 100).toFixed(1); });
        return d.rows;
      },
      regionTotal() {
        const rs = this.regionRows;
        const sales = rs.reduce((a, r) => a + r.sales, 0), stock = rs.reduce((a, r) => a + r.stock, 0), avg = rs.reduce((a, r) => a + r.avgWh, 0);
        return { sales, stock, days: +(stock / avg).toFixed(1) };
      },
      mapOption() {
        void this.mapReady;
        const m = this.metric;
        const vis = {}; this.regionRows.filter((r) => !r.merged).forEach((r) => { vis[r.name] = r; });
        const merged = this.regionRows.find((r) => r.merged);
        const names = this.mapLevel === 'china' ? M.allProvinceNames : ((window.__GEO__[this.mapFile] || { features: [] }).features.map((f) => f.properties.name));
        const data = names.map((nm) => {
          const r = vis[nm];
          if (r) return { name: nm, value: r[m], n: r.n };
          return { name: nm, value: null, inMerged: merged && merged.members.indexOf(nm) >= 0, itemStyle: { areaColor: '#e9ecf1', decal: { symbol: 'rect', dashArrayX: [1, 0], dashArrayY: [3, 5], rotation: -0.78, color: 'rgba(120,132,150,0.35)' } }, emphasis: { itemStyle: { areaColor: '#dfe3ea' } } };
        });
        const vals = data.filter((d) => d.value != null).map((d) => d.value);
        const unit = this.metricUnit, mname = this.metricName;
        return {
          aria: { enabled: false },
          tooltip: {
            trigger: 'item',
            formatter: (p) => {
              const d = p.data || {};
              if (d.value == null || Number.isNaN(d.value)) return '<b>' + p.name + '</b><br>— 样本不足，不予披露' + (d.inMerged ? '<br><span style="color:#999">已并入“其他（合并披露）”</span>' : '');
              return '<b>' + p.name + '</b><br>' + mname + '：<b>' + fmt(d.value, m === 'days' ? 1 : 0) + '</b> ' + unit + '<br>贡献企业数：' + band(d.n) + ' 家';
            },
          },
          visualMap: { type: 'continuous', show: vals.length > 0, min: vals.length ? Math.min.apply(null, vals) * 0.8 : 0, max: vals.length ? Math.max.apply(null, vals) : 1, left: 8, bottom: 8, itemWidth: 10, itemHeight: 90, text: ['高', '低'], textStyle: { color: '#6b7787', fontSize: 11 }, inRange: { color: m === 'days' ? ['#fff3e0', '#ffb74d', '#e65100'] : ['#e3f0ff', '#7db8ff', '#1f6fd6'] }, calculable: false },
          series: [{
            type: 'map', map: this.mapLevel === 'china' ? 'china' : this.mapFile, roam: false, zoom: this.mapLevel === 'china' ? 1.2 : 1, top: this.mapLevel === 'china' ? 46 : 20, bottom: this.mapLevel === 'china' ? 0 : 20, selectedMode: false,
            label: { show: this.mapLevel !== 'china', fontSize: 10, color: '#4a5568' },
            itemStyle: { borderColor: '#fff', borderWidth: 0.8, areaColor: '#e9ecf1' },
            emphasis: { label: { show: true, color: '#1f2d3d' }, itemStyle: { areaColor: '#ffd666' } },
            data,
          }],
        };
      },
      mapFile() { const p = M.provinces.find((x) => x.name === this.mapProv); return p ? p.file : null; },
      /* 品类结构 */
      catCur() { return this.catPath.length ? M.categories.find((x) => x.name === this.catPath[0]) : null; },
      /* 第三层随该品类的标准化深度开放：L4 及以上到规格段，L3 到材质，L2 不再下钻 */
      catThird() { const c = this.catCur; return !c ? null : c.depth >= 'L4' ? '规格段' : c.depth === 'L3' ? '材质' : null; },
      /* 具体规格、规格 × 壁厚要先选定一个段（板材选宽度段，管材选规格段） */
      dimPickOpts() { const c = this.catDim; if (!c) return []; const d = c.d, l = d.levels.find((x) => x.k === (this.dimLevel || d.defLevel)); if (!l || !l.pick) return []; return l.pick === 'd1' ? d.d1.bands.slice() : d.d2.bands.filter((b, i) => d.d2.vals && d.d2.vals[i]); },
      dimPickName() { const d = this.catDim.d, l = d.levels.find((x) => x.k === (this.dimLevel || d.defLevel)); return l.pick === 'd1' ? d.d1.segName : d.d2.segName; },
      catLevelName() { return this.catPath.length < 2 ? ['大类', '品名'][this.catPath.length] : this.catDim ? this.catDim.d.levels.find((l) => l.k === (this.dimLevel || this.catDim.d.defLevel)).t : this.catThird; },
      /* 品名以下：标准化深度到 L4 的大类按统计维度模板展示，披露与上卷结果与多维查询同源。
         V0.7：默认层级与多维查询的规格段层级一致，管材为规格段 × 壁厚段，板材为厚度段 × 宽度段（UP-105）。
         V0.9：已开放取值的品名默认落在实际取值层级（管材为规格段 × 壁厚，板材为具体厚度）；型材的规格段层级带出公斤段或负差段；板材、型材的并存层级与多维查询同一口径 */
      /* 整周期（PV-133、UP-126，已确认 N-86）：看板是日粒度，下钻到品名以下的表不给“昨日”的数，改用上一个已经结束的整周期。
         整周期取哪一级按大类配置（M.periodLevel；业务方 2026-12-01 确认所有大类都按旬）。fs、ft：整周期销量、期末库存相对“昨日”数的换算（示例数据） */
      wpOf() {
        return (name) => {
          if (!M.DIM_OPT.wholePeriod.on || !name) return null;
          const lv = M.periodLevel(name), rg = M.lastWhole(lv, 1), days = Math.round((new Date(rg[1]) - new Date(rg[0])) / 864e5) + 1;
          return { level: lv, range: rg, text: M.rangeText(rg, lv), days, fs: M.salesBetween(this.K, this.seed, rg[0], rg[1]) / Math.max(1, this.K.sales), ft: M.stockOn(this.K, this.seed, rg[1]) / Math.max(1, this.K.stock) };
        };
      },
      wp() { return this.catPath.length === 2 ? this.wpOf(this.catPath[1]) : null; },
      nsWp() {
        const w = this.wpOf(this.nsProd); if (!w || !this.nsCur) return null;
        return Object.assign(w, { sales: Math.round(M.nsBetween(this.nsProd, w.range[0], w.range[1]) * this.scale) });
      },
      catDim() {
        if (this.catPath.length !== 2 || this.catThird !== '规格段') return null;
        const c = this.catCur, p = c.products.find((x) => x.name === this.catPath[1]), k = c.products.indexOf(p), w = this.wp;
        return { d: M.dimsOf(p.name), name: p.name, sales: Math.round(this.sTreeAll.prods(c)[k] * (w ? w.fs : 1)), stock: Math.round(this.tree.prods(c)[k] * (w ? w.ft : 1)), n: nOf(c.share * p.share, this.poolTotal), stockW: this.tree.leaf(c, p, p.bands, p.bandShare) };
      },
      /* 非钢材：按数量统计，每个品名一个数量单位，不合计，也不与钢材的吨位相加 */
      nsRows() {
        const s = this.scale;
        return (M.nonSteel[0] ? M.nonSteel[0].products : []).map((p) => { const k = M.nsKpi(p.name); return { name: k.name, unit: k.unit, n: Math.max(1, Math.round(k.n * (this.demo ? 0.65 : 1))), sales: Math.round(k.sales * s), stock: Math.round(k.stock * s), avg7: Math.round(k.avg7 * s), days: k.days }; });
      },
      catRows() {
        const K = this.K, total = this.poolTotal;
        let items;
        let st, sa;
        const T = this.sTreeAll;
        /* 最细时间粒度为旬的大类（优特钢、不锈钢）：看板是日粒度，不单独披露，合并为一行 */
        if (this.catPath.length === 0) { items = M.categories.map((c) => ({ name: c.name, sh: c.share, child: true, depth: c.depth, dom: c.time === '旬' })); st = this.tree.cats; sa = T.cats; }
        else {
          const c = this.catCur;
          if (this.catPath.length === 1) { items = c.products.map((p) => ({ name: p.name, sh: c.share * p.share, child: !!this.catThird, locked: !this.catThird })); st = this.tree.prods(c); sa = T.prods(c); }
          else {
            const p = c.products.find((x) => x.name === this.catPath[1]);
            /* 规格段、材质的拆分权重与多维查询相同 */
            const byBand = this.catThird === '规格段', names = byBand ? p.bands : p.materials, w = byBand ? p.bandShare : M.matShare(p);
            items = names.map((b, i) => ({ name: b, sh: c.share * p.share * w[i] })); st = this.tree.leaf(c, p, names, w); sa = T.leaf(c, p, w);
            /* 品名以下（材质、规格段）：按上一个整周期给数 */
            if (this.wp) { st = st.map((v) => Math.round(v * this.wp.ft)); sa = sa.map((v) => Math.round(v * this.wp.fs)); }
          }
        }
        const wp = this.catPath.length === 2 ? this.wp : null;
        const raw = items.map((i, k) => ({ name: i.name, child: i.child, locked: i.locked, depth: i.depth, dom: i.dom, n: nOf(i.sh, total), sales: sa[k], avg: wp ? sa[k] / wp.days : K.avg7 * i.sh, stock: st[k] }));
        const d = disclose(raw, ['sales', 'stock', 'avg']);
        const tot = d.rows.reduce((a, r) => a + r.sales, 0);
        d.rows.forEach((r) => { r.days = +(r.stock / r.avg).toFixed(1); r.share = +(r.sales / tot * 100).toFixed(1); });
        const xun = M.categories.filter((c) => c.time === '旬').map((c) => c.name);
        if (d.merged && this.catPath.length === 0 && xun.length) d.merged.why = '其中' + xun.join('、') + '的最细时间粒度为旬，日粒度不单独披露';
        return d.rows;
      },
      catOption() {
        const o = chart.pie({ name: '销量', unit: '吨', data: this.catRows.map((r) => ({ name: r.name, value: r.sales })), center: ['50%', '50%'], radius: ['48%', '78%'] });
        o.legend = undefined;
        return o;
      },
      /* 趋势 */
      /* 趋势：与多维查询按时间查询的结果同源 */
      trend() { return M.trendSeries(this.K, this.seed, this.grain); },
      trendOption() {
        const t = this.trend;
        const series = [{ name: '销量', type: 'bar', data: t.sales, unit: '吨', barMaxWidth: 14, itemStyle: { borderRadius: [2, 2, 0, 0] } }];
        if (this.showYoy) series.push({ name: '销量（上年同期）', data: t.yoy, unit: '吨', lineStyle: { width: 1.5, type: 'dashed' }, showSymbol: false, color: '#b9c2cf' });
        series.push({ name: '日末库存', data: t.stock, unit: '吨', yAxisIndex: 1, color: '#ff7a45', showSymbol: false });
        return chart.line({ x: t.x, series, yName: '销量（吨）', y2: '库存（吨）', marks: t.marks });
      },
      /* 本厂品牌 */
      /* 本厂品牌的销量、库存拆分与多维查询“品牌 = 本厂”的结果同源 */
      brandRows() {
        const own = M.salesTree(this.K.sales, this.regionMode, '本厂').provs, bs = M.brandStock(this.tree, this.seed);
        return this.provRaw.slice(0, 12).map((p, i) => {
          const n = M.brandN(p.n, i);
          /* 第 10 行为优势度屏蔽示例：单家企业占比过高 */
          const ok = n >= PV.k && i !== 9;
          const sales = own[i], stock = bs[i];
          return { name: p.name, n, ok, total: p.sales, sales: ok ? sales : null, other: ok ? p.sales - sales : null, share: ok ? +(sales / p.sales * 100).toFixed(1) : null, stock: ok ? stock : null, days: ok ? +(stock / (p.avgWh * M.BRAND_SH[i])).toFixed(1) : null };
        });
      },
      brandOption() {
        const rows = this.brandRows;
        const o = chart.bar({
          x: rows.map((r) => r.name), stack: true, unit: '吨',
          series: [
            { name: this.brandName + '（本厂）', data: rows.map((r) => r.sales), color: '#409eff' },
            { name: '其他品牌', data: rows.map((r) => r.other), color: '#c9d6e6' },
            { name: '未披露品牌拆分', data: rows.map((r) => (r.ok ? null : r.total)), color: '#e2e6ec', itemStyle: { decal: { symbol: 'rect', dashArrayX: [1, 0], dashArrayY: [3, 5], rotation: -0.78, color: 'rgba(120,132,150,0.4)' } }, label: { show: true, position: 'inside', formatter: '—', color: '#6b7787' } },
          ],
        });
        o.aria = { enabled: false };
        return o;
      },
      priceRows() {
        /* 每行与量价视图同一规格、全国口径的结果一致；不锈钢最细时间粒度为旬，取本旬均价与旬环比 */
        const of = (label, name, material, band) => { const s = M.priceSample(name, material, band), ok = s.show; return { name: label, pn: s.pn, grain: s.grain, price: ok ? s.price : null, chg: s.chgShow ? s.chg : null, cover: ok ? s.cover : null }; };
        /* 量价速览只含可见范围内的钢材品名（UP-115） */
        return [
          ['螺纹钢 HRB400E Φ16–25', '螺纹钢', 'HRB400E', 'Φ16–25'],
          ['热轧卷板 Q235B 3.0–6.0mm', '热轧卷板', 'Q235B', '3.0–6.0mm'],
          ['普碳中厚板 Q235B 8–20mm', '普碳中厚板', 'Q235B', '8–20mm'],
          ['冷轧卷板 DC01', '冷轧卷板', 'DC01', ''],
          ['H 型钢 Q235B HN 系列', 'H 型钢', 'Q235B', 'HN 系列'],
          ['不锈钢冷轧卷板', '不锈钢冷轧卷板', '', ''],
        ].filter((x) => M.findProd(x[1])).map((x) => of(x[0], x[1], x[2], x[3]));
      },
      priceOn() { return this.$state.gate === 'open'; },
    },
    methods: {
      async onMapClick(p) {
        if (this.mapLevel !== 'china') return;
        const prov = this.provRaw.find((r) => r.name === p.name);
        const row = this.regionRows.find((r) => r.name === p.name);
        if (!prov || !row) { this.$info(p.name + '：样本不足，不予披露，无法下钻'); return; }
        this.drillProv(prov);
      },
      async drillProv(prov) {
        if (prov.merged) return;
        const p = this.provRaw.find((r) => r.name === prov.name);
        if (!p) return;
        if (p.muni) { this.$info(p.name + '为直辖市，地区最细粒度为地级市，不再下钻'); return; }
        await STP.loadGeo(p.file);
        echarts.registerMap(p.file, window.__GEO__[p.file]);
        this.mapProv = p.name; this.mapLevel = 'prov'; this.mapReady++;
      },
      backChina() { this.mapLevel = 'china'; this.mapProv = null; },
      drillCat(row) {
        if (row.merged) return;
        if (row.locked) { this.$info('该品类暂不提供此粒度：' + this.catCur.name + '的标准化深度为品名级，暂不开放材质与规格段下钻'); return; }
        if (row.child && this.catPath.length < 2) this.catPath = this.catPath.concat([row.name]);
      },
      depthText(d) { return d >= 'L4' ? '可到规格段' : d === 'L3' ? '可到材质' : '仅到品名'; },
      catTo(i) { this.catPath = this.catPath.slice(0, i); this.dimLevel = ''; this.dimPick = ''; },
      rowClass({ row }) { return row.merged ? 'merged-row' : ''; },
    },
    template: `
<div>
  <sample-note :pool="poolTotal" :region="regionMode" :demo="demo"></sample-note>

  <scope-note v-if="!demo" what="看板"></scope-note>
  <el-alert v-for="c in shortCats" :key="c.name" type="warning" show-icon :closable="false">
    <template #title>资格大类“{{ c.name }}”暂不提供数据：品类有效池（数据池里申报经营{{ c.name }}的企业）{{ c.n }} 家，少于最小规模 {{ c.min }} 家，还差 <b>{{ c.short }}</b> 家。看板、查询和导出都不含这个大类，合计里也不含。<a href="directory.html">到名录选入经营{{ c.name }}的企业 ›</a></template>
  </el-alert>
  <div v-if="demo" class="card grp-bar">
    <span>演示看板不区分资格品类</span>
    <span>显示 <el-radio-group v-model="grp" size="small"><el-radio-button value="steel" label="钢材（吨）" /><el-radio-button value="ns" label="非钢材（数量）" /><el-radio-button value="both" label="两组并列" /></el-radio-group></span>
    <span class="muted small">钢材按吨位、非钢材按数量，各成一组。取得厂家资格后，正式看板只显示资格品类所在的大类。两组始终分开，不相加。</span>
  </div>

  <!-- ========== 非钢材一组（数量） ========== -->
  <template v-if="grp === 'ns' || grp === 'both'">
  <div class="grp-head"><span class="unit-pill ns">非钢材 · 数量</span><span>以下各项按数量统计，每个品名用自己的数量单位。不同品名之间不合计，也不与钢材的吨位相加；{{ $geo.open ? '地区最细到省，' : '都是全国的数，' }}暂不提供价格指标。</span></div>
  <div class="card">
    <div class="card-title"><span>非钢材品类<small>{{ nsCatName }} · 点一行，下面各块切换到这个品名</small></span><a v-if="!demo" href="query.html" style="font-weight:400;font-size:13px">到多维查询按规格查看 ›</a></div>
    <table class="plain-table ns-pick">
      <thead><tr><th>品名</th><th class="c">数量单位</th><th class="r">昨日销量</th><th class="r">昨日日末库存</th><th class="r">近 7 日日均销量</th><th class="r">库存可销天数</th><th class="c">贡献企业数</th></tr></thead>
      <tbody><tr v-for="r in nsRows" :key="r.name" :class="{on: r.name === nsProd}" @click="nsProd = r.name"><td><b>{{ r.name }}</b></td><td class="c"><span class="unit-pill ns">{{ r.unit }}</span></td><td class="r"><span class="num">{{ $fmt(r.sales) }}</span></td><td class="r"><span class="num">{{ $fmt(r.stock) }}</span></td><td class="r"><span class="num">{{ $fmt(r.avg7) }}</span></td><td class="r"><span class="num">{{ r.days }}</span> 天</td><td class="c"><contrib-tag :n="r.n" /></td></tr></tbody>
    </table>
    <div class="small muted mt8">没有合计行，也没有占比：数量单位不同的品名不能相加，数量也不换算成吨位。非钢材的范围与各品名的数量单位由业务方确定，此处为示例。</div>
  </div>
  <div class="grid c5">
    <stat-card :label="nsProd + ' · 昨日销量'" :value="nsCur.sales" :unit="nsCur.unit" icon="Sell"></stat-card>
    <stat-card label="昨日日末库存" :value="nsCur.stock" :unit="nsCur.unit" icon="Box"></stat-card>
    <stat-card label="近 7 日日均销量" :value="nsCur.avg7" :unit="nsCur.unit + '/日'" icon="TrendCharts"></stat-card>
    <stat-card label="库存可销天数" :value="nsCur.days" :d="1" unit="天" icon="Timer"></stat-card>
    <div class="stat"><div class="label">贡献企业数</div><div class="value" style="font-size:20px"><contrib-tag :n="nsCur.n" /></div><div class="foot"><span>数据池 {{ poolTotal }} 家里，上传过这个品名的企业</span></div></div>
  </div>
  <div class="grid c2">
    <div v-if="!$geo.open" class="card">
      <div class="card-title"><span>{{ nsProd }} · 分省<small>暂不提供</small></span></div>
      <geo-hold :what="nsProd + ' 分省'" :brief="grp !== 'ns'" :to="grp !== 'ns' ? '原因见下面钢材一组“地区分布”一块。' : ''"></geo-hold>
    </div>
    <div v-else class="card">
      <div class="card-title"><span>{{ nsProd }} · 分省<small>单位：{{ nsCur.unit }} · 地区最细到省</small></span>
        <el-radio-group v-model="nsMetric" size="small"><el-radio-button label="销量" value="sales" /><el-radio-button label="库存" value="stock" /></el-radio-group></div>
      <el-table :data="nsProvRows" size="small" height="300" :row-class-name="rowClass">
        <el-table-column label="省份" min-width="110"><template #default="{row}"><el-tooltip v-if="row.merged" placement="top" :content="'合并成员：' + row.members.join('、') + '。这些省单独不满足披露条件，合并为一行。'"><span>其他<span class="merged-row-tag">合并披露</span></span></el-tooltip><span v-else>{{ row.name }}</span></template></el-table-column>
        <el-table-column :label="'销量(' + nsCur.unit + ')'" align="right" min-width="90"><template #default="{row}"><v-num :v="row.sales" /></template></el-table-column>
        <el-table-column :label="'库存(' + nsCur.unit + ')'" align="right" min-width="96"><template #default="{row}"><v-num :v="row.stock" /></template></el-table-column>
        <el-table-column label="可销天数" align="right" width="80"><template #default="{row}"><v-num :v="row.days" :d="1" /></template></el-table-column>
        <el-table-column label="贡献企业数" width="100" align="center"><template #default="{row}"><contrib-tag :n="row.n" /></template></el-table-column>
      </el-table>
      <div class="small muted mt8">数据来自数据池里经营这个大类的企业（经营钢材的经销企业和只经营非钢材的经销商都可以接入）。企业数不够的省不单独披露，合并为一行。购买前可在名录的“池可用性预估”里按大类查看。</div>
    </div>
    <div class="card">
      <div class="card-title"><span>{{ nsProd }} · 按规格段<small>{{ nsWp ? nsWp.text + ' 销量（品名以下按整周期）' : '昨日销量' }} · 单位：{{ nsCur.unit }}</small></span></div>
      <dim-table compact :name="nsProd" :total="nsWp ? nsWp.sales : nsCur.sales" :n="nsCur.n" :metric="nsWp ? nsWp.text + ' 销量' : '昨日销量'"></dim-table>
      <div v-if="nsWp" class="small muted mt8">品名以下的数按整周期给：这里是上一个整{{ nsWp.level }}（{{ nsWp.range[0] }} 至 {{ nsWp.range[1] }}），当期结束后可查当期。规格级的格子细，相差一天的两个范围相减会得到单日的数。</div>
    </div>
  </div>
  <div class="card">
    <div class="card-title"><span>本厂品牌视图（非钢材）<small>{{ nsProd }} · 单位：{{ nsCur.unit }} · 其他品牌合并为“其他品牌”展示</small></span>
      <span class="right"><el-tag type="info" size="small" effect="plain">竞品品牌不实名披露</el-tag></span></div>
    <div v-if="!ownNs" class="empty-block" style="padding:26px 0">{{ mfr.short }}在“{{ nsCatName }}”大类没有登记品牌，这一组没有本厂品牌视图。<br><span class="small">本厂品牌按品牌主数据里登记在本购买主体名下的品牌认定，在大类内识别；这一组的数据仍可照常查看，品牌全部计入“其他品牌”。</span></div>
    <geo-hold v-else-if="!$geo.open" what="本厂品牌在各省的销量、份额和渠道库存" brief :to="grp !== 'ns' ? '原因见下面钢材一组“地区分布”一块。' : '原因见上面“分省”一块。'">全国的本厂品牌销量与库存，可以到多维查询把品牌选为“本厂”查看。</geo-hold>
    <template v-else>
      <el-table :data="nsBrandRows" size="small">
        <el-table-column prop="name" label="省份" min-width="100" />
        <el-table-column :label="'本厂销量(' + nsCur.unit + ')'" align="right" min-width="110"><template #default="{row}"><v-num :v="row.sales" /></template></el-table-column>
        <el-table-column label="份额" align="right" width="90"><template #default="{row}"><v-num :v="row.share" :d="1" suffix="%" /></template></el-table-column>
        <el-table-column :label="'渠道库存(' + nsCur.unit + ')'" align="right" min-width="110"><template #default="{row}"><v-num :v="row.stock" /></template></el-table-column>
        <el-table-column label="可销天数" align="right" width="90"><template #default="{row}"><v-num :v="row.days" :d="1" tip="分子或分母被屏蔽时，比率类指标同步屏蔽" /></template></el-table-column>
      </el-table>
      <div class="small muted mt8">本厂品牌：{{ nsBrand }}（登记在本购买主体名下的品牌，多个品牌合并展示）。份额只在同一品名、同一数量单位内计算，不跨品名，也不与钢材的份额放在一起。ERP 里没有品牌的货物映射到“无品牌”，计入“其他品牌”。只列出能单独披露的省。</div>
    </template>
  </div>
  </template>

  <!-- 演示看板只看非钢材一组时：钢材一组收起，只留入口。正式看板没有这一块：资格大类全是非钢材的厂家看不到钢材 -->
  <div v-if="demo && grp === 'ns'" class="card grp-fold"><span class="unit-pill">钢材 · 吨</span><span>钢材一组（按吨位）已收起。</span><el-button size="small" @click="grp = 'both'">两组并列显示</el-button><el-button size="small" link type="primary" @click="grp = 'steel'">只看钢材</el-button></div>

  <!-- ========== 钢材一组（吨） ========== -->
  <template v-if="grp !== 'ns'">
  <div class="grp-head"><span class="unit-pill">钢材 · 吨</span><span v-if="demo">以下指标卡、趋势、品类结构{{ $geo.open ? '、地区分布与本厂品牌视图' : '' }}，都是按吨位统计的钢材；非钢材按数量另列一组，两者不合计。</span><span v-else>以下各项按吨位统计，<b>合计只含贵厂的资格大类：{{ steelCats.join('、') }}</b>。占比和份额的分母也是这几个大类的合计，不提供占全部品类的比例。</span></div>
  <div class="grid c5">
    <stat-card label="昨日销量" :value="K.sales" unit="吨" :mom="K.salesMom" :yoy="K.salesYoy" mom-label="较上周同日" icon="Sell" tip="销售出库重量 − 销售退货重量，按出库日期归属；环比与上周同一星期的那天比较，避免周末成交偏少造成的波动"></stat-card>
    <stat-card label="昨日日末库存" :value="K.stock" unit="吨" :mom="K.stockMom" :yoy="K.stockYoy" mom-label="日环比" icon="Box" tip="货权属于上传企业的账面实物库存，日末全量快照"></stat-card>
    <stat-card label="近 7 日日均销量" :value="K.avg7" unit="吨/日" :mom="K.avg7Mom" :yoy="K.avg7Yoy" mom-label="周环比" icon="TrendCharts"></stat-card>
    <stat-card label="库存可销天数" :value="K.days" :d="1" unit="天" icon="Timer" tip="期末库存量 ÷ 近 7 日日均销量。销量含不落库企业的直发销量；平台不提供剔除这类企业或只含这类企业的口径"><span>较上周 <b :class="K.daysMom < 0 ? 'down' : 'up'">{{ (K.daysMom > 0 ? '+' : '') + K.daysMom }} 天</b></span><span>较上年 <b :class="K.daysYoy < 0 ? 'down' : 'up'">{{ (K.daysYoy > 0 ? '+' : '') + K.daysYoy }} 天</b></span></stat-card>
    <stat-card label="数据池企业数" :value="poolTotal" unit="家" icon="OfficeBuilding" tip="当前生效的已购下游企业数，是全部聚合计算的范围">
      <template v-if="!demo"><span>有效 <b>183</b></span><span>冻结 <b style="color:#f0a020">3</b></span><a href="pool.html">查看名单</a></template>
      <template v-else><span>模拟样本企业</span></template>
    </stat-card>
  </div>

  <div v-if="demo && grp === 'steel'" class="card">
    <div class="card-title">
      <span><span class="unit-pill ns" style="margin-right:8px">非钢材 · 数量</span>非钢材品类<small>昨日销量与日末库存 · 按数量统计，各品名使用自己的数量单位</small></span>
      <span class="right" style="font-weight:400;font-size:13px"><a href="javascript:;" @click="grp = 'both'">展开非钢材这一组 ›</a></span>
    </div>
    <table class="plain-table">
      <thead><tr><th>品名</th><th class="c">数量单位</th><th class="r">昨日销量</th><th class="r">昨日日末库存</th><th class="r">近 7 日日均销量</th><th class="r">库存可销天数</th><th class="c">贡献企业数</th></tr></thead>
      <tbody><tr v-for="r in nsRows" :key="r.name"><td><b>{{ r.name }}</b></td><td class="c"><span class="unit-pill ns">{{ r.unit }}</span></td><td class="r"><span class="num">{{ $fmt(r.sales) }}</span></td><td class="r"><span class="num">{{ $fmt(r.stock) }}</span></td><td class="r"><span class="num">{{ $fmt(r.avg7) }}</span></td><td class="r"><span class="num">{{ r.days }}</span> 天</td><td class="c"><contrib-tag :n="r.n" /></td></tr></tbody>
    </table>
    <div class="small muted mt8">不同数量单位之间不相加，所以这里没有合计行，也没有占比；数量不换算成吨位。非钢材暂不提供价格指标{{ $geo.open ? '，地区最细到省' : '' }}。非钢材的范围与各品名的数量单位由业务方确定，此处为示例。</div>
  </div>

  <div v-if="!$geo.open" class="card">
    <div class="card-title"><span>地区分布<small>暂不提供</small></span></div>
    <geo-hold what="地区分布地图、省级排行、地级市下钻"></geo-hold>
  </div>
  <div v-else class="grid" style="grid-template-columns:minmax(0,11fr) minmax(0,10fr)">
    <div class="card">
      <div class="card-title">
        <span>地区分布<small>{{ mapLevel==='china' ? '全国 · 省级（点击省份下钻）' : mapProv + ' · 地级市' }}</small></span>
        <span class="right">
          <el-radio-group v-model="regionMode" size="small"><el-radio-button label="仓库所在地" value="仓库所在地" /><el-radio-button label="流向地" value="流向地" /></el-radio-group>
          <el-radio-group v-model="metric" size="small"><el-radio-button v-for="o in metricOpts" :key="o.k" :label="o.t" :value="o.k" /></el-radio-group>
        </span>
      </div>
      <el-alert v-if="regionMode==='流向地'" type="info" :closable="false" show-icon style="margin-bottom:8px" title="流向地为下游选填字段，当前数据池销量的流向地填报覆盖率为 71.4%，未填报部分不计入流向地口径，因此各地区销量合计小于昨日销量；库存与可销天数仍按仓库所在地统计。" />
      <div style="position:relative">
        <el-button v-if="mapLevel!=='china'" size="small" style="position:absolute;left:0;top:0;z-index:2" @click="backChina"><el-icon><Back /></el-icon>返回全国</el-button>
        <ve-chart :option="mapOption" height="430px" @chart-click="onMapClick"></ve-chart>
        <div class="legend-inline" style="position:absolute;right:4px;bottom:6px"><span class="mask-cell" style="min-width:26px;height:16px">—</span>未披露地区（样本不足）</div>
      </div>
    </div>
    <div class="card">
      <div class="card-title"><span>{{ mapLevel==='china' ? '省级排行' : mapProv + ' · 地级市排行' }}<small>按{{ regionMode }}</small></span>
        <el-button v-if="mapLevel!=='china'" link type="primary" @click="backChina">返回全国</el-button></div>
      <el-table :data="regionRows" size="small" height="398" :row-class-name="rowClass" @row-click="drillProv">
        <el-table-column label="地区" min-width="104">
          <template #default="{row}">
            <template v-if="row.merged"><el-tooltip placement="top" :content="'合并成员：' + row.members.join('、') + '。这些地区单独不满足披露条件，为防止用合计倒推，合并为一行披露。'"><span>其他<span class="merged-row-tag">合并披露</span></span></el-tooltip></template>
            <a v-else-if="mapLevel==='china'" href="javascript:;">{{ row.name }}</a><span v-else>{{ row.name }}</span>
          </template>
        </el-table-column>
        <el-table-column label="销量(吨)" align="right" min-width="84"><template #default="{row}"><v-num :v="row.sales" /></template></el-table-column>
        <el-table-column label="库存(吨)" align="right" min-width="92"><template #default="{row}"><v-num :v="row.stock" /></template></el-table-column>
        <el-table-column label="可销天数" align="right" width="76"><template #default="{row}"><v-num :v="row.days" :d="1" /></template></el-table-column>
        <el-table-column label="贡献企业数" width="100" align="center"><template #default="{row}"><contrib-tag :n="row.n" /></template></el-table-column>
      </el-table>
      <div class="tbl-foot"><span>合计　销量 <b class="num">{{ $fmt(regionTotal.sales) }}</b> 吨　库存 <b class="num">{{ $fmt(regionTotal.stock) }}</b> 吨　可销 <b class="num">{{ regionTotal.days }}</b> 天</span>
        <el-tooltip placement="top" content="贡献企业数按仓库所在地统计：一家企业在多个省、市有仓库的，在每个地区各计一次，所以各地区之和大于数据池企业数；企业名单里的“所在地”是企业注册地，两者口径不同。"><span class="small muted" style="cursor:help">贡献企业数口径 <el-icon style="vertical-align:-2px"><QuestionFilled /></el-icon></span></el-tooltip></div>
    </div>
  </div>

  <div class="card">
    <div class="card-title">
      <span>销量与库存趋势</span>
      <span class="right">
        <el-checkbox v-model="showYoy" size="small">叠加同比</el-checkbox>
        <el-radio-group v-model="grain" size="small"><el-radio-button v-for="g in ['日','周','旬','月']" :key="g" :label="g" :value="g" /></el-radio-group>
      </span>
    </div>
    <ve-chart :option="trendOption" height="280px"></ve-chart>
    <div class="small muted mt8"><span style="color:#7044c4">┆ 口径变更</span>：数据池成员在该日变更（{{ demo ? '演示' : '11-01 起新增 6 家、免费替换 1 家' }}）。变更日前的数据仍按当时的成员集合计算，历史不重算。<span style="color:#7044c4">┆ 历史数据回补</span>：企业上传的规格写法经平台归一后，历史数据在该日集中回补（最近几次：{{ backfillDates }}），回补生效日前后查到、导出的历史数据可能不同。<template v-if="grain!=='日'">周、旬、月销量为周期内每日销量之和，库存为周期最后一天的日末库存；{{ grain==='周' ? '周为截至数据日期、每 7 天一段' : grain==='旬' ? '旬只展示已结束的完整旬，最新为 11 月中旬' : '2026-11 为截至 11-23 的累计' }}。</template></div>
  </div>

  <div class="grid" :class="priceOn ? 'c-3-2' : ''">
    <div class="card">
      <div class="card-title">
        <span>品类结构<small>{{ wp ? wp.text + ' 销量与期末库存（品名以下按整周期）' : '昨日销量与日末库存' }} · 当前层级：{{ catLevelName }}</small></span>
        <el-breadcrumb separator=">" style="font-weight:400;font-size:13px">
          <el-breadcrumb-item><a href="javascript:;" @click="catTo(0)">{{ demo ? '全部大类' : '资格大类' }}</a></el-breadcrumb-item>
          <el-breadcrumb-item v-for="(c,i) in catPath" :key="c"><a href="javascript:;" @click="catTo(i+1)">{{ c }}</a></el-breadcrumb-item>
        </el-breadcrumb>
      </div>
      <div v-if="catDim">
        <div class="row small" style="gap:10px;margin-bottom:8px;flex-wrap:wrap">
          <span class="dim-chip" style="margin:0">{{ catDim.d.tpl.name }}模板</span>
          <span>层级 <el-radio-group :model-value="dimLevel || catDim.d.defLevel" size="small" @update:model-value="(v) => { dimLevel = v; dimPick = ''; }"><el-radio-button v-for="l in catDim.d.levels" :key="l.k" :value="l.k" :label="l.k === 'xv' && catDim.d.both ? '具体规格' : l.t" /></el-radio-group></span>
          <span v-if="dimPickOpts.length">{{ dimPickName }} <el-select :model-value="dimPick || dimPickOpts[0]" size="small" style="width:140px" @change="(v) => { dimPick = v; }"><el-option v-for="b in dimPickOpts" :key="b" :label="b" :value="b" /></el-select></span>
          <el-radio-group v-model="dimMetric" size="small"><el-radio-button label="销量" value="sales" /><el-radio-button label="库存" value="stock" /></el-radio-group>
          <span v-if="catDim.d.tplKey==='型材'" class="muted">{{ catDim.name }}的第二维度固定为{{ catDim.d.d2.segName }}（按品名配置，不能切换）</span>
          <span v-if="catDim.d.flat" class="muted">标准规格和取值表 {{ valVer.ver }}（示例参数）　不分段：每个{{ catDim.d.d1.name }}、每个{{ catDim.d.d2.name }}单独列出，样本不足的格子合并披露</span>
          <span v-else class="muted">分段方案 {{ bandVer.ver }}<template v-if="catDim.d.valOpen">、标准取值表 {{ valVer.ver }}</template>（示例参数）</span>
          <span v-if="catDim.d.flat"></span>
          <span v-else-if="catDim.d.valOpen" class="muted">已开放实际取值，默认按具体数值展示，可切回按段；样本不足的取值自动退回所在的段</span>
          <span v-else-if="catDim.d.tplKey === '板材' || catDim.d.tplKey === '管材'" class="muted">该品名暂只提供到段</span>
        </div>
        <dim-table compact :name="catDim.name" :total="dimMetric==='stock' ? catDim.stock : catDim.sales" :n="catDim.n" :seg-w="dimMetric==='stock' ? catDim.stockW : undefined" :metric="dimMetric==='stock' ? (wp ? wp.text + ' 期末库存' : '日末库存') : (wp ? wp.text + ' 销量' : '昨日销量')" :level="dimLevel || catDim.d.defLevel" :pick="dimPick || dimPickOpts[0] || ''"></dim-table>
      </div>
      <div v-else class="grid" style="grid-template-columns: 170px minmax(0,1fr); margin-bottom:0">
        <ve-chart :option="catOption" height="290px"></ve-chart>
        <el-table :data="catRows" size="small" height="290" @row-click="drillCat">
          <el-table-column :label="catLevelName" min-width="92">
            <template #default="{row, $index}"><span class="dot" :style="{background: colors[$index % colors.length]}"></span>
              <template v-if="row.merged"><el-tooltip placement="top" :content="'合并成员：' + row.members.join('、') + (row.why ? '。' + row.why : '')"><span>其他<span class="merged-row-tag">合并披露</span></span></el-tooltip></template>
              <a v-else-if="row.child" href="javascript:;">{{ row.name }}</a>
              <el-tooltip v-else-if="row.locked" placement="top" content="该品类暂不提供此粒度：标准化深度为品名级，材质与规格段暂不开放下钻"><span>{{ row.name }}<el-icon style="color:#b0b7c3;vertical-align:-2px;margin-left:4px"><Lock /></el-icon></span></el-tooltip>
              <span v-else>{{ row.name }}</span>
            </template>
          </el-table-column>
          <el-table-column v-if="catPath.length===0" label="可下钻层级" width="96"><template #default="{row}"><span v-if="!row.merged" class="level-tag" :class="{lock: row.depth<'L3'}" style="margin-left:0">{{ depthText(row.depth) }}</span></template></el-table-column>
          <el-table-column label="销量(吨)" align="right" width="76"><template #default="{row}"><v-num :v="row.sales" /></template></el-table-column>
          <el-table-column label="占比" align="right" width="58"><template #default="{row}"><v-num :v="row.share" :d="1" suffix="%" /></template></el-table-column>
          <el-table-column label="库存(吨)" align="right" width="84"><template #default="{row}"><v-num :v="row.stock" /></template></el-table-column>
          <el-table-column label="可销天" align="right" width="64"><template #default="{row}"><v-num :v="row.days" :d="1" /></template></el-table-column>
          <el-table-column label="企业数" width="94" align="center"><template #default="{row}"><contrib-tag :n="row.n" /></template></el-table-column>
        </el-table>
      </div>
      <div v-if="wp" class="small mt8" style="padding:6px 8px;line-height:1.6;color:#1f5fbf;background:#f3f8ff;border:1px solid #d6e6fb;border-radius:4px">品名以下的数按<b>整周期</b>给：这里是上一个整{{ wp.level }}（{{ wp.text }}，{{ wp.range[0] }} 至 {{ wp.range[1] }}），不是昨日的数；当期没有结束，本期结束后可查。原因：规格级的格子细，相差一天的两个范围相减会得到单日的数。大类、品名一级仍是昨日的数。</div>
      <div v-if="!$geo.open" class="small mt8" style="padding:6px 8px;line-height:1.6;color:#8a5a00;background:#fff8e6;border:1px solid #ffe2a8;border-radius:4px"><b>这里的大类、品名和品名以下的规格明细都是全国的数。</b>分省、分市、销售大区的数暂不提供（临时限制，见上面“地区分布”一块）；销售大区以后放开，也只出到品名，而且只在每个成员省、市同一品名、同一周期都单独显示的格子上出数，不显示贡献企业数区间，也不出价格。披露门槛不变。</div>
      <div v-else class="small mt8" style="padding:6px 8px;line-height:1.6;color:#8a5a00;background:#fff8e6;border:1px solid #ffe2a8;border-radius:4px"><b>规格明细只提供全国的，分地区只到品名。</b>上面“地区分布”到省、市，只到品名这一级；这里品名以下的规格明细是全国的数，不随地区分布的下钻变化，销售大区同样只出到品名。原因：把分地区的规格明细和全国的规格明细放在一起加减，能算出样本不足、本该不显示的数。披露门槛不变。分省、分市是临时限制：分地区的规格明细待整张表联立检查上线、反推测试通过并经业务方再次确认后放开；销售大区只出到品名是定稿，放开以后也不变；恢复提供以后，大区的每个成员省、市在同一品名、同一周期都单独显示的格子才出数（成员本来没有数据的不妨碍），不显示贡献企业数区间，也不出价格（需求 21.26，业务方 2026-12-03 15:55 UTC）。</div>
      <div class="small muted mt8">品名以下按该品类的统计维度查看：管材直接到单一规格 × 实际壁厚，板材直接到实际厚度 × 实际宽度，都不分段；建材为规格，型材为规格加公斤段或负差段（按品名固定其一）；不提供按壁厚、宽度的列合计；冷轧及涂镀的标准化深度到材质，模板维度已采集、暂不披露。优特钢、不锈钢样本较稀疏，最细披露粒度为“{{ $geo.open ? '地区到省、' : '' }}时间到旬”；看板为日粒度，这两个大类合并为“其他”一行，分品类数据请到<a v-if="!demo" href="query.html">多维查询</a><template v-else>多维查询</template>按旬查看。</div>
    </div>
    <div class="card" v-if="priceOn">
      <div class="card-title"><span>量价速览<small>含税、自提、非暂估 · 加权均价 · 元/吨 · 日粒度（标“旬”的为旬粒度）</small></span><a v-if="!demo" href="price.html" style="font-weight:400;font-size:13px">进入量价视图 ›</a></div>
      <el-table :data="priceRows" size="small">
        <el-table-column label="品种" min-width="150"><template #default="{row}">{{ row.name }}<el-tooltip v-if="row.grain==='旬'" placement="top" content="该品类最细时间粒度为旬：均价为本旬加权均价，涨跌为旬环比"><span class="level-tag" style="margin-left:6px">旬</span></el-tooltip></template></el-table-column>
        <el-table-column label="加权均价" align="right" width="78"><template #default="{row}"><v-num :v="row.price" /></template></el-table-column>
        <el-table-column label="涨跌" align="right" width="66"><template #default="{row}"><v-num :v="row.chg" signed /></template></el-table-column>
        <el-table-column label="价格覆盖率" align="center" width="112"><template #default="{row}"><cover-tag :r="row.cover" /></template></el-table-column>
      </el-table>
      <div class="tip-box blue mt12 small"><b>样本成交均价，不是市场报价。</b>价格为下游自愿上传，只统计有价样本；有价企业数不少于 {{ $PV.kPrice }} 家才披露，覆盖率只给区间，不提供金额合计与有价样本销量。</div>
    </div>
  </div>

  <div class="card">
    <div class="card-title"><span>本厂品牌视图<small v-if="ownSteel && $geo.open">{{ brandName }} 品牌在各地区的渠道动销 · 其他品牌合并为“其他品牌”展示</small><small v-else-if="ownSteel">{{ brandName }} · 分地区暂不提供</small><small v-else>钢材</small></span>
      <span class="right"><el-tag type="info" size="small" effect="plain">竞品品牌不实名披露</el-tag></span></div>
    <div v-if="!ownSteel" class="empty-block" style="padding:26px 0">{{ mfr.short }}在钢材各大类没有登记品牌，这一组没有本厂品牌视图。<br><span class="small">本厂品牌按品牌主数据里登记在本购买主体名下的品牌认定，在大类内识别；钢材数据仍可照常查看，品牌全部计入“其他品牌”。</span></div>
    <geo-hold v-else-if="!$geo.open" :what="brandName + ' 品牌在各地区的销量、份额和渠道库存'" brief to="原因见上面“地区分布”一块。">全国的本厂品牌销量与库存，可以到多维查询把品牌选为“本厂”查看。</geo-hold>
    <div v-else class="grid" style="grid-template-columns: minmax(0,1fr) 500px; margin-bottom:0">
      <ve-chart :option="brandOption" height="290px"></ve-chart>
      <el-table :data="brandRows" size="small" height="290">
        <el-table-column prop="name" label="地区" width="58" />
        <el-table-column label="本厂销量(吨)" align="right" min-width="92"><template #default="{row}"><v-num :v="row.sales" /></template></el-table-column>
        <el-table-column label="份额" align="right" width="64"><template #default="{row}"><v-num :v="row.share" :d="1" suffix="%" /></template></el-table-column>
        <el-table-column label="渠道库存(吨)" align="right" min-width="92"><template #default="{row}"><v-num :v="row.stock" /></template></el-table-column>
        <el-table-column label="可销天数" align="right" width="74"><template #default="{row}"><v-num :v="row.days" :d="1" tip="分子或分母被屏蔽时，比率类指标同步屏蔽" /></template></el-table-column>
      </el-table>
    </div>
  </div>
  </template>
</div>`,
  };
})();
