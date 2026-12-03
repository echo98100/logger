import type { Ref } from 'react'
import type { LogLine } from '../logParse'

/** 줄 번호가 달린 로그 줄 목록. 오류 줄은 빨간 표시. */
export function LogLines({
  lines,
  showTime,
  wrap,
  activeLine,
  keyLine,
  collapsed,
  onToggleGroup,
  lineRef,
}: {
  lines: LogLine[]
  showTime: boolean
  wrap: boolean
  activeLine?: number | null
  /** 원인을 가장 잘 보여 주는 줄 (AI 가 짚은 줄). 강조하고 표시를 붙인다 */
  keyLine?: number | null
  /** 접힌 묶음 id. 묶음 안 줄은 숨긴다 (묶음 첫 줄은 보임) */
  collapsed?: Set<number>
  onToggleGroup?: (groupId: number) => void
  lineRef?: (no: number) => Ref<HTMLDivElement> | undefined
}) {
  return (
    <div className={`log ${wrap ? 'log-wrap' : ''}`} role="log">
      {lines.map((line) => {
        if (line.groupId !== null && collapsed?.has(line.groupId)) return null
        const isOpen = line.opensGroup !== null && !collapsed?.has(line.opensGroup)
        return (
          <div
            key={line.no}
            ref={lineRef?.(line.no)}
            className={`log-line kind-${line.kind} ${activeLine === line.no ? 'active' : ''} ${keyLine === line.no ? 'key' : ''}`}
          >
            <span className="log-no">{line.no}</span>
            {showTime && <span className="log-time">{line.time ?? ''}</span>}
            <span className="log-text">
              {line.opensGroup !== null ? (
                <button
                  type="button"
                  className="log-group"
                  aria-expanded={isOpen}
                  onClick={() => onToggleGroup?.(line.opensGroup!)}
                >
                  {isOpen ? '▾' : '▸'} {line.text}
                </button>
              ) : (
                line.text || ' '
              )}
            </span>
            {keyLine === line.no && <span className="log-key">◀ 핵심</span>}
          </div>
        )
      })}
    </div>
  )
}
