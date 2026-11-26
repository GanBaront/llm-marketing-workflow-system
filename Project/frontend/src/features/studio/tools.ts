import { Camera, Eraser, Images, PenLine, Scissors, WandSparkles } from 'lucide-vue-next'

export const studioTools = [
  { key: 'copy', title: '营销文案', icon: PenLine, description: '上传商品物料，根据商品事实与平台风格撰写文案。' },
  { key: 'details', title: '商品详情图', icon: Images, description: '从一张商品图开始，分析卖点，规划主图与详情图。' },
  { key: 'remix', title: '爆款复刻', icon: Camera, description: '以商品链接为参考，创作同品类宣传图。' },
  { key: 'cutout', title: '一键抠图', icon: Scissors, description: '提取商品主体，下载透明背景 PNG。' },
  { key: 'watermark', title: '去除水印', icon: Eraser, description: '上传带水印的商品图，处理画面中的水印。' },
  { key: 'retouch', title: '产品精修', icon: WandSparkles, description: '修整锈迹与表面损伤，呈现干净的产品质感。' },
] as const
export type StudioTool = typeof studioTools[number]
export const toolPath = (tool: StudioTool) => '/generation/' + tool.key
