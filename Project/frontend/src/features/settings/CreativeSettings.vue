<script setup lang="ts">
import { ref } from 'vue'
import { onBeforeRouteLeave,onBeforeRouteUpdate } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { copyPlatforms } from '../../shared/copyPlatforms'
import { pref,colors,orderReset,defaults } from './preferences'
defineProps<{tab:string}>()
const themes=[['light','浅色'],['dark','深色'],['system','跟随系统']]
const tones={FRESH_NATURAL:'清新自然',PROFESSIONAL:'专业严谨',PLAYFUL:'活泼俏皮',WARM:'温暖亲切'}
const prompt=ref(pref.prompt)
async function guard(){
  if(prompt.value===pref.prompt)return true
  try{await ElMessageBox.confirm('要放弃未保存的默认提示词吗？','离开设置');return true}catch{return false}
}
onBeforeRouteLeave(guard)
onBeforeRouteUpdate(guard)
function reset(){
  const d=defaults()
  Object.assign(pref,{width:d.width,fold:false})
  orderReset.value++
}
</script>
<template>
<template v-if="tab==='appearance'">
  <h3>外观模式</h3>
  <div class="themes">
    <button v-for="[key,title] in themes" :key="key" :aria-pressed="pref.theme===key" @click="pref.theme=key">
      <i :class="key"></i>{{title}}
    </button>
  </div>
  <div class="line">主题色<div class="colors">
    <button v-for="(color,i) in colors" :key="color" :aria-label="['灵感紫','科技蓝','青绿色','玫瑰粉','琥珀色'][i]" :aria-pressed="pref.accent===color" :style="{background:color}" @click="pref.accent=color">{{pref.accent===color?'✓':''}}</button>
  </div></div>
  <label class="line">动画效果<input type="checkbox" v-model="pref.motion"></label>
  <h3>侧边栏</h3>
  <label class="line">浅色侧边栏<input type="checkbox" v-model="pref.lightRail"></label>
  <label class="line">收起侧边栏<input type="checkbox" v-model="pref.fold"></label>
  <label class="field">展开宽度 · {{pref.width}} px<input type="range" min="208" max="360" :value="pref.width" @change="pref.width=Number(($event.target as HTMLInputElement).value)"></label>
  <button class="minor" @click="reset">恢复默认宽度和菜单顺序</button>
</template>
<template v-else-if="tab==='ai'">
  <p>用于新打开的创作页面。营销活动已有的配置优先。</p>
  <h3>默认发布平台</h3>
  <div class="choices"><label v-for="p in copyPlatforms" :key="p"><input type="checkbox" v-model="pref.platforms" :value="p" :disabled="pref.platforms.length===1&&pref.platforms.includes(p)">{{p}}</label></div>
  <label class="line">默认文案风格<select v-model="pref.tone"><option v-for="(t,k) in tones" :value="k" :key="k">{{t}}</option></select></label>
  <label class="field">宣传文案默认提示词<textarea v-model="prompt" maxlength="1600" rows="4" placeholder="例如，突出使用场景，用自然简洁的口吻表达"></textarea></label>
  <button class="primary" :disabled="prompt===pref.prompt" @click="pref.prompt=prompt">保存提示词</button>
  <h3>参考样式</h3>
  <label class="line">默认图片比例<select v-model="pref.canvas"><option value="AUTO">跟随参考图</option><option value="SQUARE">正方形 1:1</option><option value="PORTRAIT">竖版 3:4</option></select></label>
  <label class="line">默认参考方式<select v-model="pref.mode"><option value="STYLE">风格参考</option><option value="FAITHFUL">布局参考</option></select></label>
</template>
<template v-else>
  <h3>保存与画布</h3>
  <label class="line">自动保存编辑<input type="checkbox" v-model="pref.autosave"></label>
  <label class="line" v-if="pref.autosave">停止编辑后保存<select v-model.number="pref.delay"><option value="350">立即（350 毫秒）</option><option value="1000">1 秒</option><option value="5000">5 秒</option></select></label>
  <p v-else>可在画布顶部手动保存。运行、离开画布等操作仍会保存必要的修改。</p>
  <label class="line">画布背景<select v-model="pref.background"><option value="dots">点阵</option><option value="grid">网格</option><option value="plain">纯色</option></select></label>
  <div class="sample" :class="pref.background"><span>提示词</span> → <span>商品图</span></div>
  <label class="line">拖动时吸附 18 px 网格<input type="checkbox" v-model="pref.snap"></label>
  <h3>运行偏好</h3>
  <label class="line">节点失败后<select v-model="pref.stopOnError"><option :value="false">仅停止依赖分支</option><option :value="true">停止启动后续节点</option></select></label>
  <p>已经提交的任务会继续运行。后续节点仍可复用有效的上游结果。</p>
</template>
</template>
