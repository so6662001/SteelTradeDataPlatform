/* 测试里读契约、造“故意写错的契约”的小工具。 */
import { FIXTURE_SET, MAIN_SET } from '../../scripts/contract/config.mjs'
import { lintContract } from '../../scripts/contract/lint.mjs'
import { loadContracts, parseContract } from '../../scripts/contract/load.mjs'

export { FIXTURE_SET, MAIN_SET }

/* eslint-disable-next-line @typescript-eslint/no-explicit-any -- 契约是一棵任意形状的树，测试里要随手改它 */
export type Doc = any

export const mainContracts = () => loadContracts(MAIN_SET.dir).contracts
export const fixtureContracts = () => loadContracts(FIXTURE_SET.dir).contracts

/** 一份写对了的最小契约：一个带查询参数的列表、一个带路径参数和请求体的提交 */
export const GOOD = `
openapi: 3.1.0
info:
  title: sdp-biz-api
  version: 0.1.0
paths:
  /api/biz/things:
    get:
      operationId: listThings
      summary: 列表
      parameters:
        - name: keyword
          in: query
          schema:
            type: string
        - name: page
          in: query
          required: true
          schema:
            type: integer
            format: int32
      responses:
        '200':
          description: 成功
          content:
            application/json:
              schema:
                $ref: '#/components/schemas/ThingListResponse'
        '401':
          description: 没有登录
          content:
            application/json:
              schema:
                $ref: '#/components/schemas/ErrorResponse'
  /api/biz/things/{thingId}:
    post:
      operationId: updateThing
      summary: 修改
      parameters:
        - name: thingId
          in: path
          required: true
          schema:
            type: string
      requestBody:
        required: true
        content:
          application/json:
            schema:
              $ref: '#/components/schemas/ThingUpdate'
      responses:
        '200':
          description: 成功
          content:
            application/json:
              schema:
                $ref: '#/components/schemas/ThingResponse'
components:
  schemas:
    Thing:
      type: object
      required: [thingId, name]
      properties:
        thingId:
          type: string
        name:
          type: string
        weight:
          type: [number, 'null']
    ThingUpdate:
      type: object
      required: [name]
      properties:
        name:
          type: string
        parts:
          type: array
          items:
            type: object
            properties:
              partName:
                type: string
    ThingListResponse:
      type: object
      required: [code, message, requestId, data]
      properties:
        code:
          type: integer
          format: int32
        message:
          type: string
        requestId:
          type: string
        data:
          type: array
          items:
            $ref: '#/components/schemas/Thing'
    ThingResponse:
      type: object
      required: [code, message, requestId, data]
      properties:
        code:
          type: integer
          format: int32
        message:
          type: string
        requestId:
          type: string
        data:
          $ref: '#/components/schemas/Thing'
    ErrorResponse:
      type: object
      required: [code, message, requestId]
      properties:
        code:
          type: integer
          format: int32
        message:
          type: string
        requestId:
          type: string
        data:
          type: 'null'
`

export const APPS = MAIN_SET.apps

/** 把写对了的契约改一处（改文本，或者改解析出来的内容），返回检查结果 */
export function lintWith(change: { text?: (yaml: string) => string; doc?: (doc: Doc) => void; app?: string } = {}) {
  const app = change.app ?? 'sdp-biz-api'
  const contract = parseContract(change.text ? change.text(GOOD) : GOOD, app, `contracts/openapi/${app}.yaml`)
  if (change.doc && contract.doc) change.doc(contract.doc)
  return lintContract(contract, APPS)
}

/** 检查结果里各条问题属于哪条规则（去重、排序） */
export function rulesOf(result: { problems: { rule: string }[] }): string[] {
  return Array.from(new Set(result.problems.map((p) => p.rule))).sort()
}
