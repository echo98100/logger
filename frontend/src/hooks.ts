import { useEffect, useState } from 'react'

export type AsyncState<T> =
  | { status: 'loading' }
  | { status: 'error'; error: Error }
  | { status: 'success'; data: T; loadedAt: number }

/**
 * deps 가 바뀔 때마다 load 를 다시 부른다. 늦게 도착한 이전 응답은 버린다.
 * refreshMs 를 주면 그 간격으로 조용히 다시 불러온다 (화면은 이전 데이터를 유지).
 */
export function useAsync<T>(load: () => Promise<T>, deps: unknown[], refreshMs?: number): AsyncState<T> {
  const [state, setState] = useState<AsyncState<T>>({ status: 'loading' })

  useEffect(() => {
    let cancelled = false
    const run = (initial: boolean) => {
      if (initial) setState({ status: 'loading' })
      load().then(
        (data) => !cancelled && setState({ status: 'success', data, loadedAt: Date.now() }),
        (error: unknown) => {
          if (cancelled || !initial) return
          setState({ status: 'error', error: error instanceof Error ? error : new Error(String(error)) })
        },
      )
    }
    run(true)
    const timer = refreshMs ? window.setInterval(() => run(false), refreshMs) : undefined
    return () => {
      cancelled = true
      window.clearInterval(timer)
    }
  }, [...deps, refreshMs])

  return state
}

/** "n분 전" 표시가 저절로 바뀌도록 주기적으로 다시 그린다. */
export function useNow(intervalMs = 30_000): number {
  const [now, setNow] = useState(() => Date.now())
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), intervalMs)
    return () => window.clearInterval(timer)
  }, [intervalMs])
  return now
}
