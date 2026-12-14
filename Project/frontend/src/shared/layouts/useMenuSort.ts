import { onBeforeUnmount, ref } from 'vue'

export function useMenuSort(reorder: (group:string, from:number, to:number) => void) {
  const dragging = ref(false)
  let stop: (() => void) | undefined
  onBeforeUnmount(() => stop?.())

  function start(event:PointerEvent, group:string, from:number) {
    if (event.button !== 0 || !event.isPrimary || stop) return
    const row = event.currentTarget as HTMLElement
    const list = row.parentElement!
    const rows = Array.from(list.children) as HTMLElement[]
    const source = event.target as HTMLElement
    if (event.pointerType === 'touch' && !source.closest('.grip')) return
    const bounds = rows.map(el => el.getBoundingClientRect())
    const origin = bounds[from]
    const frame = list.closest<HTMLElement>('[data-scroll]')!
    const scroll = frame.scrollTop
    let to = from
    let y = event.clientY
    let raf = 0

    function update() {
      const rect = frame.getBoundingClientRect()
      const previous = frame.scrollTop
      if (y < rect.top+24 && bounds[0].top+scroll-frame.scrollTop < rect.top) frame.scrollTop -= 6
      if (y > rect.bottom-24 && bounds[bounds.length-1].bottom+scroll-frame.scrollTop > rect.bottom) frame.scrollTop += 6
      const offset = y-event.clientY + frame.scrollTop-scroll
      const dy = Math.max(bounds[0].top-origin.top, Math.min(bounds[bounds.length-1].bottom-origin.bottom, offset))
      to = from
      for (let i=0; i<rows.length; i++) {
        const center = bounds[i].top + bounds[i].height/2
        if(i<from && origin.top+dy < center) to=Math.min(to,i)
        if(i>from && origin.bottom+dy > center) to=i
      }
      rows.forEach((el,i)=>{
        const shift = i===from ? dy : i>=to && i<from ? origin.height : i>from && i<=to ? -origin.height : 0
        el.style.transform = 'translateY('+shift+'px)'
      })
      raf = previous!==frame.scrollTop ? requestAnimationFrame(update) : 0
    }
    function move(e:PointerEvent) {
      if (e.pointerId !== event.pointerId) return
      y = e.clientY
      if (!dragging.value && Math.abs(y-event.clientY)<5) return
      if (!dragging.value) {
        dragging.value = true
        row.classList.add('lifted')
        list.classList.add('sorting')
        row.setPointerCapture(e.pointerId)
      }
      if (!raf) raf = requestAnimationFrame(update)
    }
    function finish(commit=false) {
      window.removeEventListener('pointermove',move)
      window.removeEventListener('pointerup',release)
      window.removeEventListener('pointercancel',cancel)
      window.removeEventListener('keydown',escape)
      window.removeEventListener('blur',cancel)
      stop=undefined
      if (!dragging.value) return
      cancelAnimationFrame(raf)
      if (commit) { update(); cancelAnimationFrame(raf) }
      const displaced = (to>from ? bounds[to].bottom-origin.bottom : bounds[to].top-origin.top)
      const distance = row.getBoundingClientRect().top-origin.top+frame.scrollTop-scroll-(commit?displaced:0)
      rows.forEach(el=>el.style.removeProperty('transform'))
      row.classList.remove('lifted')
      list.classList.remove('sorting')
      if (commit && to!==from) reorder(group,from,to)
      if (!matchMedia('(prefers-reduced-motion: reduce)').matches)
        row.animate([{transform:'translateY('+distance+'px)'},{transform:'translateY(0)'}],{duration:165,easing:'ease-out'})
      // Suppress the click synthesized after a drag without swallowing the next user click.
      setTimeout(()=>{dragging.value=false},0)
    }
    function release(e:PointerEvent) {
      if(e.pointerId===event.pointerId){ y=e.clientY; finish(true) }
    }
    function cancel(){finish()}
    function escape(e:KeyboardEvent){if(e.key==='Escape')cancel()}
    stop=cancel
    window.addEventListener('pointermove',move)
    window.addEventListener('pointerup',release)
    window.addEventListener('pointercancel',cancel)
    window.addEventListener('keydown',escape)
    window.addEventListener('blur',cancel)
  }
  return {start,dragging}
}
