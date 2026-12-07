<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'

const props = defineProps<{ src: string; box: number[] }>()
const WIDTH = 96
const HEIGHT = 128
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
    const left = x1 * w / 1000, top = y1 * h / 1000
    const cw = (x2 - x1) * w / 1000, ch = (y2 - y1) * h / 1000
    const scale = Math.min(WIDTH / cw, HEIGHT / ch) * (window.devicePixelRatio || 1)
    const element = canvas.value
    element.width = Math.max(1, Math.round(cw * scale))
    element.height = Math.max(1, Math.round(ch * scale))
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
.focus-crop{display:block;flex:none;width:96px;height:auto;max-height:128px;border-radius:6px;border:1px solid #cfd4e3;background:#f1f2f5;object-fit:contain}
.failed{display:grid;place-items:center;font-size:11px;color:#8a93a3;text-align:center;padding:6px}
</style>
