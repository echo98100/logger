import { useNavigate } from 'react-router'
import { duration, eventLabel, KIND_LABEL } from '../format'
import type { Run } from '../types'
import { ResultLabel } from './Status'
import { TimeAgo } from './Time'
import { CommitLink } from './Trace'

/** 실행 목록 표. 행을 누르면 상세로 간다. */
export function RunTable({ runs }: { runs: Run[] }) {
  const navigate = useNavigate()
  return (
    <div className="table-scroll">
      <table className="table">
      <thead>
        <tr>
          <th>결과</th>
          <th>파이프라인</th>
          <th>내용</th>
          <th className="hide-sm">커밋</th>
          <th className="hide-sm">계기</th>
          <th>시작</th>
          <th className="hide-sm num">소요</th>
        </tr>
      </thead>
      <tbody>
        {runs.map((run) => (
          <tr key={run.id} className="row-link" onClick={() => navigate(`/runs/${run.id}`)}>
            <td>
              <ResultLabel result={run.result} />
            </td>
            <td>
              <span className="strong">
                {run.pipeline} #{run.number}
              </span>
              <div className="muted small">{KIND_LABEL[run.kind]}</div>
            </td>
            <td className="cell-title">
              <div className="ellipsis">{run.title ?? '-'}</div>
              <div className="muted small">
                {run.branch ?? '-'}
                {run.actor && ` · ${run.actor}`}
              </div>
            </td>
            <td className="hide-sm" onClick={(e) => e.stopPropagation()}>
              <CommitLink sha={run.traceSha ?? run.commitSha} />
            </td>
            <td className="hide-sm">{eventLabel(run.event)}</td>
            <td>
              <TimeAgo iso={run.startedAt} />
            </td>
            <td className="hide-sm num">{duration(run.startedAt, run.finishedAt)}</td>
          </tr>
        ))}
      </tbody>
      </table>
    </div>
  )
}
