// As cenas depois do jogo: o formulário que imprime, a fila que cai, as decisões riscadas e a folha destacada.
// Sem este arquivo, ou com movimento reduzido, tudo aparece parado e na ordem.
(() => {
  if (!document.documentElement.classList.contains('live')) return

  const clamp = (v) => Math.min(1, Math.max(0, v))
  const between = (v, from, to) => clamp((v - from) / (to - from))
  const $ = (selector) => document.querySelector(selector)

  /* ---------- cenas ligadas direto à posição na tela ---------- */

  const rows = [...document.querySelectorAll('.form li')]
  const choices = [...document.querySelectorAll('.choices > div')]
  const pad = $('.pad')
  const sheet = $('.sheet')
  const find = $('.find')
  const papers = [...document.querySelectorAll('.desk .paper')]
  const shot = $('.case .shot')
  const wide = matchMedia('(min-aspect-ratio: 1/1) and (min-width: 861px)')

  // quem chega aos papéis pelo teclado já os encontra na mesa
  let typing = false
  find.addEventListener('focusin', ({ target }) => {
    if (typing || !target.closest('.paper') || !target.matches(':focus-visible')) return
    typing = true
    follow()
    target.scrollIntoView({ block: 'center' })
  })

  function follow() {
    const h = innerHeight
    const rowBoxes = rows.map((row) => row.getBoundingClientRect())
    const choiceBoxes = choices.map((choice) => choice.getBoundingClientRect())
    const padTop = pad.getBoundingClientRect().top
    // os papéis saem da tela do sistema e se espalham pela mesa
    const from = wide.matches ? shot.offsetTop + shot.offsetHeight * 0.6 : 0
    const deskTop = find.getBoundingClientRect().top + papers[0].parentElement.offsetTop
    const flights = papers.map((paper, i) => {
      if (!wide.matches || typing) return ['', '']
      const t = 1 - (1 - between(deskTop, h * (1.02 - i * 0.05), h * (0.5 - i * 0.05))) ** 2
      if (t === 1) return ['', '']
      const x = shot.offsetLeft + shot.offsetWidth / 2 - (paper.offsetLeft + paper.offsetWidth / 2)
      const y = from - (find.offsetTop + paper.offsetTop + paper.offsetHeight / 2)
      return [`translate(${x * (1 - t)}px, ${y * (1 - t)}px) rotate(${(1 - t) * (i - 1) * 14}deg) scale(${0.2 + 0.8 * t})`, t === 0 ? 'waiting' : '']
    })
    papers.forEach((paper, i) => {
      paper.style.transform = flights[i][0]
      paper.classList.toggle('waiting', flights[i][1] !== '')
    })

    // uma linha por vez, em passos, como a cabeça de uma matricial
    rows.forEach((row, i) => {
      const p = Math.round(clamp((h * 0.8 - rowBoxes[i].top) / rowBoxes[i].height) * 40) / 40
      row.style.setProperty('--print', p)
      row.classList.toggle('printing', p > 0 && p < 1)
    })
    choices.forEach((choice, i) => {
      const top = choiceBoxes[i].top
      choice.style.setProperty('--strike', between(top, h * 0.82, h * 0.6))
      choice.style.setProperty('--pick', between(top, h * 0.62, h * 0.46))
    })
    sheet.style.setProperty('--tear', between(padTop, h * 0.55, h * 0.1))
  }

  /* ---------- a fila ---------- */

  const section = $('.queue')
  const track = $('.queue .track')
  const stage = $('.queue .stage')
  const svg = $('.wires')
  const button = $('#plug')
  const now = $('.now')
  const plug = $('#plug-art')
  const press = $('#press')
  const cordIn = $('#cord-in')
  const cordOut = $('#cord-out')
  const notes = [...document.querySelectorAll('.note')]
  const NS = 'http://www.w3.org/2000/svg'
  const slips = notes.map(() => {
    const slip = document.createElementNS(NS, 'g')
    slip.innerHTML = '<rect x="-46" y="-21" width="92" height="42"/><text y="8" text-anchor="middle">aviso</text>'
    $('#slips').append(slip)
    return slip
  })

  const tall = matchMedia('(max-aspect-ratio: 1/1)')
  // drawer, broker, reader, plug: onde fica cada peça; out: para onde o plugue cai; from e pad: as pontas dos fios
  const WIDE = {
    view: '40 0 1345 580', drawer: [50, 290], broker: [890, 265], reader: [1290, 470], plug: [821, 385], out: [-62, 104],
    from: [650, 385], pull: [80, 34], pad: [1200, 470], arc: 88,
  }
  const TALL = {
    view: '0 0 640 760', drawer: [20, 215], broker: [260, 480], reader: [550, 662], plug: [191, 600], out: [-46, 112],
    from: [72, 410], pull: [0, 110], pad: [470, 662], arc: 30,
  }
  let at = WIDE

  // Tudo abaixo é medido em avanço da cena: 0 no começo, 1 no fim.
  const ARRIVE = [0.03, 0.29, 0.38, 0.47]
  const FALL = 0.05, TRIP = 0.075, OUT = 0.22, BACK = 0.68
  const RELEASE = 0.2 // depois de religar, a entrega corre sozinha por este tanto
  let cuts = [OUT, BACK] // quando o plugue saiu, voltou, saiu...
  let scroll = 0, lead = 0, goal = 0, seen = 0
  let loose = 0, speed = 0 // 0 encaixado, 1 solto
  let drag = [0, 0], grabbed = null
  let last = 0, ticking = false, said = ''

  const isOut = (q) => cuts.filter((cut) => cut <= q).length % 2 === 1

  /** Quando cada nota chega, quando o aviso dela parte e quando ela termina, dadas as quedas da fila. */
  function plan() {
    const released = new Map()
    return ARRIVE.map((arrive) => {
      const stored = arrive + FALL
      let leave = stored + 0.008
      let waited = false
      const lost = []
      for (let k = 0; k < cuts.length; k += 2) {
        const out = cuts[k], back = cuts[k + 1]
        const inFlight = leave < out && out < leave + TRIP * 0.4 // ainda não tinha passado do plugue
        if (inFlight) lost.push([leave, out])
        if (inFlight || (leave >= out && leave < back)) {
          const n = released.get(back) ?? 0
          released.set(back, n + 1)
          leave = back + 0.015 + 0.03 * n
          waited = true
        }
      }
      return { arrive, stored, leave, done: leave + TRIP, waited, lost }
    })
  }

  const cubic = (p, t) => [0, 1].map((k) =>
    (1 - t) ** 3 * p[0][k] + 3 * (1 - t) ** 2 * t * p[1][k] + 3 * (1 - t) * t * t * p[2][k] + t ** 3 * p[3][k])
  const path = (p) => `M${p[0]}C${p[1]} ${p[2]} ${p[3]}`
  const move = (element, x, y, turn = 0) => element.setAttribute('transform', `translate(${x} ${y}) rotate(${turn})`)

  function draw(q) {
    const trips = plan()
    const out = isOut(q)

    const x = at.plug[0] + at.out[0] * loose + drag[0]
    const y = at.plug[1] + at.out[1] * loose + drag[1]
    const turn = 26 * loose + Math.max(-20, Math.min(20, drag[1] / 6))
    move(plug, x, y, turn)
    const cos = Math.cos(turn * Math.PI / 180), sin = Math.sin(turn * Math.PI / 180)
    const tail = [x - 68 * cos, y - 68 * sin]
    const sag = 34 + 50 * loose
    const wireIn = [at.from, [at.from[0] + at.pull[0], at.from[1] + at.pull[1] + 50 * loose],
      [tail[0] - 60 * cos, tail[1] - 60 * sin + sag * 0.6], tail]
    const start = [at.broker[0] + 190, at.plug[1]]
    const half = (at.pad[0] - start[0]) / 2
    const wireOut = [start, [start[0] + half, start[1]], [at.pad[0] - half, at.pad[1]], at.pad]
    cordIn.setAttribute('d', path(wireIn))
    cordOut.setAttribute('d', path(wireOut))

    let hit = 0
    trips.forEach((trip, i) => {
      const drop = between(q, trip.arrive, trip.stored)
      const done = q >= trip.done
      const lift = done ? between(q, trip.done, trip.done + 0.015) * 14 : 0
      // chega voando da esquerda, por cima do arquivo, e cai no lugar
      const home = 16 + i * 146
      move(notes[i], home - (1 - drop) * (home + 420), -200 - lift - at.arc * (1 - drop ** 4), (1 - drop) * -14)
      notes[i].style.opacity = drop ? 1 : 0
      notes[i].classList.toggle('done', done)
      notes[i].querySelector('.state').textContent = done ? 'Pronta' : 'Guardada'
      hit = Math.max(hit, between(q, trip.done - 0.012, trip.done) * (1 - between(q, trip.done, trip.done + 0.022)))

      const slip = slips[i]
      const falling = trip.lost.find(([, cut]) => q >= cut && q < cut + 0.045)
      const t = between(q, trip.leave, trip.done)
      let show = 0
      if (falling) {
        const k = (q - falling[1]) / 0.045
        const from = cubic(wireIn, between(falling[1], falling[0], falling[0] + TRIP * 0.4))
        move(slip, from[0], from[1] + 190 * k * k, 50 * k)
        show = 1 - k
      } else if (t > 0 && t < 1) {
        const place = t < 0.4 ? cubic(wireIn, t / 0.4)
          : t < 0.65 ? [tail[0] + (start[0] - tail[0]) * (t - 0.4) / 0.25, start[1]]
            : cubic(wireOut, (t - 0.65) / 0.35)
        move(slip, ...place)
        show = 1
      }
      slip.style.opacity = show
    })
    move(press, 0, -46 + 46 * hit)

    const pending = trips.filter((trip) => q < trip.done).length
    const waited = trips.filter((trip) => trip.waited).length
    section.classList.toggle('dark', out)
    button.textContent = out ? 'Religar a fila' : 'Arrancar o plugue'
    const text = out
      ? (pending ? 'Sem a fila, nenhum aviso parte. As notas continuam chegando e ficam guardadas no banco.'
        : 'Sem a fila de novo, mas todas as notas já estão prontas.')
      : !pending
        ? (waited > 1 ? `${['', '', 'Duas', 'Três', 'Quatro'][waited]} notas esperaram no banco. Nenhuma se perdeu.`
          : 'Todas as notas foram lidas. Nenhuma se perdeu.')
        : trips.some((trip) => trip.waited && q >= trip.stored && q < trip.done)
          ? 'A fila voltou. O sistema procura no banco o que ficou sem aviso e avisa.'
          : 'Cada nota que chega é guardada no banco. Pela fila passa só um aviso, com o id do trabalho.'
    if (text !== said) now.textContent = said = text
  }

  function target() {
    const box = track.getBoundingClientRect()
    const top = parseFloat(getComputedStyle(stage).top)
    return clamp((top - box.top) / (box.height - stage.offsetHeight))
  }

  function step(time) {
    const dt = Math.min(0.05, Math.max(0.001, (time - last) / 1000))
    last = time
    const to = target()
    const before = scroll
    scroll += (to - scroll) * (1 - Math.exp(-dt * 10))
    if (Math.abs(to - scroll) < 0.0005) scroll = to
    const moved = scroll - before
    if (moved > 0) lead = Math.max(0, lead - moved)
    if (moved < 0) { lead = Math.max(0, lead + 2 * moved); goal = 0 }
    if (scroll < 0.01 && moved <= 0 && to < 0.01 && !grabbed && lead === 0 && goal === 0) cuts = [OUT, BACK]

    let q = scroll + lead
    if (q < goal) { const next = Math.min(goal, q + dt * 0.12); lead += next - q; q = next }
    // religou, pela rolagem ou pelo relógio: a entrega segue sozinha
    for (let k = 1; k < cuts.length; k += 2) if (seen < cuts[k] && q >= cuts[k]) goal = Math.max(goal, cuts[k] + RELEASE)
    seen = q

    const rest = isOut(q) ? 1 : 0
    if (!grabbed) {
      speed += ((rest - loose) * 190 - speed * 17) * dt
      loose += speed * dt
      const ease = Math.exp(-dt * 16)
      drag = drag.map((v) => (Math.abs(v * ease) < 0.3 ? 0 : v * ease))
      if (Math.abs(rest - loose) < 0.002 && Math.abs(speed) < 0.02) { loose = rest; speed = 0 }
    }
    draw(q)
    const busy = scroll !== to || q < goal || loose !== rest || drag[0] || drag[1]
    if (busy && !grabbed) requestAnimationFrame(step)
    else ticking = false
  }

  function wake() {
    if (ticking) return
    ticking = true
    last = performance.now()
    requestAnimationFrame(step)
  }

  function toggle() {
    const q = scroll + lead
    const out = isOut(q)
    cuts = cuts.filter((cut) => cut <= q)
    cuts.push(q)
    if (out) {
      goal = q + RELEASE
      if (q < OUT) { // religou cedo: a queda da história ainda vem, depois da entrega
        cuts.push(Math.max(OUT, q + 0.13), BACK)
        goal = Math.min(goal, cuts.at(-2) - 0.005)
      }
    } else {
      const back = Math.max(BACK, q + 0.12)
      cuts.push(back)
      goal = back > 0.9 ? back + RELEASE : q + 0.05 // perto do fim ela religa sozinha
    }
    wake()
  }
  button.addEventListener('click', toggle)

  // Arrastar o desenho do plugue; um toque simples também vale. O botão cobre teclado e leitor de tela.
  const point = (event) => new DOMPoint(event.clientX, event.clientY).matrixTransform(svg.getScreenCTM().inverse())
  plug.addEventListener('pointerdown', (event) => {
    if (event.button) return
    event.preventDefault()
    plug.setPointerCapture(event.pointerId)
    grabbed = { from: point(event), drag, far: 0 }
  })
  plug.addEventListener('pointermove', (event) => {
    if (!grabbed) return
    const p = point(event)
    drag = [grabbed.drag[0] + p.x - grabbed.from.x, grabbed.drag[1] + p.y - grabbed.from.y]
    // encaixado, o plugue não atravessa a tomada
    if (!isOut(scroll + lead)) drag[0] = Math.min(0, drag[0])
    grabbed.far = Math.max(grabbed.far, Math.hypot(p.x - grabbed.from.x, p.y - grabbed.from.y))
    wake()
  })
  const release = (event) => {
    if (!grabbed) return
    const { far } = grabbed
    grabbed = null
    const home = Math.hypot(at.out[0] * loose + drag[0], at.out[1] * loose + drag[1])
    const out = isOut(scroll + lead)
    if (event.type === 'pointerup' && (far < 8 || (out ? home < 70 : home > 55))) toggle()
    wake()
  }
  plug.addEventListener('pointerup', release)
  plug.addEventListener('pointercancel', release)

  function layout() {
    at = tall.matches ? TALL : WIDE
    svg.setAttribute('viewBox', at.view)
    move($('#drawer'), ...at.drawer)
    move($('#broker'), ...at.broker)
    move($('#reader'), ...at.reader)
    follow()
    wake()
  }

  addEventListener('scroll', () => { follow(); wake() }, { passive: true })
  addEventListener('resize', layout)
  layout()
})()
