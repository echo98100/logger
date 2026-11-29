import type { ReactNode } from 'react'
import { ApiError } from '../api'
import type { AsyncState } from '../hooks'

/** 로딩·오류·성공 상태를 같은 모양으로 보여 준다. */
export function Loadable<T>({
  state,
  notFound,
  children,
}: {
  state: AsyncState<T>
  notFound?: ReactNode
  children: (data: T) => ReactNode
}) {
  if (state.status === 'loading') return <p className="muted pad">불러오는 중…</p>
  if (state.status === 'error') {
    if (notFound && state.error instanceof ApiError && state.error.status === 404) return <>{notFound}</>
    return <p className="tone-fail pad">불러오지 못했습니다: {state.error.message}</p>
  }
  return <>{children(state.data)}</>
}
