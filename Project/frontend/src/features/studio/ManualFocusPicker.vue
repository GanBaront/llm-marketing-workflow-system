<script setup lang="ts">
import { computed, ref } from 'vue'
import { Maximize, Scan } from 'lucide-vue-next'
import type { ImageFocus } from '../../shared/api/generation'

const props = defineProps<{ src: string; focus?: ImageFocus | null; subject?: string; disabled: boolean }>()
const emit = defineEmits<{ whole: []; select: [focus: ImageFocus] }>()
const dialog = ref<HTMLDialogElement>()
const box = ref<number[]>([])
const description = ref('')
const loaded = ref(false)
const failed = ref(false)
const valid = computed(() => box.value.length === 4 && box.value[2] - box.value[0] >= 60 && box.value[3] - box.value[1] >= 60)
let drag: { id: number; x: number; y: number } | undefined

function open() {
  box.value = props.focus?.box.slice() ?? []
  description.value = props.focus?.subject ?? props.subject ?? ''
  drag = undefined
  dialog.value?.showModal()
}
function position(event: PointerEvent) {
  const bounds = (event.currentTarget as HTMLElement).getBoundingClientRect()
  const normalize = (v: number) => Math.round(1000 * Math.max(0, Math.min(1, v)))
  return [normalize((event.clientX - bounds.left) / bounds.width), normalize((event.clientY - bounds.top) / bounds.height)]
}
function start(event: PointerEvent) {
  if (!loaded.value || drag || event.button !== 0) return
  const [x, y] = position(event)
  drag = { id: event.pointerId, x, y }
  ;(event.currentTarget as HTMLElement).setPointerCapture(event.pointerId)
  update(event)
}
function update(event: PointerEvent) {
  if (drag?.id !== event.pointerId) return
  const [x, y] = position(event)
  box.value = [Math.min(x, drag.x), Math.min(y, drag.y), Math.max(x, drag.x), Math.max(y, drag.y)]
}
function finish(event: PointerEvent) {
  if (drag?.id !== event.pointerId) return
  update(event)
  drag = undefined
}
function confirm() {
  if (!valid.value || !description.value.trim() || !loaded.value || props.disabled) return
  emit('select', { box: box.value.slice(), subject: description.value.trim() })
  dialog.value?.close()
}
</script>

<template>
  <div class="actions">
    <button type="button" class="whole" :disabled="disabled || !focus" @click="emit('whole')">
      <Maximize :size="15" />{{ focus ? '改用整张原图' : '已使用整张原图' }}
    </button>
    <button type="button" :disabled="disabled" @click="open"><Scan :size="16" />手动框选</button>
  </div>
  <dialog ref="dialog" aria-label="手动框选特写部位">
    <h3>手动框选特写部位</h3>
    <p>在原图上拖出选区。重新拖动可以重画。</p>
    <div class="stage">
      <div class="surface" @pointerdown="start" @pointermove="update" @pointerup="finish" @pointercancel="drag = undefined">
        <img :src="src" alt="用于框选的商品原图" draggable="false" @load="loaded = true; failed = false" @error="failed = true; loaded = false">
        <span v-if="box.length" class="selection" :style="{left: box[0]/10+'%', top: box[1]/10+'%', width: (box[2]-box[0])/10+'%', height: (box[3]-box[1])/10+'%'}" />
      </div>
    </div>
    <p v-if="failed" role="alert">原图加载失败。</p>
    <p v-else-if="box.length && !valid" role="status">选区太小，请扩大选区。</p>
    <label>特写部位描述<input v-model="description" maxlength="40" placeholder="例如：耳机收纳盒底部的充电口"></label>
    <div class="actions footer">
      <button type="button" @click="dialog?.close()">取消</button>
      <button type="button" class="whole" :disabled="disabled || !valid || !loaded || !description.trim()" @click="confirm">使用选区</button>
    </div>
  </dialog>
</template>

<style scoped>
.actions{display:flex;gap:8px;flex-wrap:wrap}
button{display:inline-flex;align-items:center;justify-content:center;gap:6px;border:1px solid #7668d9;background:white;color:#4939af;border-radius:7px;padding:7px 12px;font:inherit;font-weight:600;cursor:pointer}
button.whole{background:#5746c8;color:white;border-color:#5746c8}
button:disabled{opacity:.55;cursor:default}
dialog{box-sizing:border-box;width:min(620px,94vw);max-height:92vh;overflow:auto;padding:20px;border:1px solid #d6d9e5;border-radius:12px;color:#25263d}
dialog::backdrop{background:#17182888}
h3,p{margin:0 0 10px}
p{font-size:14px;color:#555d72}
.stage{display:grid;place-items:center;background:#f1f2f6;margin-bottom:12px}
.surface{position:relative;line-height:0;touch-action:none;user-select:none;cursor:crosshair}
img{display:block;max-width:100%;max-height:52vh;pointer-events:none}
.selection{position:absolute;box-sizing:border-box;border:2px solid white;outline:2px solid #5849c9;background:#6051c733;pointer-events:none}
label{display:grid;gap:6px;font-weight:600}
input{padding:9px;border:1px solid #bfc4d7;border-radius:6px;font:inherit}
.footer{justify-content:flex-end;margin-top:14px}
</style>
