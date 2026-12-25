import { useMutation, useQuery } from '@tanstack/react-query'
import type { ReactNode } from 'react'
import { NavLink, Outlet, Route, Routes } from 'react-router'
import { currentUserId, logout } from './api/client'
import type { Role } from './api/types'
import { loadMembers } from './findings/load'
import { Dashboard } from './pages/Dashboard'
import { Documents } from './pages/Documents'
import { Findings } from './pages/Findings'
import { Login } from './pages/Login'
import { useRunWatcher } from './runs'
import { useTitle } from './title'
import { SessionProvider, useOrganization } from './session'

const RECORDED = () => import.meta.env.VITE_RECORDED === 'true'
const SOURCE = 'https://github.com/joaopferreira7/document-flow'

const ROLE_NAME: Record<Role, string> = { OWNER: 'titular', ADMIN: 'administração', ANALYST: 'analista', VIEWER: 'consulta' }
const PAGES = [['/', 'Painel'], ['/divergencias', 'Divergências'], ['/documentos', 'Documentos']] as const

function Shell() {
  const organization = useOrganization()
  useRunWatcher()
  const me = currentUserId()
  const members = useQuery({ queryKey: ['members'], queryFn: loadMembers, enabled: me !== null, staleTime: 60_000 })
  const name = members.data?.find((m) => m.userId === me)?.fullName
  const role = ROLE_NAME[organization.role]
  const leave = useMutation({ mutationFn: logout })
  return (
    <>
      <header className="top">
        <div className="top-in">
          <span className="logo">DocumentFlow</span>
          <nav aria-label="Principal">
            {PAGES.map(([to, label]) => <NavLink key={to} to={to} end={to === '/'} data-label={label}>{label}</NavLink>)}
          </nav>
          <div className="who">
            <span className="account"><span>{organization.name}</span><span>{name ? `${name}, ${role}` : `Perfil: ${role}`}</span></span>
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
