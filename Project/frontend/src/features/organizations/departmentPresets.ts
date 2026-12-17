import { roleTitles } from '../../shared/workspace'
import type { Department } from './api'

export const departmentPresets: Record<string, string> = {
  OWNER: '总经理办公室',
  ADMIN: '综合管理部',
  CATALOG: '商品管理部',
  CREATOR: '内容创作部',
  REVIEWER: '内容审核部',
  OPERATOR: '营销运营部',
  MEMBER: '综合事务部',
}

// 只匹配当前组织返回的部门，名称和推荐关系不参与授权。
export function suggestedDepartments(departments: Department[], roles: string[]) {
  return departments.filter(dept => roles.some(role => departmentPresets[role] === dept.name))
}

export function suggestedRole(name: string) {
  const role = Object.keys(departmentPresets).find(key => departmentPresets[key] === name)
  return role ? roleTitles[role] : ''
}
