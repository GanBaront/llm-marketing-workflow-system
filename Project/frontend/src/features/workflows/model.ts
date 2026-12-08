
export const labels = {
  image: '原始图片', text: '提示词', category: '品类指引', cutout: '智能抠图',
  background: '换背景', details: '商品图', copy: '宣传文案', retouch: '产品精修',
  watermark: '去除水印', remix: '爆款复刻',
} as const
export type Kind = keyof typeof labels
export const source = (kind: Kind) => ['image', 'text', 'category'].includes(kind)
export interface Result { url?: string; text?: string; assetId?: string }
export interface Run {
  id: string; prompt: string; signature: string; saved?: boolean; status: string; error?: string; results: Result[]
}
export interface Step {
  id: string; groupId?: string; kind: Kind; x: number; y: number; parents: string[]; text: string
  category: string; image?: Result; inputs: Result[]; runs: Run[]
}
export interface Board { nodes: Step[]; productId: string; archivedNodes?: Step[] }
export function detachStep(board: Board, id: string) {
  const index = board.nodes.findIndex(node => node.id === id)
  if (index < 0) return
  const [removed] = board.nodes.splice(index, 1)
  if (removed.groupId) {
    const remaining = board.nodes.filter(node => node.groupId === removed.groupId)
    if (remaining.length === 1) delete remaining[0]!.groupId
    delete removed.groupId
  }
  if (removed.runs.length || removed.inputs.length) {
    (board.archivedNodes ??= []).push(removed)
  }
  for (const node of board.nodes) {
    if (node.parents.includes(id)) node.parents = node.parents.filter(parent => parent !== id)
  }
  return removed
}
export function addStep(board: Board, kind: Kind, x: number, y: number, anchor?: Step, before = false) {
  const node: Step = { id: crypto.randomUUID(), kind, x: Math.max(20,x), y: Math.max(20,y),
    parents: anchor && !before ? [anchor.id] : [], text: '', category: 'general', inputs: [], runs: [] }
  while(board.nodes.some(n => Math.abs(n.x-node.x)<255 && Math.abs(n.y-node.y)<250)) node.y += 280
  board.nodes.push(node)
  if(anchor && before) anchor.parents.push(node.id)
  return node
}
export function output(node: Step): Result[] {
  if(node.kind === 'image') return node.image ? [node.image] : []
  if(source(node.kind)) return node.text.trim() ? [{text:node.text}] : []
  return [...node.runs].reverse().find(r => r.status === 'SUCCEEDED')?.results ?? []
}
export function removeDisplayedImage(node: Step) {
  const items = output(node)
  const image = items[0]
  if (!image?.url) return
  if (node.kind === 'image') {
    delete node.image
    node.inputs = node.inputs.filter(item => image.assetId && item.assetId
      ? item.assetId !== image.assetId : item.url !== image.url)
  } else {
    items.splice(0, 1)
  }
}
export function dependencies(board: Board, target: Step): Step[] {
  const order: Step[] = [], visited = new Set<string>(), active = new Set<string>()
  function visit(node: Step) {
    if(active.has(node.id)) throw new Error('节点连接形成循环')
    if(visited.has(node.id)) return
    active.add(node.id)
    for(const id of node.parents) {
      const parent = board.nodes.find(n => n.id === id)
      if(!parent) throw new Error('缺少上游节点')
      visit(parent)
    }
    active.delete(node.id); visited.add(node.id); order.push(node)
  }
  visit(target)
  return order
}
