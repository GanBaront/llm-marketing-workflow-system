import { createApp } from 'vue'
import { createPinia } from 'pinia'
import {
  ElAlert, ElButton, ElCard, ElCheckbox, ElDatePicker, ElDialog, ElDivider,
  ElDrawer, ElEmpty, ElForm, ElFormItem, ElIcon, ElInput, ElOption,
  ElPagination, ElProgress, ElSelect, ElSkeleton, ElStep, ElSteps, ElSwitch,
  ElTable, ElTableColumn, ElTag,
} from 'element-plus'
import { ElMessage, ElMessageBox } from 'element-plus'
import 'element-plus/dist/index.css'
import './styles/index.scss'
import App from './App.vue'
import router from './app/router'

const app = createApp(App)
app.use(createPinia()).use(router)
;[ElAlert, ElButton, ElCard, ElCheckbox, ElDatePicker, ElDialog, ElDivider,
  ElDrawer, ElEmpty, ElForm, ElFormItem, ElIcon, ElInput, ElOption,
  ElPagination, ElProgress, ElSelect, ElSkeleton, ElStep, ElSteps, ElSwitch,
  ElTable, ElTableColumn, ElTag].forEach((component) => app.component(component.name!, component))
app.config.globalProperties.$message = ElMessage
app.config.globalProperties.$msgbox = ElMessageBox
app.mount('#app')
