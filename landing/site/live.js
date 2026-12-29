// Liga as cenas antes da primeira pintura. Se viesse depois, a página mudaria de altura com a pessoa já nela
// e o "voltar" do navegador cairia no lugar errado. A Vercel bloqueia script dentro do HTML, por isso o arquivo.
if (!matchMedia('(prefers-reduced-motion: reduce)').matches) document.documentElement.classList.add('live')
