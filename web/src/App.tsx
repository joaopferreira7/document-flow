import { useMutation } from '@tanstack/react-query'
import type { ReactNode } from 'react'
import { NavLink, Outlet, Route, Routes } from 'react-router'
import { logout } from './api/client'
import { Dashboard } from './pages/Dashboard'
import { Documents } from './pages/Documents'
import { Findings } from './pages/Findings'
import { Login } from './pages/Login'
import { useRunWatcher } from './runs'
import { useTitle } from './title'
import { SessionProvider, useOrganization } from './session'

const RECORDED = () => import.meta.env.VITE_RECORDED === 'true'
const SOURCE = 'https://github.com/joaopferreira7/document-flow'

function Shell() {
  const organization = useOrganization()
  useRunWatcher()
  const leave = useMutation({ mutationFn: logout })
  return (
    <>
      <header className="top">
        <div className="top-in">
          <span className="logo">DocumentFlow</span>
          <nav aria-label="Principal">
            <NavLink to="/" end>Painel</NavLink>
            <NavLink to="/divergencias">Divergências</NavLink>
            <NavLink to="/documentos">Documentos</NavLink>
          </nav>
          <div className="who">
            <span>{organization.name}</span>
            {RECORDED()
              ? <a href="/">Voltar ao início</a>
              : <button type="button" className="link" disabled={leave.isPending} onClick={() => leave.mutate()}>Sair</button>}
          </div>
        </div>
        {leave.error && <p className="error top-error" role="alert">{leave.error.message}</p>}
      </header>
      {RECORDED() && (
        <p className="recorded">Demonstração só de leitura, com dados inventados e respostas gravadas da API. O <a href={SOURCE}>código da API</a> está no GitHub.</p>
      )}
      <Outlet />
    </>
  )
}

function NotFound() {
  useTitle('Página não encontrada')
  return <main><h1>Página não encontrada</h1></main>
}

export function App(): ReactNode {
  return (
    <SessionProvider login={<Login />}>
      <Routes>
        <Route element={<Shell />}>
          <Route index element={<Dashboard />} />
          <Route path="divergencias" element={<Findings />} />
          <Route path="documentos" element={<Documents />} />
          <Route path="*" element={<NotFound />} />
        </Route>
      </Routes>
    </SessionProvider>
  )
}
