import { useEffect, useMemo, useRef, useState } from 'react'
import { api } from '../api'
import { useAsync } from '../hooks'
import { parseLog } from '../logParse'
import { Loadable } from './Loadable'
import { LogLines } from './LogLines'

/**
 * 단계 로그 전체.
 * - GHA ##[group] 묶음은 접어서 시작 (오류가 든 묶음은 펼침)
 * - 오류 줄로 이동 (첫 오류 / 이전 / 다음)
 * - focusLine 을 주면 그 줄로 이동 (실패 분석의 "전체 로그에서 보기")
 */
export function LogViewer({
  runId,
  stageId,
  focusLine,
  originalUrl,
}: {
  runId: string
  stageId: string
  focusLine: number | null
  originalUrl: string | null
}) {
  const state = useAsync(() => api.stageLog(runId, stageId), [runId, stageId])
  return (
    <Loadable
      state={state}
      notFound={
        <p className="muted pad">
          저장된 로그가 없습니다.{' '}
          {originalUrl && (
            <a href={originalUrl} target="_blank" rel="noreferrer">
              원본에서 보기 ↗
            </a>
          )}
        </p>
      }
    >
      {(text) => <LogBody text={text} focusLine={focusLine} />}
    </Loadable>
  )
}

function LogBody({ text, focusLine }: { text: string; focusLine: number | null }) {
  const parsed = useMemo(() => parseLog(text), [text])
  const [showTime, setShowTime] = useState(false)
  const [wrap, setWrap] = useState(true)
  const [active, setActive] = useState<number | null>(null)
  const refs = useRef(new Map<number, HTMLDivElement>())

  const groupOf = useMemo(() => {
    const map = new Map<number, number>()
    parsed.lines.forEach((l) => l.groupId !== null && map.set(l.no, l.groupId))
    return map
  }, [parsed])

  const [collapsed, setCollapsed] = useState<Set<number>>(() => {
    const withError = new Set(parsed.errorLines.map((no) => groupOf.get(no)).filter((g) => g !== undefined))
    const all = new Set<number>()
    for (let g = 1; g <= parsed.groupCount; g++) if (!withError.has(g)) all.add(g)
    return all
  })

  const goTo = (no: number) => {
    const group = groupOf.get(no)
    if (group !== undefined && collapsed.has(group)) {
      setCollapsed((prev) => {
        const next = new Set(prev)
        next.delete(group)
        return next
      })
    }
    setActive(no)
  }

  useEffect(() => {
    if (active === null) return
    refs.current.get(active)?.scrollIntoView({ block: 'center', behavior: 'smooth' })
  }, [active, collapsed])

  useEffect(() => {
    if (focusLine !== null) goTo(focusLine)
  }, [focusLine])

  const errors = parsed.errorLines
  const index = active === null ? -1 : errors.indexOf(active)
  const step = (delta: number) => {
    if (errors.length === 0) return
    const next = index === -1 ? (delta > 0 ? 0 : errors.length - 1) : (index + delta + errors.length) % errors.length
    goTo(errors[next])
  }

  const toggleGroup = (g: number) =>
    setCollapsed((prev) => {
      const next = new Set(prev)
      if (next.has(g)) next.delete(g)
      else next.add(g)
      return next
    })

  return (
    <div className="viewer">
      <div className="toolbar">
        <span className={errors.length > 0 ? 'tone-fail' : 'muted'}>
          {errors.length > 0 ? `오류 줄 ${errors.length}개` : '오류 줄 없음'}
        </span>
        {errors.length > 0 && (
          <>
            <button type="button" className="btn btn-small" onClick={() => goTo(errors[0])}>
              첫 오류
            </button>
            <button type="button" className="btn btn-small" onClick={() => step(-1)} aria-label="이전 오류">
              ↑
            </button>
            <button type="button" className="btn btn-small" onClick={() => step(1)} aria-label="다음 오류">
              ↓
            </button>
          </>
        )}
        <span className="toolbar-spacer" />
        <span className="muted small">{parsed.lines.length}줄</span>
        {parsed.groupCount > 0 && (
          <button
            type="button"
            className="btn btn-small"
            onClick={() => setCollapsed(collapsed.size > 0 ? new Set() : new Set(range(parsed.groupCount)))}
          >
            {collapsed.size > 0 ? '모두 펼치기' : '모두 접기'}
          </button>
        )}
        <label className="check">
          <input type="checkbox" checked={showTime} onChange={(e) => setShowTime(e.target.checked)} /> 시각
        </label>
        <label className="check">
          <input type="checkbox" checked={wrap} onChange={(e) => setWrap(e.target.checked)} /> 줄바꿈
        </label>
      </div>
      <div className="viewer-scroll">
        <LogLines
          lines={parsed.lines}
          showTime={showTime}
          wrap={wrap}
          activeLine={active}
          collapsed={collapsed}
          onToggleGroup={toggleGroup}
          lineRef={(no) => (el: HTMLDivElement | null) => {
            if (el) refs.current.set(no, el)
            else refs.current.delete(no)
          }}
        />
      </div>
    </div>
  )
}

function range(n: number): number[] {
  return Array.from({ length: n }, (_, i) => i + 1)
}
