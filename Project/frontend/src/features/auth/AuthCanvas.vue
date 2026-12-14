<template>
  <div class="atmosphere" aria-hidden="true">
    <i class="orb lilac"></i><i class="orb blue"></i><i class="orb pearl"></i>
    <i class="orb peach"></i><i class="orb iris"></i>
  </div>
</template>

<style scoped>
.atmosphere {
  position: absolute;
  inset: 0;
  overflow: hidden;
  pointer-events: none;
  mask-image: linear-gradient(to right, #000 72%, transparent 100%);
}
.atmosphere::before {
  content: '';
  position: absolute;
  inset: 0;
  background: radial-gradient(circle 170px at var(--light-x, -300px) var(--light-y, -300px), #ffffffa6, transparent);
}
.orb {
  position: absolute;
  width: var(--size);
  aspect-ratio: 1;
  transform: translate3d(var(--shift-x, 0px), var(--shift-y, 0px), 0);
  transition: transform 260ms ease-out;
}
.orb:nth-child(even) {
  transform: translate3d(calc(0px - var(--shift-x, 0px)), calc(0px - var(--shift-y, 0px)), 0);
}
.orb::before {
  content: '';
  position: absolute;
  inset: 0;
  border-radius: 50%;
  border: 1px solid #ffffffab;
  background: radial-gradient(ellipse at 30% 20%, #ffffffb8, transparent 44%),
    radial-gradient(ellipse at 68% 76%, var(--tint), transparent 80%), #ffffff29;
  backdrop-filter: blur(16px);
  box-shadow: inset 2px 3px 16px #ffffff8c, inset -8px -12px 36px var(--tint), 0 18px 60px #63579a14;
  filter: blur(var(--blur, .6px));
  animation: drift var(--period, 6s) ease-in-out var(--delay, -2s) infinite alternate;
}
.lilac { --size:57%; --tint:#aa96eea6; --blur:2px; top:-19%; right:-12%; }
.blue { --size:48%; --tint:#8aabe2a6; --blur:3px; --period:8s; left:-17%; bottom:-5%; }
.pearl { --size:39%; --tint:#aaa0ed8a; --delay:-4s; left:46%; top:36%; }
.peach { --size:19%; --tint:#e9b5acaa; --delay:-2s; left:34%; top:68%; }
.iris { --size:12%; --tint:#9687dfa6; --period:5s; left:24%; top:18%; }
@keyframes drift {
  from { transform:translate3d(-38px,36px,0); }
  to { transform:translate3d(42px,-52px,0); }
}
@media (prefers-reduced-motion: reduce) {
  .orb { transform: translate(var(--shift-x, 0px), var(--shift-y, 0px)); transition:none; }
  .orb:nth-child(even) { transform: translate(calc(0px - var(--shift-x, 0px)), calc(0px - var(--shift-y, 0px))); }
  .orb::before { animation:none; }
}
</style>
