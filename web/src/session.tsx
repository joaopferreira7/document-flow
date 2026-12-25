import { useQueryClient } from '@tanstack/react-query'
import { createContext, type ReactNode, useContext, useEffect, useRef, useState } from 'react'
import { listenToSession, restoreSession } from './api/client'
import type { Organization } from './api/types'

type State = { status: 'loading' } | { status: 'failed'; message: string } | { status: 'ready'; organization: Organization | null }

const SessionContext = createContext<Organization | null>(null)

/** A organização da sessão. Só existe dentro das telas que pedem login. */
export function useOrganization(): Organization {
  const organization = useContext(SessionContext)
  if (!organization) throw new Error('useOrganization fora de uma sessão')
  return organization
}

/** O perfil VIEWER só consulta. A API recusa de qualquer jeito; aqui os botões nem aparecem. */
export const useCanEdit = (): boolean => useOrganization().role !== 'VIEWER'

export function SessionProvider({ children, login }: { children: ReactNode; login: ReactNode }) {
  const queryClient = useQueryClient()
  const [state, setState] = useState<State>({ status: 'loading' })
  const current = useRef<string | null>(null)

  const restore = () => {
    setState({ status: 'loading' })
    restoreSession().catch((error: Error) => setState({ status: 'failed', message: error.message }))
  }

  useEffect(() => {
    listenToSession((organization) => {
      // outra aba pode ter entrado em outra organização: nada da anterior pode continuar na tela
      if (current.current !== (organization?.id ?? null)) queryClient.clear()
      current.current = organization?.id ?? null
      setState({ status: 'ready', organization })
    })
    restore()
  }, [queryClient])

  if (state.status === 'loading') return <p className="notice" role="status">Carregando…</p>
  if (state.status === 'failed') {
    return (
      <div className="notice">
        <p role="alert">{state.message}</p>
        <button type="button" onClick={restore}>Tentar de novo</button>
      </div>
    )
  }
  if (!state.organization) return login
  // a chave remonta as telas: sem ela, uma lista aberta seguiria com os dados da organização anterior
  return <SessionContext key={state.organization.id} value={state.organization}>{children}</SessionContext>
}
