import { createContext, useContext } from 'react'
import type { Status } from './types'

/** /api/status 결과. 화면 어디서나 LLM 켜짐 여부 등을 볼 수 있게. */
export const StatusContext = createContext<Status | null>(null)

export function useStatus(): Status | null {
  return useContext(StatusContext)
}
