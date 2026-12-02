// 文件职责：环境变量类型声明，补充 Vite 注入的自定义 env 字段类型。
/// <reference types="vite/client" />

interface ImportMetaEnv {
  readonly VITE_AUTH_REGISTRATION_ENABLED?: string
}
