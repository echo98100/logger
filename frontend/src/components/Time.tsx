import { formatTime, timeAgo } from '../format'
import { useNow } from '../hooks'

/** "12분 전" (마우스를 올리면 정확한 시각) */
export function TimeAgo({ iso }: { iso: string | null }) {
  const now = useNow()
  if (!iso) return <span className="muted">-</span>
  return (
    <time dateTime={iso} title={formatTime(iso)}>
      {timeAgo(iso, now)}
    </time>
  )
}
