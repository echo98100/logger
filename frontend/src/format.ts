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
  CODE: '코드',
  CONFIG: '설정',
  INFRA: '인프라',
  UNKNOWN: '미분류',
}

/** 분류별로 "그래서 내가 뭘 해야 하나" 한 줄 */
export const CATEGORY_HINT: Record<Category, string> = {
  CODE: '코드나 테스트를 고쳐서 다시 push 해야 합니다.',
  CONFIG: '워크플로·매니페스트·실행 방법 같은 설정 문제입니다. 코드는 고칠 필요가 없을 수 있습니다.',
  INFRA: '코드 문제가 아닙니다. 토큰·네트워크·권한 같은 환경을 확인하세요.',
  UNKNOWN: '자동으로 분류하지 못했습니다. 오류 로그를 직접 확인하세요.',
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
