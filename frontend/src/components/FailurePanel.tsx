import { useMemo } from 'react'
import { CATEGORY_HINT, findStage } from '../format'
import { parseLog } from '../logParse'
import type { Failure, Run } from '../types'
import { Command } from './Copy'
import { LogLines } from './LogLines'
import { CategoryTag } from './Tags'

/**
 * 실패 하나의 분석: 무엇이 → 어디서 → 왜 → 어떻게 고치나 → 해당 로그.
 * 들어온 사람이 가장 먼저 보는 영역이라 맨 위에 크게 둔다.
 */
export function FailurePanel({
  run,
  failure,
  onShowInLog,
}: {
  run: Run
  failure: Failure
  onShowInLog: (stageId: string, line: number) => void
}) {
  const c = failure.classification
  const stage = findStage(run, failure.stageId)
  const where = [stage?.name ?? failure.stageId, failure.stepName].filter(Boolean).join(' › ')
  const excerpt = useMemo(
    () => (failure.excerpt ? parseLog(failure.excerpt.text, failure.excerpt.startLine) : null),
    [failure.excerpt],
  )

  return (
    <article className="failure">
      <header className="failure-head">
        <div>
          <p className="failure-eyebrow tone-fail">실패 원인</p>
          <h2 className="failure-title">{c ? c.title : '알려진 패턴이 아닌 실패'}</h2>
        </div>
        <CategoryTag category={c?.category ?? null} />
      </header>

      <dl className="facts">
        <dt>어디서</dt>
        <dd>{where}</dd>
        <dt>판단</dt>
        <dd>{CATEGORY_HINT[c?.category ?? 'UNKNOWN']}</dd>
        {c && (
          <>
            <dt>근거</dt>
            <dd className="muted">
              {c.by === 'RULE' ? `규칙 ${c.ruleId}` : `LLM 분석 (확신도 ${Math.round(c.confidence * 100)}%)`}
            </dd>
          </>
        )}
      </dl>

      {c ? (
        <>
          <div className="block">
            <h3>원인</h3>
            <p>{c.cause}</p>
          </div>
          {c.fix.length > 0 && (
            <div className="block">
              <h3>해결 방법</h3>
              <ol className="fix">
                {c.fix.map((step, i) => (
                  <li key={i}>
                    <p>{step.text}</p>
                    {step.command && <Command command={step.command} />}
                  </li>
                ))}
              </ol>
            </div>
          )}
          {c.toCheck.length > 0 && (
            <div className="block">
              <h3>주의</h3>
              <ul className="check-list">
                {c.toCheck.map((t, i) => (
                  <li key={i}>{t}</li>
                ))}
              </ul>
            </div>
          )}
        </>
      ) : (
        <div className="block">
          <p>
            규칙에 맞는 실패가 아니어서 자동 분석 결과가 없습니다. 아래 오류 로그에서 빨간 줄부터 확인하세요.
          </p>
          <button type="button" className="btn" disabled title="4단계에서 추가 예정">
            LLM 으로 분석 (준비 중)
          </button>
        </div>
      )}

      {failure.excerpt && excerpt && (
        <div className="block">
          <div className="block-head">
            <h3>오류 로그</h3>
            <button
              type="button"
              className="link-btn"
              onClick={() => onShowInLog(failure.stageId, firstError(excerpt.errorLines, failure.excerpt!.startLine))}
            >
              전체 로그에서 보기 ↓
            </button>
          </div>
          <div className="excerpt">
            <LogLines lines={excerpt.lines} showTime={false} wrap />
          </div>
        </div>
      )}
    </article>
  )
}

function firstError(errorLines: number[], fallback: number): number {
  return errorLines[0] ?? fallback
}
