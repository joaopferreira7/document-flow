import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef } from 'react'
import { get } from './api/client'
import type { Page, Run } from './api/types'

const FAST = 2_000
const IDLE = 30_000
let expectedUntil = 0

/** Um documento acabou de ser lido: a API confere sozinha, mas alguns segundos depois. */
export function expectRun(): void {
  expectedUntil = Date.now() + 20_000
}

const isPending = (run: Run) => run.status === 'PENDING'
const options = { queryKey: ['runs'], queryFn: () => get<Page<Run>>('/reconciliation-runs', { size: 20 }) }

export function useRuns() {
  const runs = useQuery(options).data?.content
  return { running: runs?.some(isPending) ?? false, last: runs?.find((r) => r.finishedAt) }
}

/** Fica ligado em todas as telas: quando uma conferência termina, os dados mostrados já são outros. */
export function useRunWatcher(): void {
  const queryClient = useQueryClient()
  const { data } = useQuery({
    ...options,
    refetchInterval: (query) =>
      query.state.data?.content.some(isPending) || Date.now() < expectedUntil ? FAST : IDLE,
  })
  const finished = data && (data.content.find((r) => r.finishedAt)?.finishedAt ?? '')
  const seen = useRef<string | undefined>(undefined)
  useEffect(() => {
    if (finished === undefined) return
    if (seen.current !== undefined && seen.current !== finished) {
      void queryClient.invalidateQueries({ queryKey: ['summary'] })
      void queryClient.invalidateQueries({ queryKey: ['findings'] })
    }
    seen.current = finished
  }, [finished, queryClient])
}
