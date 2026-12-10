/** Image modules a merchant can select; each one becomes one image. The first four keep their original keys.
 *  A close-up module is shot on one framed part of the photo (its `focus`), the others on the whole product. */
export const imageRoles = [
  { key: 'MAIN', name: '首图主视觉', hint: '从新机位展示商品轮廓与可分离部件', size: '1200 × 1200', closeup: false },
  { key: 'SELLING_POINT', name: '核心卖点', hint: '放大最打动人的那个局部', size: '1200 × 1600', closeup: true },
  { key: 'SCENE', name: '使用场景', hint: '谁在什么场合使用它', size: '1200 × 1600', closeup: false },
  { key: 'DETAIL', name: '细节特写', hint: '自动选择结构与纹理，或框选要展示的部位', size: '1200 × 1600', closeup: true },
  { key: 'SPEC', name: '规格参数', hint: '逐行列出已确认的规格、重量、尺寸', size: '1200 × 1600', closeup: false },
  { key: 'COMPARISON', name: '对比示例', hint: '左右两栏对照，只写已确认资料', size: '1200 × 1600', closeup: false },
  { key: 'STEPS', name: '使用步骤', hint: '按第 1 步、第 2 步写使用方法', size: '1200 × 1600', closeup: false },
  { key: 'INGREDIENTS', name: '成分材质', hint: '放大材质表面，只写已确认的成分', size: '1200 × 1600', closeup: true },
  { key: 'BRAND_STORY', name: '品牌故事', hint: '围绕品牌定位、产地写一两句', size: '1200 × 1600', closeup: false },
  { key: 'SERVICE', name: '售后保障', hint: '逐行列出已确认的保修、退换、配送条款', size: '1200 × 1600', closeup: false },
] as const

export type ImageRole = typeof imageRoles[number]['key']

export function imageRole(key: string) {
  return imageRoles.find(role => role.key === key)
}

/** Short requirements a merchant can add to one image's visual brief with a click. */
const compositionTags = ['浅色背景', '桌面近景', '居家场景', '户外自然光', '暖光氛围', '高级质感', '留出底部空白'] as const
/** The same for a close-up, where the question is light and depth rather than where the product sits. */
const closeupTags = ['浅景深', '柔和侧光', '硬光突出质感', '深色磨砂背景', '浅色背景', '留出底部空白'] as const

export function compositionTagsFor(key: string): readonly string[] {
  return imageRole(key)?.closeup ? closeupTags : compositionTags
}

/** Words that mark a line as an instruction for the model rather than words meant to be printed on the image. */
const requirementWords = /海报|风格|类型|构图|高级感|要求|像素|分辨率|参考图/
export function looksLikeRequirement(text: string | null | undefined): boolean {
  return requirementWords.test((text ?? '').trim())
}
