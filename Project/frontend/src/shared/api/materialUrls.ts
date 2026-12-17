const assetFile = /^(\/api\/v1\/materials\/[\w-]+\/file)(?:\?workspaceId=[\w-]+)?$/
const urlFields = new Set(['fileUrl', 'imageUrl', 'referenceUrl', 'url'])

export function canonicalFileUrl(url: string) {
  return assetFile.exec(url)?.[1] ?? url
}

// img、下载链接及工作流 fetch 不经过 axios，按当前标签页限定站内文件地址。
// 只处理明确的地址字段，不修改创作文本、外部图片和 Base64。
function fileAddress(field: string, value: unknown, workspace: string) {
  if (typeof value !== 'string' || !urlFields.has(field)) return value
  const file = assetFile.exec(value)?.[1]
  if (!file) return value
  return workspace === 'personal' ? file : file + '?workspaceId=' + encodeURIComponent(workspace)
}

export function scopeFileUrls(data: unknown, workspace: string) {
  if (!data || typeof data !== 'object' || data instanceof Blob) return
  for (const [field, value] of Object.entries(data)) {
    if (value && typeof value === 'object') scopeFileUrls(value, workspace)
    else if (urlFields.has(field)) (data as Record<string, unknown>)[field] = fileAddress(field, value, workspace)
  }
}

// 商品主图和工作流保存规范地址，避免把浏览器显示用的参数写到数据库。
export function canonicalJson(data: unknown) {
  return JSON.stringify(data, (key, value) => fileAddress(key, value, 'personal'))
}
