// A abertura: a tela do sistema puxa o pedido, a nota e os pagamentos, mostra o erro e segue até a seção seguinte.
// Tudo é calculado a partir da rolagem, então voltar, recarregar no meio e girar o celular funcionam.
(() => {
  const root = document.documentElement
  if (!root.classList.contains('live')) return

  const clamp = (v, low = 0, high = 1) => Math.min(high, Math.max(low, v))
  const between = (v, [from, to]) => clamp((v - from) / (to - from))
  const mix = (a, b, t) => a + (b - a) * t
  const smooth = (t) => t * t * (3 - 2 * t)
  const out = (t) => 1 - (1 - t) ** 3
  const $ = (selector) => section.querySelector(selector)

  const section = document.querySelector('.open')
  const stage = $('.stage'), name = $('.name'), tag = $('.tag'), words = $('.words')
  const screen = $('.screen'), cam = $('.cam'), start = $('.comeco'), found = $('.achado'), pen = $('.pen')
  const leaves = ['pedido', 'nota', 'pago'].map((id) => $(`.leaf.${id}`))
  const masks = [...section.querySelectorAll('.mask')]
  const worlds = [...section.querySelectorAll('.worlds i')]
  const titles = [$('.same'), ...section.querySelectorAll('.sums li')]
  const logo = document.querySelector('.logo')
  const slot = document.querySelector('.case .shot')
  const tall = matchMedia('(max-aspect-ratio: 1/1)')

  // Onde cada valor aparece na captura, em fração dela: esquerda, topo, largura, altura. Saem de landing/telas/capturar.mjs.
  const CELLS = {
    wide: [[0.025, 0.6942, 0.0761, 0.034], [0.2245, 0.6942, 0.0901, 0.034], [0.424, 0.6942, 0.0917, 0.034], [0.6235, 0.6942, 0.1069, 0.034]],
    tall: [[0.3385, 0.1968, 0.1872, 0.0425], [0.3385, 0.3305, 0.2219, 0.0425], [0.3385, 0.4642, 0.2257, 0.0425], [0.3385, 0.5979, 0.2632, 0.0425]],
  }
  // Quanto a célula inteira ocupa além do valor (a segunda linha, com o número do documento)
  const CELL = { wide: [[0.1828, 0.1], [0.1828, 0.1], [0.1828, 0.1], [0.35, 0.18]], tall: [[0.6, 0.12], [0.6, 0.12], [0.6, 0.12], [0.6, 0.27]] }

  // Avanço da cena: 0 no começo, 1 quando a tela se solta e segue para a próxima seção
  const GATHER = [0, 0.13], FILL = [0.05, 0.12]
  const ENTER = [[0.17, 0.3], [0.35, 0.48], [0.53, 0.66]]
  const CIRCLE = [0.7, 0.76], ERROR = [0.73, 0.79], ZOOM_OUT = [0.76, 0.84], OPEN = [0.89, 0.96]
  const SWITCH = 0.035
  const TITLES = [0.08, ENTER[0][1] - 0.005, ENTER[1][1] - 0.005, ENTER[2][1] - 0.005, ERROR[0] + 0.01, 9]

  let size, rest, goal = 0, now = 0, ticking = false, last = 0

  /** Posição de repouso, sem as transformações: offsetLeft e offsetTop não mudam enquanto a peça se mexe. */
  function boxOf(element, until) {
    let x = 0, y = 0
    for (let e = element; e && e !== until; e = e.offsetParent) { x += e.offsetLeft; y += e.offsetTop }
    return { x: x + element.offsetWidth / 2, y: y + element.offsetHeight / 2, w: element.offsetWidth, h: element.offsetHeight }
  }

  function measure() {
    const w = stage.clientWidth, h = stage.clientHeight, isTall = tall.matches
    size = { w, h, isTall, pin: section.offsetHeight - h, bar: parseFloat(getComputedStyle(stage).top) }
    const set = $('.set')
    const turn = (element) => parseFloat(element.dataset.r ??= getComputedStyle(element).getPropertyValue('--r'))
    const stageBox = stage.getBoundingClientRect(), logoBox = logo.getBoundingClientRect()
    rest = {
      screen: { ...boxOf(screen, set), r: turn(screen) },
      leaves: leaves.map((leaf) => ({ ...boxOf(leaf, set), r: turn(leaf), total: boxOf(leaf.querySelector('strong'), leaf) })),
      slot: boxOf(slot, null),
      stageTop: section.offsetTop + size.pin,
      name: { x: 0, w: name.offsetWidth, h: name.offsetHeight, logoX: logoBox.left - stageBox.left + logoBox.width / 2, logoW: logoBox.width },
    }
    // no meio da tela, com a parte de cima livre para o valor gigante
    const ratio = isTall ? 390 / 400 : 960 / 500
    const width = isTall ? Math.min(w * 0.84, h * 0.56 * ratio) : Math.min(w * 0.7, h * 0.585 * ratio)
    size.center = { x: w / 2, y: isTall ? h * 0.24 + width / ratio / 2 : h * 0.945 - width / ratio / 2, s: width / rest.screen.w }
    // onde os papéis esperam a vez
    size.wait = isTall
      ? [[0.2, 0.85, 1], [0.5, 0.87, 1], [0.8, 0.85, 1]]
      : [[0.115, 0.58, 1], [0.885, 0.32, 1], [0.87, 0.69, 1]]
    const cells = CELLS[isTall ? 'tall' : 'wide'], wide = CELL[isTall ? 'tall' : 'wide']
    masks.forEach((mask, i) => place(mask, cells[i][0] - 0.01, cells[i][1] - 0.012, ...wide[i]))
    const [x, y, cw, ch] = cells[2]
    const side = isTall ? 0.035 : 0.016
    place(pen, x - side, y - 0.022, cw + side * 2, ch + 0.034)
    size.cells = cells
  }
  function place(element, x, y, w, h) {
    Object.assign(element.style, { left: `${x * 100}%`, top: `${y * 100}%`, width: `${w * 100}%`, height: `${h * 100}%` })
  }

  function put(element, x, y, r, s) {
    element.style.setProperty('--x', `${x.toFixed(2)}px`)
    element.style.setProperty('--y', `${y.toFixed(2)}px`)
    element.style.setProperty('--r', `${r.toFixed(3)}deg`)
    element.style.setProperty('--s', s.toFixed(4))
  }

  /** A câmera dentro da tela: perto da linha do caso enquanto os papéis entram, depois a tela inteira. */
  function camera(p) {
    if (size.isTall) return { z: 1, x: 0, y: 0 }
    const k = smooth(between(p, [0.06, GATHER[1]])) * (1 - smooth(between(p, ZOOM_OUT)))
    const z = mix(1, 1.8, k)
    return { z, x: 0, y: mix(0, 1 - 1 / 1.8, k) }
  }

  function draw() {
    const p = clamp(now / size.pin), { w, h, center } = size
    const home = rest.screen, gather = smooth(between(p, GATHER))

    /* a tela: da pose da abertura para o centro, e do centro para a seção seguinte */
    let x = mix(home.x, center.x, gather), y = mix(home.y, center.y, gather), s = mix(1, center.s, gather)
    let r = mix(home.r, 0, gather)
    if (!size.isTall && now > size.pin) {
      const t = smooth(between(now - size.pin, [0, h * 0.8]))
      x = mix(x, rest.slot.x, t)
      y = mix(y, rest.slot.y - rest.stageTop, t)
      s = mix(s, rest.slot.w / home.w, t)
      r = Math.sin(t * Math.PI) * -7
    }
    // no celular, sem os papéis embaixo, a tela desce para o meio do espaço
    if (size.isTall) y += smooth(between(p, ZOOM_OUT)) * h * 0.08
    put(screen, x - home.x, y - home.y, r, s)
    screen.style.setProperty('--rx', `${7 * (1 - gather)}deg`)
    screen.style.setProperty('--ry', `${-11 * (1 - gather)}deg`)

    const c = camera(p)
    cam.style.transform = `scale(${c.z}) translate(${-c.x * 100}%, ${-c.y * 100}%)`
    // a tela vazia sobe como uma folha e mostra o painel
    const lift = smooth(between(p, FILL))
    start.style.transform = `translateY(${lift * -101}%)`
    start.style.visibility = lift < 1 ? 'visible' : 'hidden'
    found.style.transform = `translateX(${(1 - smooth(between(p, OPEN))) * 101}%)`
    found.style.visibility = p > OPEN[0] ? 'visible' : 'hidden'
    pen.style.strokeDashoffset = 1 - between(p, CIRCLE)
    pen.style.visibility = p > CIRCLE[0] ? 'visible' : 'hidden'

    /** Centro do valor i no palco, com a tela no centro. */
    const cellAt = (i) => {
      const [cx, cy, cw, ch] = size.cells[i], view = { w: home.w * center.s, h: home.h * center.s }
      const near = camera(0.5)
      return { x: center.x - view.w / 2 + (cx + cw / 2 - near.x) * near.z * view.w, y: center.y - view.h / 2 + (cy + ch / 2 - near.y) * near.z * view.h, w: cw * near.z * view.w }
    }

    leaves.forEach((leaf, i) => {
      const at = rest.leaves[i], [wx, wy, ws] = size.wait[i]
      const t = between(p, ENTER[i]), fly = smooth(t)
      const cell = cellAt(i), fit = cell.w / at.total.w
      // o total do papel cai exatamente em cima do valor da tela
      const land = { x: cell.x - (at.total.x - at.w / 2) * fit, y: cell.y - (at.total.y - at.h / 2) * fit }
      const px = mix(mix(at.x, wx * w, gather), land.x, fly)
      const py = mix(mix(at.y, wy * h, gather), land.y, fly) - Math.sin(t * Math.PI) * h * 0.07
      put(leaf, px - at.x, py - at.y, mix(at.r, 0, fly), mix(mix(1, ws, gather), fit, fly))
      // perto da tela o papel se fecha em volta do total
      const shut = smooth(between(t, [0.62, 0.97])), b = at.total
      leaf.style.clipPath = shut > 0
        ? `inset(${mix(-24, b.y - b.h / 2, shut)}px ${mix(-24, at.w - b.x - b.w / 2, shut)}px ${mix(-24, at.h - b.y - b.h / 2, shut)}px ${mix(-24, b.x - b.w / 2, shut)}px)` : 'none'
      leaf.style.visibility = t < 1 ? 'visible' : 'hidden'
      masks[i].style.opacity = t < 1 ? 1 : 0
    })
    masks[3].style.opacity = 1 - between(p, ERROR)

    /* o fundo ganha a cor do papel que entrou, a partir do valor */
    const bursts = [...ENTER.map(([, end]) => [end - 0.022, end + 0.03]), ERROR]
    worlds.forEach((world, i) => {
      const t = between(p, bursts[i]), cell = cellAt(Math.min(i, 2))
      world.style.clipPath = `circle(${(smooth(t) * Math.hypot(w, h)).toFixed(1)}px at ${cell.x.toFixed(1)}px ${cell.y.toFixed(1)}px)`
    })

    /* textos gigantes: um sobe e empurra o outro */
    titles.forEach((title, i) => {
      const [enter, leave] = [i, i + 1].map((n) => out(between(p, [TITLES[n], TITLES[n] + SWITCH])))
      title.style.setProperty('--t', leave > 0 ? -leave : 1 - enter)
    })

    /* o nome gigante encolhe até virar o logo da barra */
    const away = smooth(between(p, [0, 0.085])), n = rest.name
    const from = name.offsetLeft + (size.isTall ? n.w / 2 : 0), toScale = n.logoW / n.w
    name.style.transform = size.isTall
      ? `translateY(${-away * h * 0.4}px)`
      : `translate(${away * (n.logoX - from)}px, ${-away * (n.h * 0.5 + 40)}px) scale(${mix(1, toScale, away)})`
    name.style.visibility = away < 1 ? 'visible' : 'hidden'
    root.style.setProperty('--logo', between(p, [0.05, 0.085]).toFixed(3))
    const gone = between(p, [0, 0.06])
    for (const text of [tag, words]) {
      text.style.opacity = 1 - gone
      text.style.transform = `translateX(${-gone * 60}px)`
      text.style.visibility = gone < 1 ? 'visible' : 'hidden'
    }
  }

  function read() {
    // passado o pouso da tela, nada mais muda
    goal = clamp(size.bar - section.getBoundingClientRect().top, 0, size.pin + size.h)
  }
  function tick(time) {
    const dt = Math.min(50, time - last) / 16.7
    last = time
    read()
    now += (goal - now) * (1 - 0.78 ** dt)
    if (Math.abs(goal - now) < 0.5) now = goal
    draw()
    ticking = now !== goal
    if (ticking) requestAnimationFrame(tick)
  }
  function wake() {
    if (ticking) return
    ticking = true
    last = performance.now()
    requestAnimationFrame(tick)
  }
  function fresh() {
    measure()
    read()
    now = goal
    draw()
  }

  addEventListener('scroll', wake, { passive: true })
  addEventListener('resize', fresh)
  addEventListener('load', fresh)
  document.fonts.ready.then(fresh)
  matchMedia('(prefers-reduced-motion: reduce)').addEventListener('change', () => location.reload())
  fresh()
})()
