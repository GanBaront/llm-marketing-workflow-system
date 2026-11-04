# AI 生成工作台前端原型

## 代码入口

- 页面：[`GenerationWorkbench.vue`](../../frontend/src/features/generation/GenerationWorkbench.vue)
- 页面状态与轮询：[`useGenerationWorkbench.ts`](../../frontend/src/features/generation/useGenerationWorkbench.ts)
- 页面样式：[`GenerationWorkbench.scss`](../../frontend/src/features/generation/GenerationWorkbench.scss)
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
- 商品列表、生成任务创建及任务状态查询已连接 Spring Boot API。
- 商品、生成任务、候选和质量检查已连接 MySQL；仅文案模式调用 FastAPI + LangGraph 与 OpenAI 兼容模型。图像和图文协同模式暂未接入。
- 页面按 API 任务状态展示进度、结果和失败重试；未接入的生成模式不可选择，也不展示模拟生成图。
- 接口字段和演示边界见 [生成任务 API 草案](../api/generation-workbench.md)。
