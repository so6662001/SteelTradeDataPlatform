/* 规格写法声明的 mock（src/mock/handlers/upload-setting.ts）：返回的结构由 conformance.test.ts 按契约核对，这里只看一件事——
 * 谁能改和后端一样（业务方 2026-12-01 确认）：企业管理员、数据管理员能改，看声明时 canChange 是 true；
 * 接口对接员只能看，canChange 是 false，改是 1102；只读成员暂按看不到（OQ-261），三个接口都是 1102。
 * 页面（T-M2-23）照着 mock 做出来，换到后端不用改。 */
import { beforeEach, describe, expect, it } from 'vitest'
import type { UploadSettingSpecWritingList } from '@/api/sdp-downstream-api'
import { ROLE, type RoleCode } from '@/config/roles'
import { mocks } from '@/mock/handlers'
import { resetUploadSettingMock, setSpecWritingMockRole } from '@/mock/handlers/upload-setting'
import { writeMockSession } from '@/mock/session-state'
import { callMock } from '@/mock/transport'

const LIST = 'listDownstreamUploadSettingSpecWritings'
const LOG = 'listDownstreamUploadSettingSpecWritingChanges'
const CHANGE = 'changeDownstreamUploadSettingSpecWriting'

async function call(operationId: string, req: { params?: unknown; body?: unknown } = {}): Promise<{ status: number; code: number; data: unknown }> {
  const res = await callMock(mocks, operationId, req)
  const body = res.body as { code: number; data?: unknown }
  return { status: res.status, code: body.code, data: body.data }
}

const list = async (env: string): Promise<UploadSettingSpecWritingList> => {
  const res = await call(LIST, { params: { env } })
  expect(res.status, JSON.stringify(res)).toBe(200)
  return res.data as UploadSettingSpecWritingList
}

const change = (productIds: string[], writing: string): ReturnType<typeof call> =>
  call(CHANGE, { body: { env: 'PROD', productIds, writing } })

const logSize = async (): Promise<number> => ((await call(LOG)).data as { items: unknown[] }).items.length

function as(role: RoleCode | null): void {
  resetUploadSettingMock()
  writeMockSession({ loggedIn: true, portal: 'downstream' })
  setSpecWritingMockRole(role)
}

describe('规格写法声明的 mock：谁能改', () => {
  beforeEach(() => as(null))

  it('示例身份是企业管理员：有修改的入口，能改', async () => {
    expect((await list('PROD')).canChange).toBe(true)
    const res = await change(['700501', '700502'], 'NOMINAL')
    expect(res.status).toBe(200)
    expect((res.data as UploadSettingSpecWritingList).items.map((i) => i.writing)).toEqual(['NOMINAL', 'NOMINAL'])
  })

  it('数据管理员：有修改的入口，改了以后声明和变更记录都变', async () => {
    as(ROLE.DN_DATA)
    expect((await list('PROD')).canChange).toBe(true)
    expect((await list('SANDBOX')).canChange).toBe(true)
    const before = await logSize()

    const res = await change(['700502'], 'OUTER_DIAMETER')

    expect(res.status).toBe(200)
    expect((res.data as UploadSettingSpecWritingList).canChange).toBe(true)
    expect((await list('PROD')).items.map((i) => i.writing)).toEqual(['AUTO', 'OUTER_DIAMETER'])
    expect(await logSize()).toBe(before + 1)
  })

  it('接口对接员：看得到声明和变更记录，没有修改的入口，改是 1102，什么都没变', async () => {
    as(ROLE.DN_INTEGRATOR)
    const prod = await list('PROD')
    expect(prod.canChange).toBe(false)
    expect((await list('SANDBOX')).canChange).toBe(false)
    const before = await logSize()
    expect(before).toBeGreaterThan(0)

    const res = await change(['700501'], 'NOMINAL')

    expect([res.status, res.code]).toEqual([403, 1102])
    expect(await list('PROD')).toEqual(prod)
    expect(await logSize()).toBe(before)
  })

  it('只读成员：三个接口都是 1102（暂按看不到，OQ-261）', async () => {
    as(ROLE.DN_READONLY)
    for (const res of [await call(LIST, { params: { env: 'PROD' } }), await call(LOG), await change(['700501'], 'NOMINAL')]) {
      expect([res.status, res.code]).toEqual([403, 1102])
    }
  })

  it('换回示例数据以后，角色也换回会话里的', async () => {
    as(ROLE.DN_INTEGRATOR)
    resetUploadSettingMock()
    expect((await list('PROD')).canChange).toBe(true)
  })
})
