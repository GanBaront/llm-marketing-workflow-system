<script setup lang="ts">
import { RefreshCw } from 'lucide-vue-next'

defineProps<{ src: string }>()
</script>

<template>
  <div class="busy-photo" aria-hidden="true">
    <img :src="src" alt="">
    <span class="busy-overlay"><RefreshCw :size="30" /></span>
  </div>
</template>

<style scoped>
.busy-photo { position: relative; width: fit-content; margin-inline: auto; max-width: 100%; overflow: hidden; border-radius: 8px; }
.busy-photo img { display: block; max-width: 100%; max-height: 520px; filter: blur(8px); transform: scale(1.05); }
.busy-overlay { position: absolute; inset: 0; display: grid; place-items: center; color: white; background: #20233630; }
.busy-overlay svg { animation: rotate 1s linear infinite; box-sizing: content-box; padding: 10px; border-radius: 50%; background: #23243899; }
@keyframes rotate { to { transform: rotate(360deg); } }
</style>
