/* 通知组件的 mock：平台运营后台配置通知模板和通道（listNotifyEvents、saveNotifyTemplate、resetNotifyTemplate），
 * 三个端的人看自己的站内信（listNotifyInbox、getNotifyInboxUnreadCount、markNotifyInboxRead、markAllNotifyInboxRead）。
 * 原型里没有通知模板页，也没有站内信的列表页（消息中心在原型里是货袋子平台的功能），所以这里的事件和消息
 * 是照 PRD 08 第 8 节写的几条示例：事件只放了六项（后端是全部五十八项），企业名称用原型的示例厂家。
 * 原型只有平台运营后台的工作台上有一张“通知”卡片（admin/workbench.html），示例写在页面里，不在原型的公共数据里；
 * 那几条的文字带单号和计数，通知组件按模板发出来的不是这个样子，所以这里的文字用的是后端默认模板填好变量以后的结果，
 * 没有照抄卡片。卡片上的“来源”一栏接口现在没有。规则和后端一样的地方：
 * 只有平台运营后台能配模板；站内信不能关；外部通道打开时要有模板编码；模板里不能用没有登记的变量、不能写数量和金额；
 * 改模板要带版本号。改过的内容只留在这次页面打开期间，刷新就回到初始的样子。 */
import type {
  NotifyChannelCode,
  NotifyChannelSetting,
  NotifyEventSetting,
  NotifyInboxMessage,
  NotifyLevelCode,
  NotifyVariable,
  Portal,
} from '@/api/sdp-biz-api'
import type { OperationTypes } from '@/api/operations'
import { proto } from '../prototype'
import { mockError, type MockRegistry } from '../registry'
import { readMockSession, writeMockSession } from '../session-state'

const NOT_LOGGED_IN = '未登录或登录已失效，请重新登录'
const FORBIDDEN = '没有权限执行此操作'

const CHANNEL_NAMES: Record<NotifyChannelCode, string> = { INBOX: '站内信', SMS: '短信', EMAIL: '邮件', WECHAT: '微信' }
const CHANNELS = Object.keys(CHANNEL_NAMES) as NotifyChannelCode[]

interface EventDef {
  eventCode: string
  portal: Portal
  name: string
  trigger: string
  recipients: string
  level: NotifyLevelCode
  linkPage?: string
  variables: NotifyVariable[]
  title: string
  body: string
  /** 发给未注册联系人的事件：只有短信，用固定的模板编码 */
  contactSmsCode?: string
}

const REVIEW_RESULT: NotifyVariable = { name: 'result', label: '审核结果', type: 'WORD', allowed: ['通过', '驳回', '要求补充'] }

const EVENTS: EventDef[] = [
  { eventCode: 'UP_QUALIFICATION_REVIEW_RESULT', portal: 'upstream', name: '资格审核结果', trigger: '通过、驳回、要求补充', recipients: '企业管理员', level: 'INFO', linkPage: 'PG-U10', variables: [REVIEW_RESULT], title: '厂家资格审核结果：{result}', body: '贵司的厂家资格申请有了审核结果：{result}。请到“厂家资格认证”页面查看。' },
  { eventCode: 'UP_RENEWAL_REMINDER', portal: 'upstream', name: '续费提醒', trigger: '到期前 30、7、1 天', recipients: '企业管理员、财务', level: 'WARN', linkPage: 'PG-U09', variables: [{ name: 'daysLeft', label: '还有几天到期', type: 'DAYS' }, { name: 'expireDate', label: '到期日', type: 'DATE' }], title: '订阅即将到期，请及时续费', body: '贵司的订阅将在 {expireDate} 到期，还有 {daysLeft} 天。请到“订单与订阅”页面续费。' },
  { eventCode: 'DN_ADMISSION_REVIEW_RESULT', portal: 'downstream', name: '准入、上架、画像审核结果', trigger: '审核完成', recipients: '企业管理员', level: 'INFO', linkPage: 'PG-D01', variables: [{ name: 'item', label: '审核的事项', type: 'WORD', allowed: ['准入', '上架', '画像'] }, REVIEW_RESULT], title: '{item}审核结果：{result}', body: '贵司的{item}审核有了结果：{result}。请到“工作台”页面查看。' },
  { eventCode: 'DN_REFERRAL_CONFIRM_REQUEST', portal: 'downstream', name: '带动关系确认请求', trigger: '厂家发出邀请', recipients: '企业管理员', level: 'INFO', linkPage: 'PG-D12', variables: [{ name: 'millName', label: '发出邀请的厂家', type: 'NAME' }], title: '有带动关系等待确认', body: '{millName}向贵司发出了带动关系的确认请求。请到“带动关系与报送达标”页面处理。' },
  { eventCode: 'DN_INVITE_SMS', portal: 'downstream', name: '邀请短信（未注册的企业联系人）', trigger: '厂家或一级代理发送邀请', recipients: '名单中的联系人', level: 'INFO', variables: [{ name: 'inviterName', label: '发出邀请的企业', type: 'NAME' }, { name: 'inviteCode', label: '邀请码', type: 'CODE' }], title: '', body: '', contactSmsCode: 'SDP_INVITE' },
  { eventCode: 'OP_PENDING_REVIEW', portal: 'admin', name: '待审核：准入、上架、资格初审、资格复核、范围变更复核', trigger: '', recipients: '运营', level: 'INFO', linkPage: 'PG-O01', variables: [{ name: 'item', label: '待审核的事项', type: 'WORD', allowed: ['准入', '上架', '资格初审', '资格复核', '范围变更复核'] }], title: '有新的{item}待审核', body: '有新的{item}申请等待审核。请到“运营工作台”的待办事项处理。' },
]

interface Saved {
  enabled: boolean
  title: string
  body: string
  channelTemplateCode: string
  version: number
  updatedAt: string
}

const saved = new Map<string, Saved>()

const keyOf = (eventCode: string, channel: string): string => `${eventCode}/${channel}`

function applicable(def: EventDef, channel: NotifyChannelCode): boolean {
  return def.contactSmsCode ? channel === 'SMS' : true
}

function settingOf(def: EventDef, channel: NotifyChannelCode): NotifyChannelSetting {
  const row = saved.get(keyOf(def.eventCode, channel))
  const inbox = channel === 'INBOX'
  const setting: NotifyChannelSetting = {
    channel,
    channelName: CHANNEL_NAMES[channel],
    enabled: row ? row.enabled : inbox || def.contactSmsCode !== undefined,
    switchable: !inbox,
    customized: row !== undefined,
    version: row ? row.version : 0,
  }
  if (inbox) {
    setting.title = row ? row.title : def.title
    setting.body = row ? row.body : def.body
  } else {
    const code = row ? row.channelTemplateCode : (def.contactSmsCode ?? '')
    if (code) setting.channelTemplateCode = code
  }
  if (row) setting.updatedAt = row.updatedAt
  return setting
}

function eventOf(def: EventDef): NotifyEventSetting {
  const event: NotifyEventSetting = {
    eventCode: def.eventCode,
    portal: def.portal,
    name: def.name,
    trigger: def.trigger,
    recipients: def.recipients,
    level: def.level,
    variables: def.variables,
    channels: CHANNELS.filter((c) => applicable(def, c)).map((c) => settingOf(def, c)),
  }
  if (def.linkPage) event.linkPage = def.linkPage
  return event
}

/** 像不像数量、金额：数字加重量或货币单位、百分比、货币符号、带小数的数字。和后端的规则是同一个意思，不求一字不差 */
function looksLikeFigure(text: string): boolean {
  return /\d\s*(吨|公斤|千克|kg|元|万元|亿元|万吨|块钱|%|％)/i.test(text) || /[¥￥$]/.test(text) || /\d+\.\d+/.test(text)
}

function checkTemplate(def: EventDef, text: string, max: number): void {
  if (!text.trim() || text.length > max) throw mockError(3504, '模板内容不符合要求：不能为空或过长，不能带数量、价格、金额', 422)
  const names = def.variables.map((v) => v.name)
  for (const m of text.matchAll(/\{([^{}]*)\}/g)) {
    if (!names.includes(m[1])) throw mockError(3503, '模板里用了这个通知事件没有的变量', 422)
  }
  if (/[{}]/.test(text.replace(/\{[^{}]*\}/g, ''))) throw mockError(3503, '模板里用了这个通知事件没有的变量', 422)
  if (looksLikeFigure(text.replace(/\{[^{}]*\}/g, '')) || looksLikeFigure(text.replace(/\{[^{}]*\}/g, '0'))) {
    throw mockError(3504, '模板内容不符合要求：不能为空或过长，不能带数量、价格、金额', 422)
  }
}

function requireConfigurer(): void {
  const s = readMockSession()
  if (!s.loggedIn) throw mockError(1101, NOT_LOGGED_IN)
  if (s.portal !== 'admin') throw mockError(1102, FORBIDDEN)
}

function target(eventCode: string, channel: string): { def: EventDef; channel: NotifyChannelCode } {
  const def = EVENTS.find((e) => e.eventCode === eventCode)
  if (!def || !CHANNELS.includes(channel as NotifyChannelCode)) throw mockError(3501, '没有这个通知事件或通道', 404)
  if (!applicable(def, channel as NotifyChannelCode)) throw mockError(3502, '这个通知事件的这个通道不能这样配置', 409)
  return { def, channel: channel as NotifyChannelCode }
}

function requireVersion(eventCode: string, channel: string, expected: number): void {
  const current = saved.get(keyOf(eventCode, channel))?.version ?? 0
  if (current !== expected) throw mockError(3505, '模板已经被别人修改，请刷新后再改', 409)
}

// ---------------------------------------------------------------- 站内信

interface StoredMessage extends NotifyInboxMessage {
  portal: Portal
}

let messages: StoredMessage[] | undefined

function seedMessages(): StoredMessage[] {
  const mill = proto<Record<Portal, { org: string }>>('STP.PORTALS').upstream.org
  const at = (daysAgo: number, time: string): { id: string; createdAt: string } => {
    const d = new Date(Date.now() - daysAgo * 86_400_000)
    const day = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
    return { id: day.replaceAll('-', ''), createdAt: `${day}T${time}+08:00` }
  }
  const make = (portal: Portal, seq: number, daysAgo: number, time: string, eventCode: string, level: NotifyLevelCode, title: string, body: string, linkPage: string, read: boolean): StoredMessage => {
    const t = at(daysAgo, time)
    const message: StoredMessage = { portal, messageId: `${t.id}-${7_300_000_000_000_000 + seq}`, eventCode, level, title, body, linkPage, read, createdAt: t.createdAt }
    if (read) message.readAt = t.createdAt
    return message
  }
  return [
    make('upstream', 1, 0, '09:12:00', 'UP_RENEWAL_REMINDER', 'WARN', '订阅即将到期，请及时续费', '贵司的订阅还有 7 天到期。请到“订单与订阅”页面续费。', 'PG-U09', false),
    make('upstream', 2, 1, '16:40:00', 'UP_QUALIFICATION_REVIEW_RESULT', 'INFO', '厂家资格审核结果：通过', '贵司的厂家资格申请有了审核结果：通过。请到“厂家资格认证”页面查看。', 'PG-U10', false),
    make('upstream', 3, 6, '10:05:00', 'UP_QUALIFICATION_REVIEW_RESULT', 'INFO', '厂家资格审核结果：要求补充', '贵司的厂家资格申请有了审核结果：要求补充。请到“厂家资格认证”页面查看。', 'PG-U10', true),
    make('downstream', 4, 0, '08:30:00', 'DN_REFERRAL_CONFIRM_REQUEST', 'INFO', '有带动关系等待确认', `${mill}向贵司发出了带动关系的确认请求。请到“带动关系与报送达标”页面处理。`, 'PG-D12', false),
    make('downstream', 5, 3, '14:20:00', 'DN_ADMISSION_REVIEW_RESULT', 'INFO', '准入审核结果：通过', '贵司的准入审核有了结果：通过。请到“工作台”页面查看。', 'PG-D01', true),
    make('admin', 6, 0, '11:02:00', 'OP_PENDING_REVIEW', 'INFO', '有新的资格初审待审核', '有新的资格初审申请等待审核。请到“运营工作台”的待办事项处理。', 'PG-O01', false),
    make('admin', 7, 0, '09:48:00', 'OP_PENDING_REVIEW', 'INFO', '有新的准入待审核', '有新的准入申请等待审核。请到“运营工作台”的待办事项处理。', 'PG-O01', false),
    make('admin', 8, 2, '17:15:00', 'OP_PENDING_REVIEW', 'INFO', '有新的上架待审核', '有新的上架申请等待审核。请到“运营工作台”的待办事项处理。', 'PG-O01', true),
  ]
}

/** 当前 mock 身份自己的站内信，新的在前 */
function mine(): StoredMessage[] {
  const s = readMockSession()
  if (!s.loggedIn) throw mockError(1101, NOT_LOGGED_IN)
  messages ??= seedMessages()
  return messages.filter((m) => m.portal === s.portal).sort((a, b) => (a.messageId < b.messageId ? 1 : -1))
}

function view(m: StoredMessage): NotifyInboxMessage {
  const { portal: _portal, ...message } = m
  return message
}

const MESSAGE_ID = /^\d{8}-[1-9]\d{0,18}$/

/** 把 mock 的通知数据恢复成初始的样子（测试用） */
export function resetNotifyMocks(): void {
  saved.clear()
  messages = undefined
}

export function notifyMocks(mocks: MockRegistry<OperationTypes>): void {
  const asAdmin = (): void => void writeMockSession({ loggedIn: true, portal: 'admin' })
  const asUpstream = (): void => void writeMockSession({ loggedIn: true, portal: 'upstream' })
  const loggedOut = (): void => void writeMockSession({ loggedIn: false })

  mocks.define('listNotifyEvents', {
    handler() {
      requireConfigurer()
      return { events: EVENTS.map(eventOf) }
    },
    examples: [
      { name: '运营人员看通知事件和模板', before: asAdmin },
      { name: '上游厂家端的人看不了', before: asUpstream, error: 1102 },
      { name: '没有登录', before: loggedOut, error: 1101 },
    ],
  })

  mocks.define('saveNotifyTemplate', {
    handler({ params, body }) {
      requireConfigurer()
      const { def, channel } = target(params.eventCode, params.channel)
      const title = body.title ?? ''
      const text = body.body ?? ''
      const code = body.channelTemplateCode ?? ''
      if (channel === 'INBOX') {
        if (!body.enabled || code) throw mockError(3502, '这个通知事件的这个通道不能这样配置', 409)
        checkTemplate(def, title, 120)
        checkTemplate(def, text, 1000)
      } else {
        if (title || text) throw mockError(3502, '这个通知事件的这个通道不能这样配置', 409)
        const codeOk = /^[A-Za-z0-9][A-Za-z0-9_.-]{0,63}$/.test(code)
        if (body.enabled ? !codeOk : !(code === '' || codeOk)) throw mockError(3504, '模板内容不符合要求：不能为空或过长，不能带数量、价格、金额', 422)
      }
      requireVersion(def.eventCode, channel, body.expectedVersion)
      saved.set(keyOf(def.eventCode, channel), { enabled: body.enabled, title, body: text, channelTemplateCode: code, version: body.expectedVersion + 1, updatedAt: new Date().toISOString() })
      return settingOf(def, channel)
    },
    examples: [
      { name: '改站内信的标题和正文', params: { eventCode: 'UP_QUALIFICATION_REVIEW_RESULT', channel: 'INBOX' }, body: { enabled: true, title: '资格审核有结果了', body: '审核结果：{result}。', expectedVersion: 0 }, before: () => { resetNotifyMocks(); asAdmin() } },
      { name: '打开短信并填模板编码', params: { eventCode: 'UP_RENEWAL_REMINDER', channel: 'SMS' }, body: { enabled: true, channelTemplateCode: 'SDP_RENEWAL', expectedVersion: 0 }, before: () => { resetNotifyMocks(); asAdmin() } },
      { name: '模板里写了数量', params: { eventCode: 'UP_QUALIFICATION_REVIEW_RESULT', channel: 'INBOX' }, body: { enabled: true, title: '审核结果', body: '本月销量 5000 吨', expectedVersion: 0 }, before: () => { resetNotifyMocks(); asAdmin() }, error: 3504 },
      { name: '模板里用了没有登记的变量', params: { eventCode: 'UP_QUALIFICATION_REVIEW_RESULT', channel: 'INBOX' }, body: { enabled: true, title: '审核结果', body: '原因：{reason}', expectedVersion: 0 }, before: () => { resetNotifyMocks(); asAdmin() }, error: 3503 },
      { name: '想关掉站内信', params: { eventCode: 'UP_QUALIFICATION_REVIEW_RESULT', channel: 'INBOX' }, body: { enabled: false, title: '审核结果', body: '结果：{result}', expectedVersion: 0 }, before: () => { resetNotifyMocks(); asAdmin() }, error: 3502 },
      { name: '版本号不是最新的', params: { eventCode: 'UP_QUALIFICATION_REVIEW_RESULT', channel: 'INBOX' }, body: { enabled: true, title: '审核结果', body: '结果：{result}', expectedVersion: 3 }, before: () => { resetNotifyMocks(); asAdmin() }, error: 3505 },
      { name: '没有这个事件', params: { eventCode: 'NO_SUCH_EVENT', channel: 'INBOX' }, body: { enabled: true, title: '标题', body: '正文', expectedVersion: 0 }, before: asAdmin, error: 3501 },
      { name: '下游钢贸端的人改不了', params: { eventCode: 'UP_QUALIFICATION_REVIEW_RESULT', channel: 'INBOX' }, body: { enabled: true, title: '标题', body: '正文', expectedVersion: 0 }, before: () => void writeMockSession({ loggedIn: true, portal: 'downstream' }), error: 1102 },
    ],
  })

  mocks.define('resetNotifyTemplate', {
    handler({ params, body }) {
      requireConfigurer()
      const { def, channel } = target(params.eventCode, params.channel)
      requireVersion(def.eventCode, channel, body.expectedVersion)
      saved.delete(keyOf(def.eventCode, channel))
      return settingOf(def, channel)
    },
    examples: [
      { name: '没改过的恢复默认', params: { eventCode: 'OP_PENDING_REVIEW', channel: 'INBOX' }, body: { expectedVersion: 0 }, before: () => { resetNotifyMocks(); asAdmin() } },
      { name: '邀请短信恢复默认', params: { eventCode: 'DN_INVITE_SMS', channel: 'SMS' }, body: { expectedVersion: 0 }, before: () => { resetNotifyMocks(); asAdmin() } },
      { name: '邀请短信没有站内信', params: { eventCode: 'DN_INVITE_SMS', channel: 'INBOX' }, body: { expectedVersion: 0 }, before: asAdmin, error: 3502 },
      { name: '没有登录', params: { eventCode: 'OP_PENDING_REVIEW', channel: 'INBOX' }, body: { expectedVersion: 0 }, before: loggedOut, error: 1101 },
    ],
  })

  mocks.define('listNotifyInbox', {
    handler({ params }) {
      const limit = params.limit ?? 20
      if (!Number.isInteger(limit) || limit < 1 || limit > 100) throw mockError(2003, '请求参数格式不正确：limit')
      let rows = mine()
      if (params.unreadOnly) rows = rows.filter((m) => !m.read)
      if (params.cursor) {
        const from = rows.findIndex((m) => m.messageId === params.cursor)
        if (from < 0) throw mockError(2003, '请求参数格式不正确：cursor')
        rows = rows.slice(from + 1)
      }
      const items = rows.slice(0, limit).map(view)
      return rows.length > limit ? { items, nextCursor: items[items.length - 1].messageId } : { items }
    },
    examples: [
      { name: '示例厂家的站内信', before: () => { resetNotifyMocks(); asUpstream() } },
      { name: '一页两条，有下一页', params: { limit: 2 }, before: () => { resetNotifyMocks(); asUpstream() } },
      { name: '运营人员只看未读', params: { unreadOnly: true }, before: () => { resetNotifyMocks(); asAdmin() } },
      { name: '一页的条数超出范围', params: { limit: 500 }, before: asUpstream, error: 2003 },
      { name: '没有登录', before: loggedOut, error: 1101 },
    ],
  })

  mocks.define('getNotifyInboxUnreadCount', {
    handler() {
      return { count: Math.min(mine().filter((m) => !m.read).length, 999), more: false }
    },
    examples: [
      { name: '示例厂家的未读数', before: () => { resetNotifyMocks(); asUpstream() } },
      { name: '没有登录', before: loggedOut, error: 1101 },
    ],
  })

  mocks.define('markNotifyInboxRead', {
    handler({ body }) {
      const own = mine()
      if (!Array.isArray(body.messageIds) || body.messageIds.length < 1 || body.messageIds.length > 100 || body.messageIds.some((id) => !MESSAGE_ID.test(id))) {
        throw mockError(2003, '请求参数格式不正确：messageIds')
      }
      let updated = 0
      for (const m of own) {
        if (!m.read && body.messageIds.includes(m.messageId)) {
          m.read = true
          m.readAt = new Date().toISOString()
          updated++
        }
      }
      return { updated }
    },
    examples: [
      { name: '标一条不存在的消息，不报错', body: { messageIds: ['20261129-7300000000000999'] }, before: () => { resetNotifyMocks(); asUpstream() } },
      { name: '消息标识的写法不对', body: { messageIds: ['abc'] }, before: asUpstream, error: 2003 },
      { name: '没有登录', body: { messageIds: ['20261129-7300000000000001'] }, before: loggedOut, error: 1101 },
    ],
  })

  mocks.define('markAllNotifyInboxRead', {
    handler() {
      let updated = 0
      for (const m of mine()) {
        if (!m.read) {
          m.read = true
          m.readAt = new Date().toISOString()
          updated++
        }
      }
      return { updated }
    },
    examples: [
      { name: '示例厂家全部标已读', before: () => { resetNotifyMocks(); asUpstream() } },
      { name: '没有登录', before: loggedOut, error: 1101 },
    ],
  })
}
