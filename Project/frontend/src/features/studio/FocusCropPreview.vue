<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'

/**
 * Shows the part of the photo a close-up will be shot on, framed the way the AI service frames it: the box with a
 * little room around it, widened to the 3:4 canvas. It is a preview of the brief, not the generated image.
 */
const props = defineProps<{ src: string; box: number[] }>()
const WIDTH = 96
const HEIGHT = 128
const ASPECT = WIDTH / HEIGHT
const canvas = ref<HTMLCanvasElement | null>(null)
const failed = ref(false)
let current = 0

function draw() {
  const seq = ++current
  const image = new Image()
  image.onload = () => {
    if (seq !== current || !canvas.value) return
    const w = image.naturalWidth, h = image.naturalHeight
    const [x1, y1, x2, y2] = props.box
    const cx = (x1 + x2) * w / 2000, cy = (y1 + y2) * h / 2000
    let cw = (x2 - x1) * w / 1000 * 1.24, ch = (y2 - y1) * h / 1000 * 1.24
    if (cw / ch < ASPECT) cw = ch * ASPECT
    else ch = cw / ASPECT
    cw = Math.min(cw, w); ch = Math.min(ch, h)
    if (cw / ch < ASPECT) ch = cw / ASPECT
    else if (cw / ch > ASPECT) cw = ch * ASPECT
    const left = Math.min(Math.max(cx - cw / 2, 0), w - cw)
    const top = Math.min(Math.max(cy - ch / 2, 0), h - ch)
    const ratio = window.devicePixelRatio || 1
    const element = canvas.value
    element.width = Math.round(WIDTH * ratio)
    element.height = Math.round(HEIGHT * ratio)
    element.getContext('2d')?.drawImage(image, left, top, cw, ch, 0, 0, element.width, element.height)
    failed.value = false
  }
  image.onerror = () => { if (seq === current) failed.value = true }
  image.src = props.src
}
watch(() => [props.src, props.box.join(',')], draw)
onMounted(draw)
onBeforeUnmount(() => { current++ })
</script>
<template>
  <canvas v-show="!failed" ref="canvas" class="focus-crop" aria-label="特写局部预览" />
  <div v-if="failed" class="focus-crop failed" role="status">原图暂不可用</div>
</template>
<style scoped>
.focus-crop{display:block;flex:none;width:96px;height:128px;border-radius:6px;border:1px solid #cfd4e3;background:#f1f2f5;object-fit:cover}
.failed{display:grid;place-items:center;font-size:11px;color:#8a93a3;text-align:center;padding:6px}
</style>
