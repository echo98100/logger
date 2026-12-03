import { useState } from 'react'
import { Link, useParams } from 'react-router'
import { api } from '../api'
import { FailurePanel } from '../components/FailurePanel'
import { Loadable } from '../components/Loadable'
import { LogViewer } from '../components/LogViewer'
import { Section } from '../components/Section'
import { Mark } from '../components/Status'
import { KindTag } from '../components/Tags'
import { TimeAgo } from '../components/Time'
import { CommitLink, TraceChain } from '../components/Trace'
import { duration, eventLabel, RESULT_LABEL, SOURCE_LABEL, tone } from '../format'
import { useAsync, useNow } from '../hooks'
import type { RunDetail, Stage } from '../types'

export function RunDetailPage() {
  const { runId = '' } = useParams()
  const [refreshMs, setRefreshMs] = useState<number | undefined>(undefined)
  const [version, setVersion] = useState(0)
  const state = useAsync(() => api.run(runId), [runId, version], refreshMs)
  if (state.status === 'success') {
    // AI 분석 중이면 자주, 실행 중이면 가끔 다시 불러온다
    const next = state.data.failures.some((f) => f.analysis === 'PENDING')
      ? 3_000
      : state.data.run.result === 'RUNNING'
        ? 10_000
        : undefined
    if (next !== refreshMs) setRefreshMs(next)
  }

  return (
    <Loadable
      state={state}
      notFound={
        <div className="pad">
          <h1>실행을 찾을 수 없습니다</h1>
          <p className="muted">보관 기간이 지났거나 서버가 다시 시작되어 사라졌을 수 있습니다.</p>
          <Link to="/">개요로</Link>
        </div>
      }
    >
      {(detail) => (
        <RunDetailBody key={detail.run.id} detail={detail} onChanged={() => setVersion((v) => v + 1)} />
      )}
    </Loadable>
  )
}

function defaultStage(detail: RunDetail): string | null {
  const failed = detail.failures[0]?.stageId
  if (failed) return failed
  const bad = detail.run.stages.find((s) => tone(s.result) === 'fail' || s.result === 'RUNNING')
  return bad?.id ?? detail.run.stages[0]?.id ?? null
}

function RunDetailBody({ detail, onChanged }: { detail: RunDetail; onChanged: () => void }) {
  const { run, failures } = detail
  const [stageId, setStageId] = useState<string | null>(() => defaultStage(detail))
  const [focus, setFocus] = useState<{ line: number; seq: number } | null>(null)

  const showInLog = (target: string, line: number) => {
    setStageId(target)
    setFocus((prev) => ({ line, seq: (prev?.seq ?? 0) + 1 }))
    document.getElementById('log')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
  }

  const stage = run.stages.find((s) => s.id === stageId) ?? null

  return (
    <>
      <RunHeader detail={detail} />
      <Notices detail={detail} />

      {failures.map((f, i) => (
        <FailurePanel key={i} run={run} failure={f} index={i} onShowInLog={showInLog} onAnalyzed={onChanged} />
      ))}

      {detail.trace.length > 1 && (
        <Section
          title="이 커밋의 흐름"
          aside={
            run.traceSha && (
              <Link to={`/commits/${run.traceSha}`} className="small">
                커밋 화면 →
              </Link>
            )
          }
        >
          <TraceChain items={detail.trace} currentId={run.id} />
        </Section>
      )}

      <div className="split">
        <Section title="단계">
          <StageList stages={run.stages} selected={stageId} onSelect={setStageId} failedIds={failures.map((f) => f.stageId)} />
        </Section>
        <Section
          id="log"
          title={stage ? `로그 · ${stage.name}` : '로그'}
          aside={
            run.url && (
              <a href={run.url} target="_blank" rel="noreferrer" className="small">
                원본에서 보기 ↗
              </a>
            )
          }
        >
          {stageId ? (
            <LogViewer
              key={`${run.id}-${stageId}-${focus?.seq ?? 0}`}
              runId={run.id}
              stageId={stageId}
              focusLine={focus?.line ?? null}
              originalUrl={run.url}
            />
          ) : (
            <p className="empty">단계 정보가 없습니다.</p>
          )}
        </Section>
      </div>
    </>
  )
}

function RunHeader({ detail }: { detail: RunDetail }) {
  const { run, problem } = detail
  const now = useNow(5_000)
  return (
    <header className="run-head">
      <p className="crumb">
        <Link to="/">개요</Link> / <Link to={`/runs?source=${run.source}`}>{SOURCE_LABEL[run.source]}</Link> /{' '}
        {run.pipeline}
      </p>
      <div className="run-title-row">
        <h1 className="run-title">
          {run.pipeline} <span className="muted">#{run.number}</span>
        </h1>
        <span className={`run-result tone-${tone(run.result, problem)}`}>
          <Mark result={run.result} problem={problem} /> {RESULT_LABEL[run.result]}
        </span>
      </div>
      {run.title && <p className="run-subtitle">{run.title}</p>}
      <dl className="meta">
        <div>
          <dt>종류</dt>
          <dd>
            <KindTag kind={run.kind} />
          </dd>
        </div>
        {run.repository && (
          <div>
            <dt>저장소</dt>
            <dd>{run.repository}</dd>
          </div>
        )}
        <div>
          <dt>브랜치</dt>
          <dd>{run.branch ?? '-'}</dd>
        </div>
        <div>
          <dt>커밋</dt>
          <dd>
            <CommitLink sha={run.traceSha ?? run.commitSha} />
          </dd>
        </div>
        <div>
          <dt>실행한 사람</dt>
          <dd>{run.actor ?? '-'}</dd>
        </div>
        <div>
          <dt>계기</dt>
          <dd>{eventLabel(run.event)}</dd>
        </div>
        <div>
          <dt>시작</dt>
          <dd>
            <TimeAgo iso={run.startedAt} />
          </dd>
        </div>
        <div>
          <dt>소요</dt>
          <dd>
            {duration(run.startedAt, run.finishedAt, now)}
            {run.result === 'RUNNING' && ' (진행 중)'}
          </dd>
        </div>
      </dl>
    </header>
  )
}

/** "이미 해결됐나 / 아직 깨져 있나 / 반복되나" 를 실패 분석보다 먼저 알려 준다. */
function Notices({ detail }: { detail: RunDetail }) {
  const { run, problem, resolvedBy, latestOfPipeline, recurrences } = detail
  if (!problem) return null
  const stillFailing = !resolvedBy && latestOfPipeline && tone(latestOfPipeline.result) === 'fail'

  return (
    <div className="notices">
      {resolvedBy && (
        <p className="notice notice-ok">
          <strong>이미 해결됐을 수 있습니다.</strong> 이후{' '}
          <Link to={`/runs/${resolvedBy.id}`}>#{resolvedBy.number}</Link> 이 성공했습니다 (
          <TimeAgo iso={resolvedBy.startedAt} />
          ).
        </p>
      )}
      {stillFailing && latestOfPipeline && (
        <p className="notice notice-fail">
          <strong>아직 실패 중입니다.</strong> 최신 실행{' '}
          <Link to={`/runs/${latestOfPipeline.id}`}>#{latestOfPipeline.number}</Link> 도 실패했습니다 (
          <TimeAgo iso={latestOfPipeline.startedAt} />
          ).
        </p>
      )}
      {recurrences.length > 0 && (
        <div className="notice">
          <p>
            <strong>같은 원인으로 {recurrences.length}번 더 실패했습니다.</strong> 일시적인 문제가 아니라 반복되는
            문제입니다.
          </p>
          <ul className="inline-list">
            {recurrences.map((item) => (
              <li key={item.run.id}>
                <Link to={`/runs/${item.run.id}`}>
                  {item.run.pipeline} #{item.run.number}
                </Link>{' '}
                <span className="muted small">
                  <TimeAgo iso={item.run.startedAt} />
                </span>
              </li>
            ))}
          </ul>
        </div>
      )}
      {run.result === 'NOT_BUILT' && (
        <p className="notice">
          이 실행은 실패로 끝나지 않고 <strong>건너뛰었습니다</strong>. 그동안 변경 사항이 반영되지 않았습니다.
        </p>
      )}
    </div>
  )
}

function StageList({
  stages,
  selected,
  onSelect,
  failedIds,
}: {
  stages: Stage[]
  selected: string | null
  onSelect: (id: string) => void
  failedIds: string[]
}) {
  const now = useNow(5_000)
  if (stages.length === 0) return <p className="empty">단계 정보가 없습니다.</p>
  return (
    <ol className="stages">
      {stages.map((stage) => {
        const problem = failedIds.includes(stage.id)
        const showSteps = stage.children.length > 0 && (selected === stage.id || problem)
        return (
          <li key={stage.id}>
            <button
              type="button"
              className={`stage ${selected === stage.id ? 'selected' : ''}`}
              onClick={() => onSelect(stage.id)}
              aria-pressed={selected === stage.id}
            >
              <Mark result={stage.result} problem={problem} />
              <span className="stage-name">{stage.name}</span>
              <span className="muted small">
                {stage.result === 'SKIPPED' ? '건너뜀' : duration(stage.startedAt, stage.finishedAt, now)}
              </span>
            </button>
            {showSteps && (
              <ol className="steps">
                {stage.children.map((step) => (
                  <li key={step.id} className={tone(step.result) === 'fail' ? 'tone-fail' : undefined}>
                    <Mark result={step.result} /> {step.name}
                    {step.result !== 'SKIPPED' && (
                      <span className="muted small"> {duration(step.startedAt, step.finishedAt, now)}</span>
                    )}
                  </li>
                ))}
              </ol>
            )}
          </li>
        )
      })}
    </ol>
  )
}

