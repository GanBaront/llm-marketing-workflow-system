import { pref } from '../settings/preferences'
import { dependencies, labels, output, source, type Board, type Step } from './model'
import { context } from './execute'
import { message } from './projects'
import { ElMessage } from 'element-plus'

export async function runSteps(
  board: Board, targets: Step[], includeDependencies: boolean,
  active: Map<string, Promise<void>>,
  run: (node: Step, ctx: ReturnType<typeof context>) => Promise<void>,
) {
  const requested = new Set(targets.map(node => node.id))
  const byId = new Map(board.nodes.map(node => [node.id, node]))
  let stopped=false
  const scheduled = new Map<string, Promise<void>>()

  function schedule(node: Step): Promise<void> {
    const existing = active.get(node.id) ?? scheduled.get(node.id)
    if (existing) return existing
    const work = Promise.resolve().then(async () => {
      if (source(node.kind)) {
        if (!output(node).length) throw new Error('请补充' + labels[node.kind])
        return
      }
      await Promise.all(node.parents.map(id => schedule(byId.get(id)!)))
      const ctx = context(board, node)
      if (!requested.has(node.id)) {
        const last = node.runs.filter(r => r.status === 'SUCCEEDED').at(-1)
        if (output(node).length && last?.signature === ctx.signature) return
        if (!includeDependencies) throw new Error('上游结果需要更新，请选择「运行到这里」')
      }
      if(stopped)throw new Error('已有节点失败，后续节点未启动')
      await run(node, ctx)
    }).catch(e=>{if(pref.stopOnError)stopped=true;throw e}).finally(() => active.delete(node.id))
    scheduled.set(node.id, work)
    active.set(node.id, work)
    return work
  }
  try {
    for (const target of targets) dependencies(board, target)
    const outcomes = await Promise.allSettled(targets.map(schedule))
    const errors = outcomes.flatMap(outcome => outcome.status === 'rejected' ? [message(outcome.reason)] : [])
    if (errors.length) ElMessage.error([...new Set(errors)].join('；'))
    return {success:targets.length-errors.length,failed:errors.length,node:targets.find((_,i)=>outcomes[i]?.status==='rejected')?.id}
  } catch (e) { ElMessage.error(message(e)); return {success:0,failed:targets.length,node:targets[0]?.id} }
}
