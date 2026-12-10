<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ElImageViewer } from 'element-plus'
import { ChevronsLeftRight } from 'lucide-vue-next'

/** Before/after slider shared by the tool workbenches: the result fills the area, the original is clipped to the
 *  left of the divider, so dragging the line compares 原图 with 效果. `backdrop` chooses what shows behind the
 *  result: a transparency checkerboard (cutout), solid white (纯白底) or nothing (opaque results). */
const props = defineProps<{ original: string; result: string; backdrop?: 'checker' | 'white' | 'plain' }>()
const previewOpen = ref(false)
const split = ref(50)
const ratio = ref(0)
const area = ref<HTMLElement>()
let dragging = false

const style = computed(() => ratio.value
  ? { aspectRatio: String(ratio.value), maxWidth: `min(100%, calc(560px * ${ratio.value}))` }
  : undefined)
const clip = computed(() => `inset(0 ${100 - split.value}% 0 0)`)

function loadRatio() {
  const image = new Image()
  image.onload = () => { ratio.value = image.naturalWidth / image.naturalHeight }
  image.src = props.original
}
watch(() => props.original, value => {
  ratio.value = 0
  split.value = 50
  if (value) loadRatio()
}, { immediate: true })

/* Pointer drag moves the divider; arrow keys nudge it while the handle is focused. */
function dragStart(event: PointerEvent) {
  area.value?.setPointerCapture(event.pointerId)
  dragging = true
  dragTo(event)
}
function dragMove(event: PointerEvent) { if (dragging) dragTo(event) }
function dragTo(event: PointerEvent) {
  const rect = area.value?.getBoundingClientRect()
  if (!rect?.width) return
  split.value = Math.round(Math.min(100, Math.max(0, (event.clientX - rect.left) / rect.width * 100)))
}
function dragEnd() { dragging = false }
function nudge(delta: number) { split.value = Math.min(100, Math.max(0, split.value + delta)) }

onBeforeUnmount(() => { dragging = false })
</script>
<template>
  <div v-if="ratio" ref="area" class="compare" :class="{ checker: backdrop === 'checker', white: backdrop === 'white' }"
       :style="style" role="group" aria-label="原图与效果对比，左右拖动竖线查看"
       title="拖动对比，双击预览效果图" @dblclick="previewOpen = true"
       @pointerdown.prevent="dragStart" @pointermove="dragMove" @pointerup="dragEnd" @pointercancel="dragEnd">
    <div class="layer effect">
      <img :src="result" alt="处理后的效果" draggable="false">
    </div>
    <div class="layer source" :style="{ clipPath: clip }">
      <img :src="original" alt="原图" draggable="false">
    </div>
    <div class="divider" :style="{ left: split + '%' }">
      <button type="button" class="handle" aria-label="对比分割线，按左右方向键移动"
              @keydown.enter.prevent="previewOpen = true" @keydown.space.prevent="previewOpen = true"
              @keydown.left.prevent="nudge(-4)" @keydown.right.prevent="nudge(4)">
        <ChevronsLeftRight :size="16"/>
      </button>
    </div>
    <span class="badge">原图</span>
    <span class="badge effect">效果</span>
  </div>
  <ElImageViewer v-if="previewOpen" :url-list="[result]" teleported hide-on-click-modal @close="previewOpen = false" />
</template>
<style scoped>
/* width:100% is required: as a grid item with auto margins the box would size to fit-content,
   and every child is absolutely positioned, so without it the whole slider collapses to 0. */
.compare{position:relative;width:100%;margin:0 auto;overflow:hidden;border-radius:10px;touch-action:none;user-select:none;-webkit-user-select:none;cursor:ew-resize;box-shadow:0 1px 4px #29305414}
.layer{position:absolute;inset:0}
.layer img{width:100%;height:100%;object-fit:contain;display:block}
.effect{background:repeating-conic-gradient(#eeeef3 0 25%,#fff 0 50%) 0/18px 18px}
.white{background:#fff}
.white .effect{background:transparent}
.source{background:#fff}
.divider{position:absolute;top:0;bottom:0;width:2px;margin-left:-1px;background:#fff;box-shadow:0 0 0 .5px #29305433,0 0 8px #2930542e}
.handle{position:absolute;top:50%;left:50%;transform:translate(-50%,-50%);width:34px;height:34px;border:0;border-radius:50%;background:#fff;color:#3b4352;display:grid;place-items:center;box-shadow:0 1px 6px #2930544d;cursor:ew-resize;padding:0}
.handle:focus-visible{outline:2px solid #6251e9;outline-offset:2px}
.badge{position:absolute;top:10px;left:10px;z-index:1;padding:3px 10px;border-radius:999px;font-size:12px;font-weight:600;background:rgb(241 242 245 / 95%);color:#3b4352;pointer-events:none}
.badge.effect{left:auto;right:10px;background:rgb(32 35 56 / 85%);color:#fff}
</style>
