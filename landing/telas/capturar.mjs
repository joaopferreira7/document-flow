// Fotografa as telas de verdade para a página de apresentação, com os dados de exemplo gravados em web/src/demo.
// Uso, dentro de web/: npm i --no-save playwright-core && node ../landing/telas/capturar.mjs
// Precisa do Chrome e do FFmpeg. No fim, mostra onde ficou cada valor: são os números de CELLS em landing/site/open.js.
import { execFileSync } from 'node:child_process'
import { mkdtempSync } from 'node:fs'
import { createRequire } from 'node:module'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

const web = fileURLToPath(new URL('../../web/', import.meta.url))
const out = fileURLToPath(new URL('../site/assets/telas/', import.meta.url))
const load = (name) => import(pathToFileURL(createRequire(join(process.env.TOOLS ?? web, 'x.js')).resolve(name)))
const { chromium } = (await load('playwright-core')).default
const { createServer } = await import(pathToFileURL(join(web, 'node_modules/vite/dist/node/index.js')))

const vite = await createServer({ root: web, configFile: join(web, 'vite.config.ts'), logLevel: 'error', server: { port: 5199 } })
await vite.listen()
const { recordedApi } = await vite.ssrLoadModule('/src/demo/server.ts')
const browser = await chromium.launch({ channel: 'chrome' })
const folder = mkdtempSync(join(tmpdir(), 'telas-'))

/** O que a API responde a uma organização nova, que ainda não enviou nada. */
function nothingYet(url) {
  if (url.includes('/reports/summary')) {
    return Response.json({ total: 0, bySeverity: ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW'].map((severity) => ({ severity, total: 0 })), byRule: [], bySupplier: [], byMonth: [] })
  }
  if (url.includes('/auth/') || url.includes('/members')) return recordedApi(url)
  return Response.json({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 })
}

async function shoot(name, path, api, view, area, open) {
  const page = await browser.newPage({ viewport: view, deviceScaleFactor: 2, reducedMotion: 'reduce' })
  await page.route('**/api/v1/**', async (route) => {
    const response = await api(route.request().url(), { method: route.request().method() })
    await route.fulfill({ status: response.status, headers: Object.fromEntries(response.headers), body: await response.text() })
  })
  await page.goto(`http://localhost:5199${path}`)
  await page.waitForLoadState('networkidle')
  await page.evaluate(() => document.fonts.ready)
  if (open) await page.locator(open).first().click()
  const clip = area ? await page.evaluate(area) : { x: 0, y: 0, ...view }
  const png = join(folder, `${name}.png`)
  await page.screenshot({ path: png, clip, fullPage: true })
  execFileSync('ffmpeg', ['-v', 'error', '-y', '-i', png, '-c:v', 'libwebp', '-quality', '86', '-compression_level', '6', join(out, `${name}.webp`)])
  const cells = await page.evaluate((clip) => [...document.querySelectorAll('table[aria-label="Pedido, nota e pagamento"] tbody :is(th, td) > div')].map((cell) => {
    const range = document.createRange()
    range.selectNodeContents(cell.querySelector('.wrong')?.lastChild ?? cell.firstChild)
    const box = (r) => [(r.left - clip.x) / clip.width, (r.top + scrollY - clip.y) / clip.height, r.width / clip.width, r.height / clip.height].map((n) => +n.toFixed(4))
    return { value: box(range.getBoundingClientRect()), cell: box(cell.getBoundingClientRect()) }
  }), clip)
  console.log(name, `${clip.width}x${clip.height}`, cells.length ? JSON.stringify(cells) : '')
  await page.close()
}

const WIDE = { width: 960, height: 500 }, TALL = { width: 390, height: 844 }, SIZE = { width: 390, height: 400 }
await shoot('comeco', '/', nothingYet, WIDE)
await shoot('painel', '/', recordedApi, WIDE)
await shoot('divergencia', '/divergencias', recordedApi, WIDE)
const from = (selector, up) => `(() => ({ x: 0, y: Math.round(document.querySelector('${selector}').getBoundingClientRect().top + scrollY - ${up}), width: ${SIZE.width}, height: ${SIZE.height} }))()`
await shoot('comeco-cel', '/', nothingYet, TALL, from('main h1', 24))
await shoot('painel-cel', '/', recordedApi, TALL, from('main section h2', 24))
await shoot('divergencia-cel', '/divergencias', recordedApi, TALL, from('.detail', 20), '.split-list button')
await browser.close()
await vite.close()
