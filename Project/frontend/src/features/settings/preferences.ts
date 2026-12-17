import { reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { http } from '../../shared/api/http'
import { copyPlatforms } from '../../shared/copyPlatforms'
import type { CopyTone } from '../../shared/api/generation'
import type { RemixCanvas, RemixMode } from '../../shared/api/remix'

export const colors=['#6558f5','#2476ce','#078474','#bc467c','#bb6019']
export function defaults(){
  return {
    theme:'system',accent:colors[0],motion:true,lightRail:false,fold:false,width:242,
    popups:true,quiet:false,from:'22:00',until:'08:00',
    platforms:[...copyPlatforms.slice(0,3)] as string[],tone:'FRESH_NATURAL' as CopyTone,
    prompt:'',canvas:'AUTO' as RemixCanvas,mode:'STYLE' as RemixMode,
    autosave:true,delay:350,background:'dots',snap:false,stopOnError:false,
  }
}
const empty={userId:'',account:'',nickname:'',avatar:'',registered:'',administrator:false}
export const me=reactive({...empty})
export const pref=reactive(defaults())
export const ready=ref(false), problem=ref(false), saving=ref(false), unsaved=ref(false)
export const layoutReset=ref(0)
const system=matchMedia('(prefers-color-scheme: dark)')
function apply(){
  const root=document.documentElement
  root.classList.toggle('dark',ready.value&&(pref.theme==='dark'||(pref.theme==='system'&&system.matches)))
  root.classList.toggle('still',ready.value&&!pref.motion)
  root.style.setProperty('--accent',ready.value&&colors.includes(pref.accent)?pref.accent:colors[0])
}
system.addEventListener('change',apply)
watch(()=>[ready.value,pref.motion,pref.theme,pref.accent],apply)
let seq=0
export async function loadSettings(account:string){
  const token=++seq
  ready.value=false
  problem.value=false
  unsaved.value=false
  saving.value=false
  Object.assign(me,empty,{account})
  Object.assign(pref,defaults())
  try {
    const {data}=await http.get('/v1/settings')
    if(seq!==token)return
    const {preferences,...profile}=data
    Object.assign(me,profile)
    const clean=defaults()
    for(const name of Object.keys(clean) as (keyof typeof clean)[]){
      const value=preferences?.[name]
      if(name==='platforms'){
        if(Array.isArray(value))clean.platforms=copyPlatforms.filter(p=>value.includes(p))
      }else if(typeof value===typeof clean[name])Object.assign(clean,{[name]:value})
    }
    Object.assign(pref,clean)
    ready.value=true
  } catch { if(seq===token) problem.value=true }
}
export function resetSession(){
  seq++
  ready.value=false
  Object.assign(me,empty)
  Object.assign(pref,defaults())
}
export async function persist(){
  if(!ready.value||saving.value)return
  const token=seq
  saving.value=true
  try {
    let json:string
    do {
      json=JSON.stringify(pref)
      await http.put('/v1/settings/preferences',JSON.parse(json))
      if(token!==seq)return
    }while(json!==JSON.stringify(pref))
    unsaved.value=false
  } catch {
    if(token===seq){unsaved.value=true;ElMessage.error('偏好保存失败，请重试')}
  } finally { if(token===seq)saving.value=false }
}
watch(pref,()=>{if(ready.value)void persist()},{flush:'sync'})
export function canPopup(){
  if(!pref.popups)return false
  const d=new Date(), time=String(d.getHours()).padStart(2,'0')+':'+String(d.getMinutes()).padStart(2,'0')
  return !pref.quiet || !(pref.from<pref.until?time>=pref.from&&time<pref.until:time>=pref.from||time<pref.until)
}
export function errorText(e:unknown){
  return (e as {response?:{data?:{message?:string}}})?.response?.data?.message||'操作失败，请检查服务后重试'
}
export function date(value:string){
  return value?new Date(value).toLocaleString('zh-CN',{hour12:false}):'暂无'
}
