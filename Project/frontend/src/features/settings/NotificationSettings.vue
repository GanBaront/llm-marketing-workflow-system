<script setup lang="ts">
import { onMounted,ref } from 'vue'
import { ElMessage } from 'element-plus'
import { http } from '../../shared/api/http'
import { pref,errorText } from './preferences'
import { types } from './noticeTypes'
const muted=ref<string[]>([]),busy=ref(true)
async function load(){
  try{muted.value=(await http.get('/v1/notifications')).data.muted;busy.value=false}
  catch(e){ElMessage.error(errorText(e))}
}
async function toggle(kind:string){
  busy.value=true
  try{
    await http.put('/v1/notifications/preference',{kind,muted:!muted.value.includes(kind)})
    await load()
  }catch(e){ElMessage.error(errorText(e));await load()}
}
onMounted(load)
</script>
<template>
<label class="line">重要消息弹窗<input v-model="pref.popups" type="checkbox"></label>
<label class="line">免打扰时段<input type="checkbox" v-model="pref.quiet"></label>
<div v-if="pref.quiet" class="line"><input aria-label="开始时间" type="time" v-model="pref.from">至<input aria-label="结束时间" type="time" v-model="pref.until"></div>
<p>免打扰按设备本地时间生效，期间消息仍会进入铃铛。起止时间相同时全天静音。</p>
<h3>接收的消息类型</h3>
<div class="notices"><label v-for="(name,key) in types" :key="key" class="line">{{name}}<input type="checkbox" :disabled="busy" :checked="!muted.includes(key)" @change="toggle(key)"></label></div>
</template>
