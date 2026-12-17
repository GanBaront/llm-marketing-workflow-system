import { COPY_REQUIREMENTS_LIMIT, generationApi, type GenerationTask } from '../../shared/api/generation'
import { canonicalFileUrl, canonicalJson } from '../../shared/api/materialUrls'
import { materialsApi } from '../../shared/api/materials'
import { submitPhoto, submitReplicas } from '../../shared/api/toolTasks'
import { categoryLabel, knowledgeApi, type Category } from '../../shared/api/knowledge'
import { dependencies, labels, output, type Board, type Step, type Result } from './model'

export function context(board: Board, node: Step) {
  const byId = new Map(board.nodes.map(n => [n.id,n]))
  const visited = new Set<string>()
  const images: Result[] = []
  function collectImage(id:string) {
    const parent = byId.get(id)
    if (!parent || visited.has(id)) return
    visited.add(id)
    const image = output(parent).find(result => result.url)
    if (image) images.push(image)
    else parent.parents.forEach(collectImage)
  }
  node.parents.forEach(collectImage)
  const prompt = [...new Set([...dependencies(board,node).filter(n => n !== node)
    // 图片结果中的文字是工具名称、尺寸和模型信息，不能作为文案要求。
    .filter(n => node.kind !== 'copy' || ['category', 'text', 'copy'].includes(n.kind))
    .flatMap(n => output(n).map(r => r.text)), node.text].filter(Boolean))].join('\n')
  // 签名只依赖素材本身，切换空间时追加的取图参数不参与比较。
  const signature = canonicalJson(node.kind === 'remix' && node.image?.url
    ? [board.productId, images, prompt, canonicalFileUrl(node.image.url)] : [board.productId, images, prompt])
  return { images, prompt, signature }
}

export async function guidance(category: string) {
  const defaultText = {fresh:'保留生鲜商品真实色泽、纹理和形态，采用自然侧光。',digital:'突出数码产品的结构、接口和材质，规格以确认资料为准。',general:'清晰展示商品主体，卖点以确认资料为准。'}
  const page = await knowledgeApi.list({category,status:'PUBLISHED',page:1,pageSize:3})
  const records = await Promise.all(page.items.map(article => knowledgeApi.get(article.id)))
  return [categoryLabel(category)+'品类指引', Object.hasOwn(defaultText, category) ? defaultText[category as Category] : defaultText.general, ...records.flatMap(r =>
    r.versions.filter(v => v.status==='PUBLISHED').map(v => v.title+'（v'+v.version+'）\n'+v.body))].join('\n')
}

async function photo(url: string) {
  const response = await fetch(url)
  if(!response.ok) throw new Error('读取输入图片失败')
  return response.blob()
}
async function jpeg(blob: Blob) {
  const bitmap = await createImageBitmap(blob)
  const ratio = Math.min(1, 1920 / Math.max(bitmap.width,bitmap.height))
  const canvas = document.createElement('canvas')
  canvas.width = Math.max(1,Math.round(bitmap.width*ratio))
  canvas.height = Math.max(1,Math.round(bitmap.height*ratio))
  const ctx = canvas.getContext('2d')!
  ctx.fillStyle = '#fff'
  ctx.fillRect(0,0,canvas.width,canvas.height)
  ctx.drawImage(bitmap,0,0,canvas.width,canvas.height)
  bitmap.close()
  return canvas.toDataURL('image/jpeg',0.92).split(',')[1]
}
export async function submit(board: Board, node: Step, projectId: string) {
  const { images, prompt } = context(board,node)
  const url = images[0]?.url
  if(node.kind === 'cutout' || node.kind === 'retouch' || node.kind === 'watermark') {
    if(!url) throw new Error('请先连接一张图片')
    return submitPhoto(node.kind,await jpeg(await photo(url)),'image/jpeg',projectId)
  }
  if(node.kind === 'background' && url && !board.productId) {
    const subject = await jpeg(await photo(url))
    const requirements = '保留商品主体形态、颜色和细节，只替换背景。'+prompt
    if(requirements.length>1000) throw new Error('换背景要求加上自动附加的主体保留说明，合计最多 1000 字，或关联商品后使用场景图生成')
    return (await submitReplicas({references:[subject],products:[subject],requirements,
      mode:'STYLE',kind:'MAIN',canvas:'AUTO'},projectId))[0]
  }
  if(node.kind === 'remix') {
    const reference = node.image?.url || url
    const productImages = node.image?.url ? images : images.slice(1, 2)
    if (!reference || (!node.image?.url && !productImages.length))
      throw new Error('请在节点设置中上传参考图，或解析商品链接后选择参考图')
    if (!productImages.length) throw new Error('请连接商品原图或上游图片结果')
    if (productImages.length > 5) throw new Error('参考样式最多支持 5 张上游商品图')
    const products = await Promise.all(productImages.map(image => photo(image.url!).then(jpeg)))
    return (await submitReplicas({references:[await jpeg(await photo(reference))], products,
      requirements:prompt, mode:'FAITHFUL',kind:'MAIN',canvas:'AUTO'},projectId))[0]
  }
  if(!board.productId) throw new Error('请先选择关联商品')
  const common = { productId:board.productId, copyTone:'PROFESSIONAL', imageRatio:'SQUARE_1_1' } as const
  if(node.kind==='copy') {
    if (prompt.length > COPY_REQUIREMENTS_LIMIT)
      throw new Error(`宣传文案要求共 ${prompt.length} 字，最多 ${COPY_REQUIREMENTS_LIMIT} 字，请精简品类指引或提示词`)
    return generationApi.createTask({...common, mode:'TEXT_ONLY',requirements:prompt},projectId)
  }
  let assetId: string | undefined
  if(url) {
    const blob = await photo(url)
    const ext = blob.type.includes('png') ? 'png' : blob.type.includes('webp') ? 'webp' : 'jpg'
    const name = labels[node.kind]+'输入.'+ext
    assetId = (await materialsApi.upload(new File([blob],name,{type:blob.type}),name,board.productId,undefined,true)).assetId
  } else {
    assetId = (await materialsApi.list({productId:board.productId,status:'ACTIVE',pageSize:1})).items[0]?.assetId
  }
  if(!assetId) throw new Error('该商品还没有图片，请连接一张原图')
  const direction = (node.kind==='background'?'保持商品主体形态、色彩和细节，只替换背景。':'')+prompt
  if(direction.length>1000) throw new Error('图片创作要求最多 1000 字，请精简品类指引或提示词')
  return generationApi.createTask({...common, mode:'IMAGE_ONLY',referenceAssetId:assetId,imageDescription:direction,
    imageShots:[{role:node.kind==='background'?'SCENE':'MAIN',title:labels[node.kind],confirmedFactIds:[],composition:direction.slice(0,200)}]},projectId)
}
export function results(task: GenerationTask): Result[] {
  return (task.result?.candidates ?? []).flatMap(c => {
    const items: Result[] = (c.images ?? []).map(img => ({url:img.fileUrl,assetId:img.assetId}))
    if(c.imageUrl && !items.some(i => i.url === c.imageUrl)) items.unshift({url:c.imageUrl})
    if(c.copyBody) items.push({text:[c.copyTitle,c.copyBody,...(c.hashtags??[])].filter(Boolean).join('\n')})
    return items
  })
}
