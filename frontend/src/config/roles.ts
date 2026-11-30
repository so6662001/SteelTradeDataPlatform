/* 三个端和各端的角色（PRD 01 第 3.2 节）。
 * 这 15 个角色编码是正式的，前后端共用：后端的权限点、种子账号、会话接口返回的 roles 用的都是它们。
 * 要增减角色，前后端一起改，并同步 PRD 01 第 3 节。 */

export type Portal = 'upstream' | 'downstream' | 'admin'

export const PORTAL_KEYS: readonly Portal[] = ['upstream', 'downstream', 'admin']

export const ROLE = {
  /* 上游厂家端 */
  UP_ADMIN: 'UP_ADMIN',
  UP_ANALYST: 'UP_ANALYST',
  UP_READONLY: 'UP_READONLY',
  UP_FINANCE: 'UP_FINANCE',
  UP_CHANNEL: 'UP_CHANNEL',
  /* 下游经销端 */
  DN_ADMIN: 'DN_ADMIN',
  DN_DATA: 'DN_DATA',
  DN_INTEGRATOR: 'DN_INTEGRATOR',
  DN_READONLY: 'DN_READONLY',
  /* 平台运营后台 */
  OP_OPERATOR: 'OP_OPERATOR',
  OP_MASTER: 'OP_MASTER',
  OP_QUALITY: 'OP_QUALITY',
  OP_FINANCE: 'OP_FINANCE',
  OP_AUDITOR: 'OP_AUDITOR',
  OP_SUPER: 'OP_SUPER',
} as const

export type RoleCode = (typeof ROLE)[keyof typeof ROLE]

export const ROLE_NAMES: Record<RoleCode, string> = {
  UP_ADMIN: '企业管理员',
  UP_ANALYST: '数据分析员',
  UP_READONLY: '只读成员',
  UP_FINANCE: '财务',
  UP_CHANNEL: '渠道管理员',
  DN_ADMIN: '企业管理员',
  DN_DATA: '数据管理员',
  DN_INTEGRATOR: '接口对接员',
  DN_READONLY: '只读成员',
  OP_OPERATOR: '运营',
  OP_MASTER: '主数据管理员',
  OP_QUALITY: '数据质量专员',
  OP_FINANCE: '财务',
  OP_AUDITOR: '安全审计员',
  OP_SUPER: '超级管理员',
}

export const PORTAL_ROLES: Record<Portal, readonly RoleCode[]> = {
  upstream: [ROLE.UP_ADMIN, ROLE.UP_ANALYST, ROLE.UP_READONLY, ROLE.UP_FINANCE, ROLE.UP_CHANNEL],
  downstream: [ROLE.DN_ADMIN, ROLE.DN_DATA, ROLE.DN_INTEGRATOR, ROLE.DN_READONLY],
  admin: [ROLE.OP_OPERATOR, ROLE.OP_MASTER, ROLE.OP_QUALITY, ROLE.OP_FINANCE, ROLE.OP_AUDITOR, ROLE.OP_SUPER],
}

/** 角色编码写成中文名，多个角色用顿号连接。不认识的编码原样显示 */
export function roleNames(roles: readonly string[]): string {
  return roles.map((r) => (ROLE_NAMES as Record<string, string>)[r] ?? r).join('、')
}
