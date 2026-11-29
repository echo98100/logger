import type { CommitTrace, Overview, Run, RunDetail, Status } from './types'

// 경로 앞에 "/" 를 붙이지 않는다 → <base href> 기준으로 요청된다 (/ci/api/... 등).

export class ApiError extends Error {
  readonly status: number

  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

async function request(path: string, accept: string): Promise<Response> {
  const response = await fetch(path, { headers: { Accept: accept } })
  if (!response.ok) {
    throw new ApiError(response.status, `${response.status} ${response.statusText}`)
  }
  return response
}

async function getJson<T>(path: string): Promise<T> {
  return (await request(path, 'application/json')).json() as Promise<T>
}

const enc = encodeURIComponent

export const api = {
  status: () => getJson<Status>('api/status'),
  overview: () => getJson<Overview>('api/overview'),
  runs: (params: Record<string, string> = {}) => {
    const query = new URLSearchParams(params).toString()
    return getJson<Run[]>(`api/runs${query ? `?${query}` : ''}`)
  },
  run: (id: string) => getJson<RunDetail>(`api/runs/${enc(id)}`),
  commit: (sha: string) => getJson<CommitTrace>(`api/commits/${enc(sha)}`),
  stageLog: async (runId: string, stageId: string) =>
    (await request(`api/runs/${enc(runId)}/stages/${enc(stageId)}/log`, 'text/plain')).text(),
}
