# AI 生成工作台前端原型

## 代码入口

- 页面：[`GenerationWorkbench.vue`](../../frontend/src/features/generation/GenerationWorkbench.vue)
- 后台布局：[`AppLayout.vue`](../../frontend/src/shared/layouts/AppLayout.vue)
- 路由：[`router/index.ts`](../../frontend/src/app/router/index.ts)
- 主题变量：[`_variables.scss`](../../frontend/src/styles/_variables.scss)
- 生成任务 API 草案：[generation-workbench.md](../api/generation-workbench.md)

## 本地运行

```powershell
cd Project/frontend
npm install
npm run dev
```

生产构建：`npm run build`。

## 当前范围

- 已实现 PC 优先的后台布局、窄屏适配和 AI 内容生成工作台交互原型。
- 当前商品选项和生成结果为演示内容，生成按钮模拟异步完成；尚未连接 Spring Boot API。
- `演示模式` 标识用于区分模拟结果与真实业务数据。
- 接口联调时以 [生成任务 API 草案](../api/generation-workbench.md) 为起点，并按 Spring Boot 实际响应统一调整。
