// O filme da abertura: 24 quadros de entrada, tocados ao abrir a página, e 150 controlados pela rolagem.
// Os quadros saem de landing/film/scene.py.
(() => {
  const section = document.querySelector('.film')
  const canvas = section.querySelector('canvas')
  const context = canvas.getContext('2d')
  const beats = [...section.querySelectorAll('.beat')]
  const still = matchMedia('(prefers-reduced-motion: reduce)')
  const portrait = matchMedia('(max-aspect-ratio: 1/1)')
  if (still.matches || navigator.connection?.saveData || !context) return
  document.documentElement.classList.add('moving')

  const INTRO = 24, LAST = 173
  const HIT = [141, 151] // a batida do carimbo corre sozinha: devagar demais ela perde a força
  // rolagem (0 a 1) para quadro; onde o quadro quase não anda, a pessoa lê
  const KEYS = [[0, 24], [0.07, 34], [0.3, 92], [0.4, 98], [0.55, 126], [0.66, 129], [0.74, 138], [0.77, 141], [0.84, 151], [0.94, 171], [1, 173]]

  let frames = [], shown = -1, current = 0, intro = true, ticking = false, last = 0, generation = 0

  function load() {
    const mine = ++generation
    const folder = `assets/film/${portrait.matches ? 'tall' : 'wide'}/`
    frames = []
    shown = -1
    const order = []
    const add = (n) => { if (n <= LAST && !order.includes(n)) order.push(n) }
    if (intro) for (let n = 0; n <= INTRO; n++) add(n)
    for (const step of [8, 4, 2, 1]) for (let n = INTRO; n <= LAST; n += step) add(n)
    let next = 0
    const pull = () => {
      if (mine !== generation || next >= order.length) return
      const n = order[next++]
      const image = new Image()
      image.onload = () => { if (mine === generation) { frames[n] = image; wake() } pull() }
      image.onerror = pull
      image.src = `${folder}${String(n).padStart(3, '0')}.webp`
    }
    for (let i = 0; i < 8; i++) pull()
  }

  function target() {
    const box = section.getBoundingClientRect()
    const p = Math.min(1, Math.max(0, (canvas.getBoundingClientRect().top - box.top) / (box.height - canvas.offsetHeight)))
    const i = Math.max(1, KEYS.findIndex(([at]) => p <= at))
    const [a, from] = KEYS[i - 1], [b, to] = KEYS[i]
    const frame = from + (to - from) * (p - a) / (b - a)
    return frame > HIT[0] && frame < HIT[1] ? HIT[1] : frame
  }

  function draw() {
    let n = Math.round(current)
    // enquanto carrega, usa o quadro pronto mais próximo
    for (let d = 0; d <= LAST && !frames[n]; d++) n = frames[Math.round(current) - d] ? Math.round(current) - d : Math.round(current) + d
    const image = frames[n]
    if (!image || n === shown) return
    if (canvas.width !== image.naturalWidth) { canvas.width = image.naturalWidth; canvas.height = image.naturalHeight }
    context.drawImage(image, 0, 0)
    shown = n
  }

  function tick(now) {
    const dt = Math.min(50, now - last) / 16.7
    last = now
    const goal = target()
    if (intro) {
      if (goal > INTRO + 1) { intro = false; current = goal }
      else if (frames[Math.min(INTRO, Math.ceil(current + 0.4))]) current += 0.4 * dt
      if (current >= INTRO) { intro = false; current = INTRO }
    } else {
      const gap = goal - current
      const inHit = current >= HIT[0] - 1 && current < HIT[1] && gap > 0
      const most = (inHit ? 0.62 : 4) * dt
      current += inHit ? Math.min(gap, most) : Math.max(-most, Math.min(most, gap * (1 - 0.82 ** dt)))
      if (Math.abs(gap) < 0.05) current = goal
    }
    draw()
    for (const beat of beats) {
      beat.classList.toggle('on', current >= beat.dataset.from && current <= beat.dataset.to)
      beat.classList.toggle('past', current > beat.dataset.to)
    }
    ticking = intro || current !== goal
    if (ticking) requestAnimationFrame(tick)
  }
  function wake() {
    if (ticking) return
    ticking = true
    last = performance.now()
    requestAnimationFrame(tick)
  }

  addEventListener('scroll', wake, { passive: true })
  addEventListener('resize', wake)
  portrait.addEventListener('change', load)
  still.addEventListener('change', () => location.reload())
  load()
  wake()
  // conexão lenta: não prende a pessoa numa mesa vazia
  setTimeout(() => { if (intro && !frames[INTRO]) current = INTRO }, 2500)
})()
