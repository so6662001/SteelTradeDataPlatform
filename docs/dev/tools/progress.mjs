#!/usr/bin/env node
// 研发进度工具。进度只从 docs/dev/tasks/*.md 的状态和勾选项计算，不靠估计。
// 用法：
//   node docs/dev/tools/progress.mjs                总览
//   node docs/dev/tools/progress.mjs milestones     里程碑列表
//   node docs/dev/tools/progress.mjs milestone M2   某个里程碑的任务
//   node docs/dev/tools/progress.mjs task T-M2-06   某个任务的明细
//   node docs/dev/tools/progress.mjs next [n]       接下来该做的任务
//   node docs/dev/tools/progress.mjs integration    只剩联调没做的页面任务
//   node docs/dev/tools/progress.mjs blocked        阻塞中的任务
//   node docs/dev/tools/progress.mjs check          校验任务文件与 PRD 覆盖
//   node docs/dev/tools/progress.mjs write          重新生成 docs/dev/progress/STATUS.md

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const DEV = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const TASK_DIR = path.join(DEV, 'tasks');
const STATUS_FILE = path.join(DEV, 'progress', 'STATUS.md');
const PRD_DIR = path.resolve(DEV, '..', 'prd');

const STATUSES = ['未开始', '进行中', '待验收', '已完成', '阻塞'];
const FIELDS = ['类型', '优先级', '状态', '依赖', '依据', '原型', '阻塞原因'];

function parseTasks() {
  const milestones = [];
  const files = fs.readdirSync(TASK_DIR).filter((f) => /^M\d+\.md$/.test(f))
    .sort((a, b) => parseInt(a.slice(1)) - parseInt(b.slice(1)));
  for (const file of files) {
    const lines = fs.readFileSync(path.join(TASK_DIR, file), 'utf8').split(/\r?\n/);
    const m = { id: file.replace('.md', ''), title: '', goal: '', file, tasks: [] };
    let task = null;
    let section = null;
    lines.forEach((line, idx) => {
      const h1 = line.match(/^# (M\d+)\s+(.*)$/);
      if (h1) { m.title = h1[2].trim(); return; }
      const goal = line.match(/^目标：(.*)$/);
      if (goal && !task) { m.goal = goal[1].trim(); return; }
      const h3 = line.match(/^### (T-M\d+-\d+)\s+(.*)$/);
      if (h3) {
        task = { id: h3[1], title: h3[2].trim(), milestone: m.id, line: idx + 1, fields: {}, items: [], notes: [] };
        m.tasks.push(task);
        section = null;
        return;
      }
      if (!task) return;
      const field = line.match(/^- ([^：]+)：(.*)$/);
      if (field) {
        const key = field[1].trim();
        if (FIELDS.includes(key)) { task.fields[key] = field[2].trim(); section = null; return; }
        section = key;
        return;
      }
      const item = line.match(/^\s+- \[( |x|X)\] (.*)$/);
      if (item && (section === '交付项' || section === '完成标准')) {
        task.items.push({ group: section, done: item[1] !== ' ', text: item[2].trim() });
        return;
      }
      if (section === '记录' && line.trim()) task.notes.push(line.trim());
    });
    milestones.push(m);
  }
  return milestones;
}

const pct = (a, b) => (b === 0 ? 0 : Math.round((a / b) * 100));
const doneCount = (t) => t.items.filter((i) => i.done).length;
const status = (t) => t.fields['状态'] || '未开始';
const deps = (t) => {
  const d = t.fields['依赖'] || '';
  return d.match(/T-M\d+-\d+/g) || [];
};
const isAcceptItem = (i) => i.text.startsWith('验收：');
const isIntegrationItem = (i) => i.text.startsWith('联调：');
// 进行中，且没勾的只剩“联调”和“验收”：页面已按 mock 做完，在等联调
const waitingIntegration = (t) => status(t) === '进行中'
  && t.items.some((i) => !i.done && isIntegrationItem(i))
  && t.items.every((i) => i.done || isIntegrationItem(i) || isAcceptItem(i));
const shownStatus = (t) => (waitingIntegration(t) ? '进行中（等联调）' : status(t));

function milestoneStatus(m) {
  const s = m.tasks.map(status);
  if (s.length === 0) return '未开始';
  if (s.every((x) => x === '已完成')) return '已验收';
  if (s.every((x) => x === '已完成' || x === '待验收')) return '待验收';
  if (s.every((x) => x === '未开始')) return '未开始';
  return s.includes('阻塞') ? '进行中（有阻塞）' : '进行中';
}

function milestoneStat(m) {
  const total = m.tasks.reduce((n, t) => n + t.items.length, 0);
  const done = m.tasks.reduce((n, t) => n + doneCount(t), 0);
  const by = Object.fromEntries(STATUSES.map((s) => [s, m.tasks.filter((t) => status(t) === s).length]));
  return { total, done, by };
}

function table(head, rows) {
  const out = [`| ${head.join(' | ')} |`, `|${head.map(() => '---').join('|')}|`];
  for (const r of rows) out.push(`| ${r.join(' | ')} |`);
  return out.join('\n');
}

function nextTasks(ms, n) {
  const all = ms.flatMap((m) => m.tasks);
  const byId = new Map(all.map((t) => [t.id, t]));
  const ready = (t) => deps(t).every((d) => {
    const x = byId.get(d);
    return x && (status(x) === '已完成' || status(x) === '待验收');
  });
  const doing = all.filter((t) => status(t) === '进行中' && !waitingIntegration(t));
  const todo = all.filter((t) => status(t) === '未开始' && ready(t));
  return [...doing, ...todo].slice(0, n);
}

function overview(ms) {
  const all = ms.flatMap((m) => m.tasks);
  const total = all.reduce((n, t) => n + t.items.length, 0);
  const done = all.reduce((n, t) => n + doneCount(t), 0);
  const count = (s) => all.filter((t) => status(t) === s).length;
  const current = ms.find((m) => !['已验收'].includes(milestoneStatus(m)));
  const out = [];
  out.push(`总体进度：${pct(done, total)}%（勾选项 ${done}/${total}）`);
  const waiting = all.filter(waitingIntegration).length;
  out.push(`任务：共 ${all.length} 个，已完成 ${count('已完成')}，待验收 ${count('待验收')}，进行中 ${count('进行中')}${waiting ? `（其中 ${waiting} 个只剩联调）` : ''}，阻塞 ${count('阻塞')}，未开始 ${count('未开始')}`);
  out.push(`当前里程碑：${current ? `${current.id} ${current.title}（${milestoneStatus(current)}）` : '全部里程碑已验收'}`);
  return out.join('\n');
}

function milestoneTable(ms) {
  return table(
    ['里程碑', '名称', '状态', '进度', '任务完成', '待验收', '进行中', '阻塞', '未开始'],
    ms.map((m) => {
      const st = milestoneStat(m);
      return [m.id, m.title, milestoneStatus(m), `${pct(st.done, st.total)}%`, `${st.by['已完成']}/${m.tasks.length}`,
        st.by['待验收'], st.by['进行中'], st.by['阻塞'], st.by['未开始']];
    }),
  );
}

function taskTable(tasks) {
  return table(
    ['任务', '名称', '类型', '状态', '进度', '勾选项'],
    tasks.map((t) => [t.id, t.title, t.fields['类型'] || '', shownStatus(t), `${pct(doneCount(t), t.items.length)}%`, `${doneCount(t)}/${t.items.length}`]),
  );
}

function taskDetail(t) {
  const out = [];
  out.push(`${t.id} ${t.title}`);
  out.push(`里程碑：${t.milestone}　类型：${t.fields['类型'] || ''}　优先级：${t.fields['优先级'] || ''}`);
  out.push(`状态：${shownStatus(t)}　进度：${pct(doneCount(t), t.items.length)}%（${doneCount(t)}/${t.items.length}）`);
  if (t.fields['阻塞原因']) out.push(`阻塞原因：${t.fields['阻塞原因']}`);
  out.push(`依赖：${t.fields['依赖'] || '无'}`);
  out.push(`依据：${t.fields['依据'] || ''}`);
  out.push(`原型：${t.fields['原型'] || '无'}`);
  for (const g of ['交付项', '完成标准']) {
    out.push(`${g}：`);
    for (const i of t.items.filter((x) => x.group === g)) out.push(`  [${i.done ? 'x' : ' '}] ${i.text}`);
  }
  out.push('记录：');
  out.push(t.notes.length ? t.notes.map((n) => `  ${n}`).join('\n') : '  （空）');
  return out.join('\n');
}

function check(ms) {
  const errors = [];
  const warns = [];
  const all = ms.flatMap((m) => m.tasks);
  const ids = new Set();
  for (const t of all) {
    if (ids.has(t.id)) errors.push(`${t.id} 编号重复`);
    ids.add(t.id);
  }
  for (const t of all) {
    const s = status(t);
    const where = `${t.id}（${t.milestone}.md 第 ${t.line} 行）`;
    if (!STATUSES.includes(s)) errors.push(`${where} 状态“${s}”无效，只能是：${STATUSES.join('、')}`);
    if (!t.id.startsWith(`T-${t.milestone}-`)) errors.push(`${where} 编号与所在文件不符`);
    if (t.items.length === 0) errors.push(`${where} 没有勾选项`);
    for (const d of deps(t)) if (!ids.has(d)) errors.push(`${where} 依赖的 ${d} 不存在`);
    const done = doneCount(t);
    const nonAccept = t.items.filter((i) => !isAcceptItem(i));
    const nonAcceptDone = nonAccept.filter((i) => i.done).length;
    if (s === '未开始' && done > 0) errors.push(`${where} 状态是未开始，但已有勾选项`);
    if (s === '已完成' && done < t.items.length) errors.push(`${where} 状态是已完成，但还有 ${t.items.length - done} 项没勾`);
    if (s === '待验收' && nonAcceptDone < nonAccept.length) errors.push(`${where} 状态是待验收，但还有 ${nonAccept.length - nonAcceptDone} 项没勾`);
    if (s === '待验收' && done === t.items.length) warns.push(`${where} 全部已勾，状态应改为已完成`);
    if (s === '进行中' && nonAcceptDone === nonAccept.length && nonAccept.length > 0) warns.push(`${where} 除验收外全部已勾，状态应改为待验收`);
    if (s !== '已完成' && t.items.some((i) => i.done && isAcceptItem(i))) errors.push(`${where} “验收”项已勾，但状态不是已完成；验收项只在验收通过后勾`);
    if (/^M\d+ 验收$/.test(t.title) && (s === '待验收' || s === '已完成')) {
      const rest = all.filter((x) => x.milestone === t.milestone && x.id !== t.id && status(x) !== '已完成');
      if (rest.length) errors.push(`${where} 是里程碑验收任务，但本里程碑还有 ${rest.length} 个任务没有完成（${rest.slice(0, 5).map((x) => x.id).join('、')}${rest.length > 5 ? ' 等' : ''}）`);
    }
    if (s === '阻塞' && !t.fields['阻塞原因']) errors.push(`${where} 状态是阻塞，但没有写“阻塞原因”`);
    if ((s === '已完成' || s === '待验收') && t.notes.length === 0) errors.push(`${where} 没有“记录”`);
    if (s === '已完成' || s === '待验收' || s === '进行中') {
      for (const d of deps(t)) {
        const x = all.find((a) => a.id === d);
        if (x && status(x) === '未开始') warns.push(`${where} 已开始，但它依赖的 ${d} 还没开始`);
      }
    }
  }
  if (fs.existsSync(PRD_DIR)) {
    const read = (f) => (fs.existsSync(path.join(PRD_DIR, f)) ? fs.readFileSync(path.join(PRD_DIR, f), 'utf8') : '');
    const defined = new Set([
      ...(read('02-user-stories.md').match(/^\| US-[UDOS]\d+ \|/gm) || []).map((x) => x.replace(/[| ]/g, '')),
      ...(read('03-business-flows.md').match(/^#{2,3} FL-\d+/gm) || []).map((x) => x.replace(/^#+ /, '')),
      ...(read('04-state-machines.md').match(/^#{2,3} SM-\d+/gm) || []).map((x) => x.replace(/^#+ /, '')),
      ...(read('06-sequence-diagrams.md').match(/^#{2,3} SQ-\d+/gm) || []).map((x) => x.replace(/^#+ /, '')),
      ...(read('07-page-specs.md').match(/^#{2,4} PG-[UDO]\d+/gm) || []).map((x) => x.replace(/^#+ /, '')),
    ]);
    const used = new Set();
    for (const t of all) {
      const ref = t.fields['依据'] || '';
      for (const r of ref.matchAll(/(US-[UDOS]|FL-|SM-|SQ-|PG-[UDO])(\d+) 至 (?:US-[UDOS]|FL-|SM-|SQ-|PG-[UDO])?(\d+)/g)) {
        for (let k = parseInt(r[2]); k <= parseInt(r[3]); k += 1) used.add(`${r[1]}${String(k).padStart(2, '0')}`);
      }
      for (const r of ref.match(/(US-[UDOS]|FL-|SM-|SQ-|PG-[UDO])\d+/g) || []) used.add(r);
    }
    const missing = [...defined].filter((d) => !used.has(d)).sort();
    const unknown = [...used].filter((u) => !defined.has(u)).sort();
    if (missing.length) errors.push(`PRD 中有 ${missing.length} 个编号没有任何任务覆盖：${missing.join('、')}`);
    if (unknown.length) errors.push(`任务引用了 PRD 中不存在的编号：${unknown.join('、')}`);
    if (!missing.length && !unknown.length) console.log(`PRD 覆盖：${defined.size} 个编号（用户故事、流程、状态机、时序图、页面）全部有任务对应`);
  } else {
    warns.push(`没有找到 ${PRD_DIR}，跳过 PRD 覆盖检查`);
  }
  return { errors, warns };
}

function statusMarkdown(ms) {
  const out = [];
  out.push('# 研发进度');
  out.push('');
  out.push(`生成时间：${new Date().toISOString().slice(0, 16).replace('T', ' ')} UTC。本文件由 \`node docs/dev/tools/progress.mjs write\` 生成，不要手工修改；要改进度请改 \`docs/dev/tasks/\` 里的任务。`);
  out.push('');
  out.push('## 总览');
  out.push('');
  out.push(overview(ms).split('\n').map((l) => `- ${l}`).join('\n'));
  out.push('');
  out.push('## 里程碑');
  out.push('');
  out.push(milestoneTable(ms));
  out.push('');
  const nx = nextTasks(ms, 5);
  out.push('## 接下来');
  out.push('');
  out.push(nx.length ? taskTable(nx) : '没有可以开始的任务。');
  out.push('');
  const waiting = ms.flatMap((m) => m.tasks).filter(waitingIntegration);
  out.push('## 等联调');
  out.push('');
  out.push(waiting.length ? taskTable(waiting) : '无。');
  out.push('');
  const blocked = ms.flatMap((m) => m.tasks).filter((t) => status(t) === '阻塞');
  out.push('## 阻塞');
  out.push('');
  out.push(blocked.length ? table(['任务', '名称', '原因'], blocked.map((t) => [t.id, t.title, t.fields['阻塞原因'] || ''])) : '无。');
  out.push('');
  for (const m of ms) {
    const st = milestoneStat(m);
    out.push(`## ${m.id} ${m.title}`);
    out.push('');
    out.push(`状态：${milestoneStatus(m)}。进度：${pct(st.done, st.total)}%（勾选项 ${st.done}/${st.total}）。`);
    out.push('');
    out.push(taskTable(m.tasks));
    out.push('');
  }
  return out.join('\n');
}

function main() {
  const [cmd = 'status', arg] = process.argv.slice(2);
  const ms = parseTasks();
  const all = ms.flatMap((m) => m.tasks);
  if (cmd === 'status') {
    console.log(overview(ms));
    console.log('');
    console.log(milestoneTable(ms));
    console.log('');
    console.log('接下来：');
    const nx = nextTasks(ms, 5);
    console.log(nx.length ? taskTable(nx) : '没有可以开始的任务。');
  } else if (cmd === 'milestones') {
    console.log(milestoneTable(ms));
  } else if (cmd === 'milestone') {
    const m = ms.find((x) => x.id.toLowerCase() === String(arg || '').toLowerCase());
    if (!m) { console.error(`没有找到里程碑 ${arg}。可用：${ms.map((x) => x.id).join('、')}`); process.exit(1); }
    const st = milestoneStat(m);
    console.log(`${m.id} ${m.title}`);
    if (m.goal) console.log(`目标：${m.goal}`);
    console.log(`状态：${milestoneStatus(m)}　进度：${pct(st.done, st.total)}%（勾选项 ${st.done}/${st.total}）`);
    console.log('');
    console.log(taskTable(m.tasks));
  } else if (cmd === 'task') {
    const t = all.find((x) => x.id.toLowerCase() === String(arg || '').toLowerCase());
    if (!t) { console.error(`没有找到任务 ${arg}`); process.exit(1); }
    console.log(taskDetail(t));
  } else if (cmd === 'next') {
    const nx = nextTasks(ms, parseInt(arg || '5', 10));
    console.log(nx.length ? taskTable(nx) : '没有可以开始的任务。');
  } else if (cmd === 'integration') {
    const w = all.filter(waitingIntegration);
    console.log(w.length ? taskTable(w) : '没有等联调的页面任务。');
  } else if (cmd === 'blocked') {
    const blocked = all.filter((t) => status(t) === '阻塞');
    console.log(blocked.length ? table(['任务', '名称', '原因'], blocked.map((t) => [t.id, t.title, t.fields['阻塞原因'] || ''])) : '没有阻塞中的任务。');
  } else if (cmd === 'check') {
    const { errors, warns } = check(ms);
    for (const w of warns) console.log(`提醒：${w}`);
    for (const e of errors) console.log(`错误：${e}`);
    console.log(`校验完成：${all.length} 个任务，${errors.length} 个错误，${warns.length} 个提醒`);
    if (errors.length) process.exit(1);
  } else if (cmd === 'write') {
    const { errors } = check(ms);
    if (errors.length) {
      for (const e of errors) console.log(`错误：${e}`);
      console.log('任务文件有错误，没有生成 STATUS.md。先修正再重试。');
      process.exit(1);
    }
    fs.mkdirSync(path.dirname(STATUS_FILE), { recursive: true });
    fs.writeFileSync(STATUS_FILE, statusMarkdown(ms));
    console.log(`已生成 ${path.relative(process.cwd(), STATUS_FILE)}`);
  } else {
    console.error('未知命令。可用：status、milestones、milestone <M>、task <T-Mx-nn>、next [n]、integration、blocked、check、write');
    process.exit(1);
  }
}

main();
