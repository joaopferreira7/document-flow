// Ache os quatro erros: os mesmos que o DocumentFlow aponta na demonstração.
(() => {
  const ERRORS = {
    price: ['Preço acima do pedido', 'O pedido combinou R$ 0,30 por parafuso e a nota cobra R$ 0,35. São R$ 50,00 a mais em 1.000 peças.'],
    order: ['Notas acima do pedido', 'Os itens da nota somam R$ 995,00. O pedido aprovou R$ 945,00.'],
    twice: ['Pagamento em duplicidade', 'Os pagamentos 102 e 103 têm o mesmo valor, no mesmo dia, para a mesma nota.'],
    paid: ['Pagamentos acima da nota', 'A nota é de R$ 1.000,00 e saíram R$ 1.500,00 do caixa.'],
  }
  // pontos do traço em porcentagem do botão, para o lápis ter a mesma grossura em qualquer tamanho
  const RING = [[22, 17], [48, -6], [92, 4], [97, 46], [102, 90], [62, 108], [32, 96], [4, 87], [-4, 46], [12, 23], [28, 2], [58, -2], [80, 13]]
  const section = document.querySelector('.find')
  const said = section.querySelector('.said')
  const reveal = section.querySelector('#reveal')
  const found = new Set()

  function say(title, text) {
    const strong = document.createElement('strong')
    strong.textContent = title
    said.replaceChildren(strong, text)
  }

  function circle(error) {
    for (const button of section.querySelectorAll(`[data-err=${error}]`)) {
      if (button.classList.contains('found')) continue
      button.classList.add('found')
      const [w, h] = [button.offsetWidth + 24, button.offsetHeight + 14]
      const at = RING.map(([x, y]) => `${(x * w) / 100} ${(y * h) / 100}`)
      button.insertAdjacentHTML('beforeend', `<svg class="ring" viewBox="0 0 ${w} ${h}" aria-hidden="true"><path pathLength="1" d="M${at[0]}C${at.slice(1).join(' ')}"/></svg>`)
    }
    found.add(error)
    section.querySelector('.count b').textContent = found.size
    if (found.size === 4) {
      section.classList.add('done')
      reveal.hidden = true
      section.querySelector('#open').hidden = false
    }
  }

  section.querySelector('.desk').addEventListener('click', (event) => {
    const button = event.target.closest('button')
    if (!button) return
    const error = button.dataset.err
    if (error) {
      circle(error)
      say(...ERRORS[error])
    } else {
      button.classList.add('fine')
      say('Este confere.', 'Compare com a mesma linha dos outros papéis.')
    }
  })

  reveal.addEventListener('click', () => {
    const left = Object.keys(ERRORS).filter((error) => !found.has(error))
    left.forEach((error, i) => setTimeout(() => circle(error), i * 260))
    say('Preço, total do pedido, pagamento repetido e valor pago.', 'O DocumentFlow aponta os quatro, cada um com o valor esperado e o encontrado.')
    section.querySelector('#open').hidden = false
    section.querySelector('#open').focus({ preventScroll: true })
  })
})()
