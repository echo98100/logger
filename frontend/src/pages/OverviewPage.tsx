import { Link } from 'react-router'
import { api } from '../api'
import { Loadable } from '../components/Loadable'
import { Section } from '../components/Section'
import { Mark, ResultLabel } from '../components/Status'
import { CategoryTag, KindTag } from '../components/Tags'
import { TimeAgo } from '../components/Time'
import { CommitLink } from '../components/Trace'
import { findStage, formatClock, since, SOURCE_LABEL } from '../format'
import { useAsync, useNow } from '../hooks'
import type { Overview, PipelineStatus, RunItem } from '../types'

const REFRESH_MS = 30_000

/** 같은 파이프라인에서 같은 원인(오류 구간이 같음)으로 난 실패는 한 줄로 묶는다. */
interface ProblemGroup {
  key: string
  latest: RunItem
  count: number
  firstAt: string | null
}

function groupProblems(items: RunItem[]): ProblemGroup[] {
  const groups = new Map<string, ProblemGroup>()
  for (const item of items) {
    const signature = item.failure?.signature
    const key = signature
      ? `${item.run.source}|${item.run.repository}|${item.run.pipeline}|${signature}`
      : item.run.id
    const group = groups.get(key)
    if (group) {
      group.count += 1
      group.firstAt = item.run.startedAt
    } else {
      groups.set(key, { key, latest: item, count: 1, firstAt: item.run.startedAt })
    }
  }
  return [...groups.values()]
}

export function OverviewPage() {
  const state = useAsync(api.overview, [], REFRESH_MS)
  return (
    <>
      <div className="page-head">
        <h1>개요</h1>
        {state.status === 'success' && (
          <span className="muted small">
            {formatClock(state.loadedAt)} 기준 · 30초마다 갱신
          </span>
        )}
      </div>
      <Loadable state={state}>{(o) => <OverviewBody overview={o} />}</Loadable>
    </>
  )
}

function OverviewBody({ overview }: { overview: Overview }) {
  const { stats } = overview
  const groups = groupProblems(overview.recentProblems)
  const open = groups.filter((g) => !g.latest.resolvedBy)
  const resolved = groups.filter((g) => g.latest.resolvedBy)

  return (
    <>
      <div className="stats">
        <div className="stat">
          <span className="stat-label">지금 실패 중인 파이프라인</span>
          <span className={`stat-value ${stats.failingPipelines > 0 ? 'tone-fail' : 'tone-ok'}`}>
            {stats.failingPipelines}
          </span>
        </div>
        <div className="stat">
          <span className="stat-label">최근 {stats.windowHours}시간 실행</span>
          <span className="stat-value">{stats.runs}</span>
        </div>
        <div className="stat">
          <span className="stat-label">최근 {stats.windowHours}시간 실패</span>
          <span className="stat-value">{stats.problems}</span>
        </div>
      </div>

      <Section title="해결이 필요한 실패" aside={<span className="muted small">{open.length}건</span>}>
        {open.length === 0 ? (
          <p className="empty">지금 해결이 필요한 실패가 없습니다.</p>
        ) : (
          <ul className="problems">
            {open.map((g) => (
              <ProblemRow key={g.key} group={g} />
            ))}
          </ul>
        )}
      </Section>

      <Section title="파이프라인 상태">
        <PipelineTable pipelines={overview.pipelines} />
      </Section>

      {resolved.length > 0 && (
        <Section title="최근 해결된 실패" aside={<span className="muted small">이후 실행에서 성공</span>}>
          <ul className="problems resolved">
            {resolved.map((g) => (
              <ProblemRow key={g.key} group={g} />
            ))}
          </ul>
        </Section>
      )}
    </>
  )
}

function ProblemRow({ group }: { group: ProblemGroup }) {
  const { run, failure, resolvedBy } = group.latest
  const c = failure?.classification ?? null
  const stage = failure ? findStage(run, failure.stageId) : null
  const where = [stage?.name, failure?.stepName].filter(Boolean).join(' › ')

  return (
    <li className="problem">
      <Link to={`/runs/${run.id}`} className="problem-main">
        <span className="problem-title">
          <Mark result={resolvedBy ? 'SKIPPED' : run.result} problem={!resolvedBy} />
          {c
            ? c.title
            : failure?.analysis === 'PENDING'
              ? `${where || '실행'} 실패 · AI 가 원인을 찾는 중…`
              : `${where || '실행'} 에서 실패했어요`}
        </span>
        <span className="problem-where">
          {run.pipeline} #{run.number}
          {where && ` · ${where}`}
        </span>
      </Link>
      <div className="problem-meta">
        {c && <CategoryTag category={c.category} />}
        {group.count > 1 && (
          <span className="tag tag-plain" title="같은 원인으로 반복된 횟수">
            {group.count}회 반복
          </span>
        )}
        <span className="muted small">
          <CommitLink sha={run.traceSha ?? run.commitSha} />
          {run.branch && ` · ${run.branch}`}
          {run.actor && ` · ${run.actor}`}
        </span>
        <span className="problem-time small">
          {resolvedBy ? (
            <span className="tone-ok">
              #{resolvedBy.number} 성공 · <TimeAgo iso={resolvedBy.startedAt} />
            </span>
          ) : (
            <TimeAgo iso={run.startedAt} />
          )}
        </span>
      </div>
    </li>
  )
}

function PipelineTable({ pipelines }: { pipelines: PipelineStatus[] }) {
  const now = useNow()
  return (
    <div className="table-scroll">
      <table className="table">
      <thead>
        <tr>
          <th>상태</th>
          <th>파이프라인</th>
          <th className="hide-sm">종류</th>
          <th className="hide-sm">마지막 실행</th>
          <th>연속 실패</th>
        </tr>
      </thead>
      <tbody>
        {pipelines.map((p) => {
          const { run, problem } = p.latest
          return (
            <tr key={`${p.source}|${p.repository}|${p.pipeline}`}>
              <td>
                <ResultLabel result={run.result} problem={problem} />
              </td>
              <td>
                <Link to={`/runs/${run.id}`} className="strong">
                  {p.pipeline}
                </Link>
                <div className="muted small">{p.repository ?? SOURCE_LABEL[p.source]}</div>
              </td>
              <td className="hide-sm">
                <KindTag kind={p.kind} />
              </td>
              <td className="hide-sm">
                #{run.number} · <TimeAgo iso={run.startedAt} />
              </td>
              <td>
                {p.consecutiveProblems > 0 ? (
                  <span className="tone-fail">
                    {p.consecutiveProblems}회 · {since(p.problemSince, now)}
                  </span>
                ) : (
                  <span className="muted">-</span>
                )}
              </td>
            </tr>
          )
        })}
      </tbody>
      </table>
    </div>
  )
}
