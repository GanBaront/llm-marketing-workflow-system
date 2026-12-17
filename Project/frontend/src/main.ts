// 文件职责：前端应用入口，创建 Vue 应用并挂载到页面。
// 主要内容：注册 Pinia 状态管理与路由，按需异步注册 Element Plus 组件，最后挂载根组件 App.vue。
import { createApp, defineAsyncComponent, type Component } from 'vue'
import { createPinia } from 'pinia'
import 'element-plus/dist/index.css'
import './styles/index.scss'
import App from './App.vue'
import router from './app/router'

const app = createApp(App)
app.use(createPinia()).use(router)
const elementComponents: Record<string, () => Promise<Component>> = {
  ElAlert: () => import('element-plus/es/components/alert/index').then((module) => module.default),
  ElAutocomplete: () => import('element-plus/es/components/autocomplete/index').then((module) => module.default),
  ElButton: () => import('element-plus/es/components/button/index').then((module) => module.default),
  ElCard: () => import('element-plus/es/components/card/index').then((module) => module.default),
  ElCheckbox: () => import('element-plus/es/components/checkbox/index').then((module) => module.default),
  ElDatePicker: () => import('element-plus/es/components/date-picker/index').then((module) => module.default),
  ElDialog: () => import('element-plus/es/components/dialog/index').then((module) => module.default),
  ElDivider: () => import('element-plus/es/components/divider/index').then((module) => module.default),
  ElDrawer: () => import('element-plus/es/components/drawer/index').then((module) => module.default),
  ElEmpty: () => import('element-plus/es/components/empty/index').then((module) => module.default),
  ElForm: () => import('element-plus/es/components/form/index').then((module) => module.default),
  ElFormItem: () => import('element-plus/es/components/form/index').then((module) => module.ElFormItem),
  ElIcon: () => import('element-plus/es/components/icon/index').then((module) => module.default),
  ElInput: () => import('element-plus/es/components/input/index').then((module) => module.default),
  ElOption: () => import('element-plus/es/components/select/index').then((module) => module.ElOption),
  ElPagination: () => import('element-plus/es/components/pagination/index').then((module) => module.default),
  ElProgress: () => import('element-plus/es/components/progress/index').then((module) => module.default),
  ElSelect: () => import('element-plus/es/components/select/index').then((module) => module.default),
  ElSkeleton: () => import('element-plus/es/components/skeleton/index').then((module) => module.default),
  ElStep: () => import('element-plus/es/components/steps/index').then((module) => module.ElStep),
  ElSteps: () => import('element-plus/es/components/steps/index').then((module) => module.ElSteps),
  ElSwitch: () => import('element-plus/es/components/switch/index').then((module) => module.default),
  ElTable: () => import('element-plus/es/components/table/index').then((module) => module.default),
  ElTableColumn: () => import('element-plus/es/components/table/index').then((module) => module.ElTableColumn),
  ElTag: () => import('element-plus/es/components/tag/index').then((module) => module.default),
}
Object.entries(elementComponents).forEach(([name, loader]) => {
  app.component(name, defineAsyncComponent(loader))
})
// 历史页面可能缓存了上次会话的成员列表或创作内容，恢复时重新校验。
window.addEventListener('pageshow', event => { if (event.persisted) window.location.reload() })
app.mount('#app')
