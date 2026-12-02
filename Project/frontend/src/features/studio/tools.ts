// 文件职责：创作工作空间 AI 工具的元数据定义。
// 主要内容：导出 studioTools 常量数组（文案、详情图、爆款复刻、抠图、去水印、精修六个工具的 key/标题/图标/描述）、StudioTool 类型与 toolPath 路由路径函数。
import { Camera, Eraser, Images, PenLine, Scissors, WandSparkles } from 'lucide-vue-next'

export const studioTools = [
  { key: 'copy', title: '宣传文案', icon: PenLine, description: '上传商品物料，根据商品事实与平台风格撰写文案。' },
  { key: 'details', title: '商品详情图', icon: Images, description: '从一张商品图开始，分析卖点，规划主图与详情图。' },
  { key: 'remix', title: '爆款复刻', icon: Camera, description: '导入爆款链接或上传参考图，用自己的商品复刻主图与详情图。' },
  { key: 'cutout', title: '一键抠图', icon: Scissors, description: '提取商品主体，导出透明背景 PNG 或纯白底图。' },
  { key: 'watermark', title: '去除水印', icon: Eraser, description: '自动识别水印与 LOGO，擦除并用周围纹理补全。' },
  { key: 'retouch', title: '产品精修', icon: WandSparkles, description: '修整锈迹与表面损伤，呈现干净的产品质感。' },
] as const
export type StudioTool = typeof studioTools[number]
export const toolPath = (tool: StudioTool) => '/generation/' + tool.key
