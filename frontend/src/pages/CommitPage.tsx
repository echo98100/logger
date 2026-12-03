import { Link, useParams } from 'react-router'
import { api } from '../api'
import { Loadable } from '../components/Loadable'
import { Section } from '../components/Section'
import { Mark, ResultLabel } from '../components/Status'
import { KindTag } from '../components/Tags'
import { TimeAgo } from '../components/Time'
import { duration, findStage, shortSha, tone } from '../format'
import { useAsync } from '../hooks'
import type { CommitTrace, RunItem } from '../types'

type Verdict = { tone: 'ok' | 'fail' | 'run' | 'idle'; title: string; detail?: string; item?: RunItem }

/** "내 커밋 배포됐어?" 에 대한 한 줄 답. */
function verdict(runs: RunItem[]): Verdict {
  const running = runs.find((i) => i.run.result === 'RUNNING')
  if (running) {
    return { tone: 'run', title: '진행 중', detail: `${running.run.pipeline} #${running.run.number} 실행 중`, item: running }
  }
  const deploys = runs.filter((i) => i.run.kind === 'DEPLOY')
  const lastDeploy = deploys.at(-1)
  if (lastDeploy && lastDeploy.run.result === 'SUCCESS') {
    return { tone: 'ok', title: '배포됨', detail: `${lastDeploy.run.pipeline} #${lastDeploy.run.number} 에서 반영`, item: lastDeploy }
  }
  const last = runs.at(-1)
  if (last && last.problem) {
    const c = last.failure?.classification
    return {
      tone: 'fail',
      title: lastDeploy ? '배포 실패' : '배포 전 단계에서 멈춤',
      detail: `${last.run.pipeline} #${last.run.number} 실패${c ? ` · ${c.title}` : ''}`,
      item: last,
    }
  }
  return { tone: 'idle', title: '배포 실행 없음', detail: '아직 배포 단계로 넘어가지 않았습니다.' }
}

export function CommitPage() {
  const { sha = '' } = useParams()
  const state = useAsync(() => api.commit(sha), [sha], 15_000)
  return (
    <Loadable
      state={state}
      notFound={
        <div className="pad">
          <h1>커밋 {shortSha(sha)} 의 실행을 찾을 수 없습니다</h1>
          <p className="muted">sha 를 확인하거나, 아직 수집되지 않았는지 확인하세요.</p>
          <Link to="/">개요로</Link>
        </div>
      }
    >
      {(trace) => <CommitBody trace={trace} />}
    </Loadable>
  )
}

function CommitBody({ trace }: { trace: CommitTrace }) {
  const head = trace.runs.find((i) => i.run.kind !== 'DEPLOY') ?? trace.runs[0]
  const v = verdict(trace.runs)
  return (
    <>
      <header className="run-head">
        <p className="crumb">
          <Link to="/">개요</Link> / 커밋
        </p>
        <div className="run-title-row">
          <h1 className="run-title mono">{shortSha(trace.sha)}</h1>
        </div>
        {head?.run.title && <p className="run-subtitle">{head.run.title}</p>}
        <p className="muted small mono">{trace.sha}</p>
        {head && (
          <p className="muted small">
            {head.run.actor ?? '-'} · {head.run.branch ?? '-'} · {head.run.repository ?? ''}
          </p>
        )}
      </header>

      <div className={`verdict tone-border-${v.tone}`}>
        <span className={`verdict-title tone-${v.tone}`}>{v.title}</span>
        {v.detail && v.item ? (
          <Link to={`/runs/${v.item.run.id}`}>{v.detail}</Link>
        ) : (
          v.detail && <span>{v.detail}</span>
        )}
      </div>

      <Section title="흐름" aside={<span className="muted small">시간순</span>}>
        <ol className="timeline">
          {trace.runs.map((item) => {
            const { run, failure } = item
            const stage = failure ? findStage(run, failure.stageId) : null
            return (
              <li key={run.id} className={`timeline-item tone-border-${tone(run.result, item.problem)}`}>
                <div className="timeline-main">
                  <KindTag kind={run.kind} />
                  <Link to={`/runs/${run.id}`} className="strong">
                    {run.pipeline} #{run.number}
                  </Link>
                  <ResultLabel result={run.result} problem={item.problem} />
                </div>
                <div className="muted small">
                  <TimeAgo iso={run.startedAt} /> · {duration(run.startedAt, run.finishedAt)}
                  {run.title && ` · ${run.title}`}
                </div>
                {failure && (
                  <p className="timeline-failure">
                    <Mark result="FAILURE" /> {stage?.name ?? failure.stageId}
                    {failure.stepName && ` › ${failure.stepName}`}:{' '}
                    {failure.classification?.title ?? (failure.analysis === 'PENDING' ? 'AI 가 원인을 찾는 중…' : '원인 분석 전')}
                  </p>
                )}
                {item.resolvedBy && (
                  <p className="tone-ok small">
                    이후 <Link to={`/runs/${item.resolvedBy.id}`}>#{item.resolvedBy.number}</Link> 성공
                  </p>
                )}
              </li>
            )
          })}
        </ol>
      </Section>
    </>
  )
}
