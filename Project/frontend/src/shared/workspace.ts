import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'

export interface Workspace {
  id: string
  name: string
  userId: string
  departmentId?: string | null
  roles: string[]
  permissions: string[]
  platformAdmin: boolean
}

export const roleTitles: Record<string, string> = {
  OWNER: '组织所有者', ADMIN: '组织管理员', CATALOG: '商品资料管理员',
  CREATOR: '内容创作者', REVIEWER: '内容审核员', OPERATOR: '运营发布员', MEMBER: '普通成员',
}
export function formatRoles(roles: string[]) {
  return roles.map(role => roleTitles[role] ?? role).join('、')
}

function emptyWorkspace(): Workspace {
  return { id: 'personal', name: '个人空间', userId: '', roles: [], permissions: [], platformAdmin: false }
}
export const currentWorkspace = ref<Workspace>(emptyWorkspace())
export const isPersonal = computed(() => currentWorkspace.value.id === 'personal')
export const can = (permission: string) => currentWorkspace.value.permissions.includes(permission)
export const departmentOnly = computed(() =>
  can('manage') && !can('owner') && !!currentWorkspace.value.departmentId)

const storageKey = 'studio.workspace'
function selectedWorkspace() {
  try { return sessionStorage.getItem(storageKey) || 'personal' }
  catch { return 'personal' }
}
// 当前页面始终沿用进入时的空间，避免切换前的迟到请求写入新空间。
export let requestedWorkspace = selectedWorkspace()
export function clearWorkspace() {
  requestedWorkspace = 'personal'
  currentWorkspace.value = emptyWorkspace()
  try { sessionStorage.removeItem(storageKey) } catch { /* 浏览器已禁用存储 */ }
}

export function switchWorkspace(id: string, path = '/workspace') {
  try {
    sessionStorage.setItem(storageKey, id)
  } catch {
    if (id !== 'personal') {
      ElMessage.error('当前浏览器禁止使用会话存储，无法切换组织')
      return
    }
  }
  // 清空 KeepAlive、工作流画布和任务轮询，其他标签页的空间选择保持不变。
  window.location.replace(path)
}

const routes: Record<string, string> = {
  workspace: 'create', generation: 'create', workflows: 'workflow.read', dashboard: 'dashboard',
  tasks: 'task.read', products: 'catalog.read', brands: 'catalog.read', knowledge: 'knowledge.read',
  campaigns: 'campaign.read', materials: 'material.read',
}
export function mayVisit(path: string) {
  const page = path.split('/')[1]
  if (page === 'settings' || page === 'organizations') return true
  if (page === 'reviews') return !isPersonal.value && (can('review') || can('publish'))
  return Object.hasOwn(routes, page) && can(routes[page])
}
export function landingPage() {
  if (can('create')) return '/workspace'
  if (can('review')) return '/reviews'
  if (can('campaign.write')) return '/campaigns'
  if (can('catalog.write')) return '/products'
  return can('material.read') ? '/materials' : '/organizations'
}
