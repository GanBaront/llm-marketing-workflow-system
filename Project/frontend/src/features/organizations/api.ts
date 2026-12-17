import { http } from '../../shared/api/http'

export interface Organization {
  id: string
  name: string
  roles: string[]
  departmentId?: string | null
}
export interface Preview { name: string; departmentName?: string; expiresAt: string }
export interface Department { id: string; name: string }
export interface Member {
  userId: string
  account: string
  nickname?: string
  roles: string[]
  departmentId?: string | null
}
export interface Invite {
  id: string
  departmentId?: string | null
  expiresAt: string
  maxUses: number
  usedCount: number
  revoked: boolean
  expired: boolean
}
export interface Management {
  members: Member[]
  departments: Department[]
  invites: Invite[]
  logs: { actor: string; action: string; detail: string; createdAt: string }[]
}

const path = '/v1/organizations'
const memberPath = (id: string) => path + '/members/' + encodeURIComponent(id)
const departmentPath = (id: string) => path + '/departments/' + encodeURIComponent(id)

export const organizations = {
  async list() { return (await http.get<Organization[]>(path)).data },
  async create(name: string) { return (await http.post<Organization>(path, { name })).data },
  async preview(code: string) { return (await http.post<Preview>(path + '/preview', { code })).data },
  async join(code: string) { return (await http.post<Organization>(path + '/join', { code })).data },
  async manage() { return (await http.get<Management>(path + '/manage')).data },
  async invite(departmentId: string | null, days: number, maxUses: number) {
    return (await http.post<{code: string}>(path + '/invites', { departmentId, days, maxUses })).data.code
  },
  revoke: (id: string) => http.delete(path + '/invites/' + encodeURIComponent(id)),
  department: (name: string, id?: string) =>
    id ? http.put(departmentPath(id), { name }) : http.post(path + '/departments', { name }),
  removeDepartment: (id: string) => http.delete(departmentPath(id)),
  update: (id: string, roles: string[], departmentId: string | null) =>
    http.put(memberPath(id), { roles, departmentId }),
  remove: (id: string) => http.delete(memberPath(id)),
  leave: () => http.post(path + '/leave'),
  transfer: (userId: string) => http.post(path + '/transfer', { userId }),
  dissolve: (name: string) => http.post(path + '/dissolve', { name }),
}

export function departmentName(departments: Department[], id?: string | null) {
  return departments.find(dept => dept.id === id)?.name ?? '未分配部门'
}
