import { useSearchParams } from 'react-router'
import { api } from '../api'
import { Loadable } from '../components/Loadable'
import { RunTable } from '../components/RunTable'
import { useAsync } from '../hooks'

const FILTERS = {
  source: [
    ['', '전체 출처'],
    ['github-actions', 'GitHub Actions'],
    ['jenkins', 'Jenkins'],
  ],
  result: [
    ['', '전체 결과'],
    ['FAILURE', '실패'],
    ['SUCCESS', '성공'],
    ['RUNNING', '실행 중'],
    ['NOT_BUILT', '건너뜀'],
  ],
} as const

export function RunsPage() {
  const [params, setParams] = useSearchParams()
  const query = Object.fromEntries([...params.entries()].filter(([, v]) => v))
  const key = new URLSearchParams(query).toString()
  const state = useAsync(() => api.runs(query), [key], 30_000)

  const set = (name: string, value: string) => {
    const next = new URLSearchParams(params)
    if (value) next.set(name, value)
    else next.delete(name)
    setParams(next, { replace: true })
  }

  return (
    <>
      <div className="page-head">
        <h1>실행 목록</h1>
      </div>
      <div className="filters">
        {(['source', 'result'] as const).map((name) => (
          <select key={name} value={params.get(name) ?? ''} onChange={(e) => set(name, e.target.value)}>
            {FILTERS[name].map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
        ))}
        <input
          type="search"
          placeholder="커밋 sha"
          defaultValue={params.get('sha') ?? ''}
          onChange={(e) => set('sha', e.target.value.trim())}
          className="mono"
        />
      </div>
      <Loadable state={state}>
        {(runs) =>
          runs.length === 0 ? <p className="empty">조건에 맞는 실행이 없습니다.</p> : <RunTable runs={runs} />
        }
      </Loadable>
    </>
  )
}
