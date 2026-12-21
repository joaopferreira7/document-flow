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
            <button type="button" className="link" disabled={leave.isPending} onClick={() => leave.mutate()}>Sair</button>
          </div>
        </div>
        {leave.error && <p className="error top-error" role="alert">{leave.error.message}</p>}
      </header>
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
