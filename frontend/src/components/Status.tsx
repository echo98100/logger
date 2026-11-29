import { RESULT_LABEL, tone } from '../format'
import type { RunResult } from '../types'

const GLYPH = { ok: '✓', fail: '✕', run: '●', idle: '–' } as const

/** 결과 기호 (✓ ✕ ● –). 색은 성공=초록, 실패=빨강, 나머지는 흑백. */
export function Mark({ result, problem = false }: { result: RunResult; problem?: boolean }) {
  const t = tone(result, problem)
  return (
    <span className={`mark tone-${t}`} aria-hidden="true">
      {GLYPH[t]}
    </span>
  )
}

/** 결과 기호 + 글자. */
export function ResultLabel({ result, problem = false }: { result: RunResult; problem?: boolean }) {
  const t = tone(result, problem)
  return (
    <span className={`result tone-${t}`}>
      <Mark result={result} problem={problem} />
      {RESULT_LABEL[result]}
    </span>
  )
}
