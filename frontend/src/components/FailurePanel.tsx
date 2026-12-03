import { useMemo, useState } from 'react'
import { api } from '../api'
import { CATEGORY_HINT, CATEGORY_LABEL, findStage, tone } from '../format'
import { parseLog, type LogLine } from '../logParse'
import { useStatus } from '../status'
import type { Failure, Run, Stage } from '../types'
import { Command } from './Copy'
import { LogLines } from './LogLines'

/**
 * 실패 하나를 CI/CD 로그에 익숙하지 않은 사람도 바로 알 수 있게 보여 준다.
 * 한 줄 요약 → ① 어디서 멈췄나 → ② 로그에서 문제인 부분 → ③ 왜 실패했고 어떻게 고치나.
 */
export function FailurePanel({
  run,
  failure,
  index,
  onShowInLog,
  onAnalyzed,
}: {
  run: Run
  failure: Failure
  index: number
  onShowInLog: (stageId: string, line: number) => void
  onAnalyzed: () => void
}) {
  const c = failure.classification
  const stage = findStage(run, failure.stageId)
  const where = [stage?.name ?? failure.stageId, failure.stepName].filter(Boolean).join(' › ')
  const excerpt = useMemo(
    () => (failure.excerpt ? parseLog(failure.excerpt.text, failure.excerpt.startLine) : null),
    [failure.excerpt],
  )
  const keyLineNo = excerpt && c?.keyLine ? findKeyLine(excerpt.lines, c.keyLine) : null
  const focusLine = keyLineNo ?? excerpt?.errorLines[0] ?? failure.excerpt?.startLine ?? 1
  const [expanded, setExpanded] = useState(false)
  // 처음에는 핵심 줄(없으면 첫 오류 줄) 앞뒤만. 긴 로그에 겁먹지 않게.
  const visible = excerpt
    ? expanded
      ? excerpt.lines
      : excerpt.lines.filter((l) => l.no >= focusLine - CONTEXT_BEFORE && l.no <= focusLine + CONTEXT_AFTER)
    : []
  const hidden = excerpt ? excerpt.lines.length - visible.length : 0

  return (
    <article className="failure">
      <header className="failure-head">
        <p className="failure-eyebrow tone-fail">✗ {where} 에서 실패했어요</p>
        <h2 className="failure-title">{headline(failure)}</h2>
        {c && (
          <p className="failure-who">
            <span className={`tag tag-${c.category.toLowerCase()}`}>{CATEGORY_LABEL[c.category]}</span>{' '}
            {CATEGORY_HINT[c.category]}
          </p>
        )}
      </header>

      <section className="step">
        <h3 className="step-title">
          <span className="step-no">1</span> 어디서 멈췄나요
        </h3>
        <StepFlow run={run} stage={stage ?? null} stepName={failure.stepName} />
      </section>

      {failure.excerpt && excerpt && (
        <section className="step">
          <div className="block-head">
            <h3 className="step-title">
              <span className="step-no">2</span> 로그에서 문제인 부분
            </h3>
            <button type="button" className="link-btn" onClick={() => onShowInLog(failure.stageId, focusLine)}>
              전체 로그에서 보기 ↓
            </button>
          </div>
          <p className="step-help muted small">
            {keyLineNo
              ? '"◀ 핵심" 표시한 줄이 원인을 가장 잘 보여 줘요. 빨간 줄은 오류처럼 보이는 줄이에요.'
              : '빨간 줄이 오류처럼 보이는 줄이에요. 위에서부터 첫 빨간 줄을 먼저 보세요.'}
          </p>
          <div className="excerpt">
            <LogLines lines={visible} showTime={false} wrap keyLine={keyLineNo} />
          </div>
          {(hidden > 0 || expanded) && (
            <button type="button" className="link-btn excerpt-toggle" onClick={() => setExpanded((v) => !v)}>
              {expanded ? '핵심 부분만 보기' : `앞뒤 로그 ${hidden}줄 더 보기`}
            </button>
          )}
        </section>
      )}

      <section className="step">
        <h3 className="step-title">
          <span className="step-no">3</span> 왜 실패했고, 어떻게 고치나요
        </h3>
        <Explanation run={run} failure={failure} index={index} onAnalyzed={onAnalyzed} />
      </section>
    </article>
  )
}

function headline(failure: Failure): string {
  if (failure.classification) return failure.classification.title
  if (failure.analysis === 'PENDING') return 'AI 가 로그를 읽고 원인을 찾고 있어요…'
  return '실패했어요. 아래 로그에서 원인을 확인하세요.'
}

/** ③ 원인과 해결 방법. 분석 상태에 따라 결과·진행 중·다시 시도·버튼을 보여 준다. */
function Explanation({
  run,
  failure,
  index,
  onAnalyzed,
}: {
  run: Run
  failure: Failure
  index: number
  onAnalyzed: () => void
}) {
  const c = failure.classification
  if (c) {
    return (
      <>
        <p className="cause">{c.cause}</p>
        {c.fix.length > 0 && (
          <>
            <h4 className="sub-title">이렇게 고치세요</h4>
            <ol className="fix">
              {c.fix.map((step, i) => (
                <li key={i}>
                  <p>{step.text}</p>
                  {step.command && <Command command={step.command} />}
                </li>
              ))}
            </ol>
          </>
        )}
        {c.toCheck.length > 0 && (
          <>
            <h4 className="sub-title">같이 확인할 것</h4>
            <ul className="check-list">
              {c.toCheck.map((t, i) => (
                <li key={i}>{t}</li>
              ))}
            </ul>
          </>
        )}
        <p className="ai-note muted small">
          AI 분석 결과예요 (확신도 {Math.round(c.confidence * 100)}%). 틀릴 수 있으니 위 로그와 같이 확인하세요.
        </p>
      </>
    )
  }

  if (failure.analysis === 'PENDING') {
    return (
      <p className="pending" role="status">
        <span className="pending-dot" aria-hidden /> AI 가 로그를 읽고 있어요. 보통 10~30초 걸려요. 끝나면 자동으로
        보여요.
      </p>
    )
  }

  return (
    <div className="analyze-empty">
      {failure.analysis === 'FAILED' ? (
        <p>
          <strong className="tone-fail">AI 분석에 실패했어요.</strong> {failure.analysisNote}
        </p>
      ) : (
        <p>{failure.analysisNote ?? '아직 AI 분석 결과가 없어요. 위 로그의 빨간 줄부터 확인하거나 AI 분석을 요청하세요.'}</p>
      )}
      <AnalyzeButton
        runId={run.id}
        index={index}
        label={failure.analysis === 'FAILED' ? '다시 시도' : 'AI 로 분석하기'}
        onDone={onAnalyzed}
      />
    </div>
  )
}

function AnalyzeButton({
  runId,
  index,
  label,
  onDone,
}: {
  runId: string
  index: number
  label: string
  onDone: () => void
}) {
  const status = useStatus()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const llm = status?.llm
  const disabledReason = !llm
    ? '상태를 불러오는 중'
    : !llm.enabled
      ? 'AI 분석이 꺼져 있어요 (logger.llm.enabled, OPENAI_API_KEY)'
      : llm.remainingToday <= 0
        ? '오늘 AI 분석 횟수를 다 썼어요'
        : null

  const run = async () => {
    setBusy(true)
    setError(null)
    try {
      await api.analyze(runId, index)
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setBusy(false)
      onDone()
    }
  }

  return (
    <div className="analyze">
      <button type="button" className="btn" disabled={busy || disabledReason !== null} onClick={run}>
        {busy ? 'AI 가 읽는 중…' : label}
      </button>
      <span className="muted small">{disabledReason ?? `${llm!.model} · 오늘 ${llm!.remainingToday}회 남음`}</span>
      {error && <p className="tone-fail small">{error}</p>}
    </div>
  )
}

const CONTEXT_BEFORE = 4
const CONTEXT_AFTER = 6

/** 준비·정리용 스텝은 흐름에서 뺀다 (GHA 가 자동으로 붙이는 것) */
const NOISE_STEP = /^(Set up job|Complete job|Post )/

interface FlowItem {
  key: string
  name: string
  state: 'ok' | 'fail' | 'skip' | 'other'
}

/**
 * ① 단계 흐름: 통과한 단계 → 멈춘 단계 → 실행 안 된 단계.
 * GHA 는 실패한 job 안의 step 순서, Jenkins 는 stage 순서.
 */
function StepFlow({ run, stage, stepName }: { run: Run; stage: Stage | null; stepName: string | null }) {
  const useSteps = stage !== null && stage.children.length > 0
  const source: Stage[] = useSteps ? stage!.children.filter((s) => !NOISE_STEP.test(s.name)) : run.stages
  const items: FlowItem[] = source.map((s) => {
    const t = tone(s.result)
    return {
      key: s.id,
      name: s.name,
      state: t === 'ok' || t === 'fail' ? t : s.result === 'SKIPPED' || s.result === 'NOT_BUILT' ? 'skip' : 'other',
    }
  })
  let failedAt = items.findIndex((item) =>
    useSteps ? item.name === stepName || item.state === 'fail' : item.key === stage?.id,
  )
  if (failedAt < 0) failedAt = items.findIndex((item) => item.state === 'fail')

  if (items.length === 0 || failedAt < 0) {
    return <p className="muted">{stage?.name ?? '단계 정보가 없어요'}</p>
  }

  const before = items.slice(0, failedAt)
  const shownBefore = before.slice(-2)
  const hiddenBefore = before.length - shownBefore.length
  const after = items.slice(failedAt + 1)

  return (
    <>
      {useSteps && <p className="muted small flow-scope">{stage!.name} 안의 단계</p>}
      <ol className="flow">
        {hiddenBefore > 0 && <li className="flow-item flow-ok">✓ 앞 단계 {hiddenBefore}개 통과</li>}
        {shownBefore.map((item) => (
          <li key={item.key} className={`flow-item flow-${item.state}`}>
            {item.state === 'ok' ? '✓' : '·'} {item.name}
          </li>
        ))}
        <li className="flow-item flow-stop">
          ✗ {items[failedAt].name}
          <span className="flow-here">여기서 멈췄어요</span>
        </li>
        {after.length > 0 && <li className="flow-item flow-skip">· 이후 {after.length}단계는 실행 안 됨</li>}
      </ol>
    </>
  )
}

const TIMESTAMP = /^(\d{4}-\d{2}-\d{2}T[\d:.]+Z|\d{2}:\d{2}:\d{2})\s/

/** AI 가 짚은 줄을 발췌한 로그에서 찾는다 (타임스탬프·##[error] 표시는 빼고 비교). */
function findKeyLine(lines: LogLine[], keyLine: string): number | null {
  const key = keyLine.replace(TIMESTAMP, '').replace(/^##\[(error|warning)\]/, '').trim()
  if (!key) return null
  const exact = lines.find((l) => l.text.trim() === key)
  if (exact) return exact.no
  const partial = lines.find((l) => {
    const text = l.text.trim()
    return text.length > 0 && (text.includes(key) || (text.length >= 12 && key.includes(text)))
  })
  return partial?.no ?? null
}
