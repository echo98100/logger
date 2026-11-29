import { Link } from 'react-router'
import { KIND_LABEL, shortSha, tone } from '../format'
import type { RunItem } from '../types'
import { Mark } from './Status'
import { TimeAgo } from './Time'

/** 같은 커밋의 실행을 시간순으로 이어 보여 준다: [빌드 ✓] → [배포 ✕] */
export function TraceChain({ items, currentId }: { items: RunItem[]; currentId?: string }) {
  return (
    <ol className="trace">
      {items.map((item, i) => {
        const { run } = item
        const t = tone(run.result, item.problem)
        return (
          <li key={run.id} className="trace-item">
            {i > 0 && (
              <span className="trace-arrow" aria-hidden="true">
                →
              </span>
            )}
            <Link
              to={`/runs/${run.id}`}
              className={`trace-box tone-border-${t} ${run.id === currentId ? 'current' : ''}`}
              aria-current={run.id === currentId ? 'page' : undefined}
            >
              <span className="trace-kind">{KIND_LABEL[run.kind]}</span>
              <span className="trace-name">
                <Mark result={run.result} problem={item.problem} /> {run.pipeline} #{run.number}
              </span>
              <span className="trace-meta muted">
                <TimeAgo iso={run.startedAt} />
                {item.failure?.classification && ` · ${item.failure.classification.title}`}
              </span>
            </Link>
          </li>
        )
      })}
    </ol>
  )
}

export function CommitLink({ sha }: { sha: string | null }) {
  if (!sha) return <span className="muted">-</span>
  return (
    <Link to={`/commits/${sha}`} className="mono" title={sha}>
      {shortSha(sha)}
    </Link>
  )
}
