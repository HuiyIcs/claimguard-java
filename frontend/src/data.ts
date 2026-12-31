import { ElMessage } from 'element-plus'
import {
  Utensils,
  Plane,
  BedDouble,
  Handshake,
  Laptop,
  ShoppingBag,
  Paperclip,
  Package,
} from 'lucide-vue-next'
export const cats = {
  office_supply: ['办公用品', Paperclip],
  meal: ['工作餐', Utensils],
  transport: ['差旅交通', Plane],
  hotel: ['差旅住宿', BedDouble],
  client_entertainment: ['客户招待', Handshake],
  it_equipment: ['IT 设备', Laptop],
  personal: ['个人消费', ShoppingBag],
  other: ['其他费用', Package],
} as const
export const labels: Record<string, string> = {
  received: '待审核',
  pending_human_review: '待人工复核',
  needs_info: '待补件',
  auto_approved: '自动通过',
  approved: '已通过',
  rejected: '已驳回',
  withdrawn: '已撤回',
}
export const roleNames = {
  FINANCE: '财务审核',
  EMPLOYEE: '员工报销',
  MANAGER: '部门主管',
  DIRECTOR: '财务负责人',
  ADMIN: '系统管理',
}
export type Role = keyof typeof roleNames
export type User = {
  id: string
  username: string
  name: string
  role: Role
  department: string
  active: boolean
  revision: number
}
export type Item = {
  item_id: string
  category: keyof typeof cats
  amount: number | null
  vendor: string
  expense_date: string
  description: string
  business_purpose?: string
  receipt_id?: string
  attendees?: number
  nights?: number
  travel_class?: string
  picture?: string
  client_name?: string
}
export type Claim = {
  claim_id: string
  employee_id: string
  department: string
  submitted_date: string
  items: Item[]
  notes: string
}
export type Row = {
  reviewing: boolean
  retryable: boolean
  claim: Claim
  approval_role?: Role
  version: number
  status: string
  created_at: string
  updated_at: string
}
export type Notice = { id: number; claim_id: string; title: string; created_at: string; unread: boolean }
export type Policy = { id: string; title: string; text: string }
export type Material = {
  item_id: string
  source: 'rule' | 'model'
  field: 'receipt_id' | 'description' | 'business_purpose' | 'attendees' | 'nights' | 'client_name' | 'travel_class'
  message: string
}
export type Feedback = { comment: string; requirements: string[]; materials: Material[] }
export type EventData = {
  actor: string
  created_at: string
  event_type: string
  seq: number
  event_hash: string
  payload: {
    reviewer_role?: Role
    next_role?: Role
    decision?: string
    reason?: string
    comment?: string
    model_action?: string
    decision_source?: string
    receipt_checks?: { itemId: string; amount: string; currency: string; threshold: string; always: boolean; required: boolean; provided: boolean }[]
    policy_ids?: string[]
    to_status?: string
    action?: string
    materials?: Material[]
    findings?: { code: string; message: string; source: string }[]
  }
}
export const sum = (items: Item[]) =>
  items.reduce((v, i) => v + Math.round((Number(i.amount) || 0) * 100), 0) / 100
export const total = (r: Row) => sum(r.claim.items)
export const money = (v: number) =>
  '¥' + v.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
export const today = () => new Date().toLocaleDateString('sv-SE')
export const localTime = (s: string) =>
  new Date(s + 'Z').toLocaleString('zh-CN', {
    hour12: false,
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  })
export const title = (r: Row) => r.claim.notes || r.claim.items[0].description || r.claim.items[0].vendor
export const fail = (e: unknown) => ElMessage.error(e instanceof Error ? e.message : '操作失败，请重试')
export async function api<T>(path: string, body?: unknown, key?: string): Promise<T> {
  const headers: Record<string, string> = { 'Content-Type': 'application/json' }
  const token = sessionStorage.getItem('cg-token')
  if (token && path != '/login') headers.Authorization = 'Bearer ' + token
  if (key) headers['Idempotency-Key'] = key
  let res: Response
  try {
    res = await fetch('/api' + path, {
      method: body === undefined ? 'GET' : 'POST',
      headers,
      body: JSON.stringify(body),
    })
  } catch {
    throw new Error('无法连接服务，请检查本机后端是否启动')
  }
  if (!res.ok) {
    if (res.status === 401 && path != '/login') window.dispatchEvent(new Event('expired'))
    const errors: Record<number, string> = {
      401: path === '/login' ? '账号或密码有误' : '登录已失效，请重新登录',
      403: '该账号无权操作',
      404: '未找到这张单据',
      409: '单据状态或编号冲突，请刷新后核对',
      400: '请检查必填字段、金额和日期',
    }
    if (res.status === 400 || res.status === 409) {
      const detail = await res.json().catch(() => null)
      if (detail?.message && /[一-龥]/.test(detail.message)) throw new Error(detail.message)
    }
    throw new Error(errors[res.status] || '服务暂时不可用，请刷新后确认单据状态')
  }
  return res.json()
}
