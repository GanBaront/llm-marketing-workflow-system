import { http } from '../../shared/api/http'
import type { Board } from './model'
export interface Summary { editable:boolean; id:string; name:string; updatedAt:string }
export interface Project { editable:boolean; id:string; name:string; revision:number; board:Board }
const base='/v1/creative-projects'
export const projects = {
  async remove(id:string) { await http.delete(base+'/'+encodeURIComponent(id)) },
  async list() { return (await http.get<Summary[]>(base)).data },
  async create(name:string) { return (await http.post<Project>(base,{name})).data },
  async get(id:string) { return (await http.get<Project>(base+'/'+encodeURIComponent(id))).data },
  async saveResult(project:Project,runId:string) {
    const {data}=await http.post<number>(base+'/'+encodeURIComponent(project.id)+'/runs/'+encodeURIComponent(runId)+'/save',{revision:project.revision})
    project.revision=data
  },
  async save(project:Project,board:Board) {
    await http.put(base+'/'+encodeURIComponent(project.id),{revision:project.revision,board})
    project.revision++
  },
}
export function message(e:unknown) {
  return (e as {response?:{data?:{message?:string}}})?.response?.data?.message || (e instanceof Error ? e.message : '请求失败')
}
