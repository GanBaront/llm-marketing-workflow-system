import { inject, provide, reactive, watch, type Ref, type InjectionKey } from 'vue'
import { useRoute, type RouteLocationNormalizedLoaded } from 'vue-router'

const runningKey: InjectionKey<Set<string>> = Symbol('runningWorkbenches')

export function workbenchKey(route: RouteLocationNormalizedLoaded) {
  if (route.meta.section !== 'AI 内容生成') return ''
  const path = route.name === 'generation' ? '/generation/copy' : route.path
  const campaign = route.query.campaignId
  return campaign ? path + '?campaignId=' + encodeURIComponent(String(campaign)) : path
}

export function provideRunningWorkbenches() {
  const running = reactive(new Set<string>())
  provide(runningKey, running)
  return running
}

export function retainWhileGenerating(busy: Ref<boolean>) {
  const running = inject(runningKey)
  const key = workbenchKey(useRoute())
  watch(busy, active => {
    if (active) running?.add(key)
    else running?.delete(key)
  }, { immediate: true, flush: 'sync' })
}
