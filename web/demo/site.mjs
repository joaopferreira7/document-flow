// Põe a página de apresentação na raiz de dist; as telas entram depois, em dist/app.
import { cpSync, rmSync } from 'node:fs'

const dist = new URL('../dist/', import.meta.url)
rmSync(dist, { recursive: true, force: true })
cpSync(new URL('../../landing/site/', import.meta.url), dist, { recursive: true })
