import type { Category, PipelineKind, Run, RunResult, Source } from './types'

export function formatTime(iso: string | null): string {
  if (!iso) return '-'
  return new Date(iso).toLocaleString('ko-KR', { dateStyle: 'short', timeStyle: 'medium' })
}

export function formatClock(ms: number): string {
  return new Date(ms).toLocaleTimeString('ko-KR', { timeStyle: 'medium' })
}

export function timeAgo(iso: string | null, now: number = Date.now()): string {
  if (!iso) return '-'
  const seconds = Math.round((now - Date.parse(iso)) / 1000)
  if (seconds < 45) return '방금'
  const minutes = Math.round(seconds / 60)
  if (minutes < 60) return `${minutes}분 전`
  const hours = Math.floor(minutes / 60)
  if (hours < 24) return `${hours}시간 전`
  return `${Math.floor(hours / 24)}일 전`
}

/** 시작~끝 (끝이 없으면 지금까지) */
export function duration(startIso: string | null, endIso: string | null, now: number = Date.now()): string {
  if (!startIso) return '-'
  const end = endIso ? Date.parse(endIso) : now
  const seconds = Math.max(0, Math.round((end - Date.parse(startIso)) / 1000))
  if (seconds < 60) return `${seconds}초`
  const minutes = Math.floor(seconds / 60)
  if (minutes < 60) return `${minutes}분 ${seconds % 60}초`
  return `${Math.floor(minutes / 60)}시간 ${minutes % 60}분`
}

/** 연속 실패가 얼마나 이어졌는지 ("1시간 30분째") */
export function since(iso: string | null, now: number = Date.now()): string {
  if (!iso) return ''
  const minutes = Math.max(1, Math.round((now - Date.parse(iso)) / 60000))
  if (minutes < 60) return `${minutes}분째`
  const hours = Math.floor(minutes / 60)
  return minutes % 60 === 0 ? `${hours}시간째` : `${hours}시간 ${minutes % 60}분째`
}

/** "PT2M30S" 같은 ISO-8601 기간 → "2분 30초" */
export function formatIsoDuration(iso: string): string {
  const match = /^PT(?:(\d+)H)?(?:(\d+)M)?(?:([\d.]+)S)?$/.exec(iso)
  if (!match) return iso
  const [, h, m, s] = match
  const parts = [h && `${h}시간`, m && `${m}분`, s && `${Number(s)}초`].filter(Boolean)
  return parts.length > 0 ? parts.join(' ') : '0초'
}

export function shortSha(sha: string | null): string {
  return sha ? sha.slice(0, 7) : '-'
}

export const RESULT_LABEL: Record<RunResult, string> = {
  RUNNING: '실행 중',
  SUCCESS: '성공',
  FAILURE: '실패',
  CANCELLED: '취소됨',
  SKIPPED: '건너뜀',
  UNSTABLE: '불안정',
  NOT_BUILT: '건너뜀',
  UNKNOWN: '알 수 없음',
}

export const KIND_LABEL: Record<PipelineKind, string> = {
  CHECK: '검사',
  BUILD: '빌드',
  DEPLOY: '배포',
  OTHER: '기타',
}

export const SOURCE_LABEL: Record<Source, string> = {
  'github-actions': 'GitHub Actions',
  jenkins: 'Jenkins',
}

export const CATEGORY_LABEL: Record<Category, string> = {
  CODE: '코드 문제',
  CONFIG: '설정 문제',
  INFRA: '환경 문제',
  UNKNOWN: '판단 어려움',
}

/** 누가 무엇을 고쳐야 하는지 한 줄로 */
export const CATEGORY_HINT: Record<Category, string> = {
  CODE: '내 코드나 테스트를 고쳐서 다시 push 하면 돼요.',
  CONFIG: '코드보다는 워크플로·매니페스트·환경변수 같은 설정을 고쳐야 해요.',
  INFRA: '내 코드 문제가 아니에요. 토큰·네트워크·권한 같은 환경 문제라 담당자 확인이 필요할 수 있어요.',
  UNKNOWN: 'AI 도 원인 종류를 확실히 판단하지 못했어요. 아래 설명과 로그를 같이 봐 주세요.',
}

const EVENT_LABEL: Record<string, string> = {
  pull_request: 'PR',
  push: 'push',
  workflow_dispatch: '수동 실행',
  schedule: '예약 실행',
  scm: '변경 감지',
  timer: '정기 실행',
  manual: '수동 실행',
}

export function eventLabel(event: string | null): string {
  return event ? (EVENT_LABEL[event] ?? event) : '-'
}

/** 화면에 쓰는 상태 톤. 실패 분석이 있으면 결과가 NOT_BUILT 여도 실패로 보여 준다. */
export type Tone = 'ok' | 'fail' | 'run' | 'idle'

export function tone(result: RunResult, problem = false): Tone {
  if (problem || result === 'FAILURE' || result === 'UNSTABLE') return 'fail'
  if (result === 'SUCCESS') return 'ok'
  if (result === 'RUNNING') return 'run'
  return 'idle'
}

export function runName(run: Run): string {
  return `${run.pipeline} #${run.number}`
}

export function findStage(run: Run, stageId: string) {
  return run.stages.find((s) => s.id === stageId) ?? null
}
