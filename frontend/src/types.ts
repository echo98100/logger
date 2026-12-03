// 백엔드 dev.logger.model / dev.logger.insight.Views 와 같은 모양

export type Source = 'github-actions' | 'jenkins'

export type RunResult =
  | 'RUNNING'
  | 'SUCCESS'
  | 'FAILURE'
  | 'CANCELLED'
  | 'SKIPPED'
  | 'UNSTABLE'
  | 'NOT_BUILT'
  | 'UNKNOWN'

export type PipelineKind = 'CHECK' | 'BUILD' | 'DEPLOY' | 'OTHER'

export type Category = 'CODE' | 'CONFIG' | 'INFRA' | 'UNKNOWN'

export interface Stage {
  id: string
  name: string
  order: number
  result: RunResult
  startedAt: string | null
  finishedAt: string | null
  children: Stage[]
}

export interface Run {
  id: string
  source: Source
  repository: string | null
  pipeline: string
  kind: PipelineKind
  externalId: string
  number: number
  result: RunResult
  commitSha: string | null
  traceSha: string | null
  branch: string | null
  event: string | null
  actor: string | null
  title: string | null
  startedAt: string | null
  finishedAt: string | null
  url: string | null
  stages: Stage[]
}

export interface LogChunk {
  runId: string
  stageId: string
  startLine: number
  text: string
}

export interface FixStep {
  text: string
  command: string | null
}

/** LLM 분석 결과 */
export interface Classification {
  category: Category
  title: string
  /** 로그에서 핵심 오류 줄 (화면에서 강조) */
  keyLine: string | null
  cause: string
  fix: FixStep[]
  confidence: number
  toCheck: string[]
}

/** NONE: 자동 분석 대상이 아님(꺼짐·오래됨·상한) · PENDING: 분석 중 · DONE · FAILED: 호출 실패 */
export type AnalysisState = 'NONE' | 'PENDING' | 'DONE' | 'FAILED'

export interface Failure {
  runId: string
  stageId: string
  stepName: string | null
  excerpt: LogChunk | null
  /** 오류 구간 서명. 같으면 같은 원인 */
  signature: string | null
  analysis: AnalysisState
  /** 분석하지 못한 이유 */
  analysisNote: string | null
  classification: Classification | null
}

export interface RunItem {
  run: Run
  failure: Failure | null
  problem: boolean
  resolvedBy: Run | null
}

export interface PipelineStatus {
  source: Source
  repository: string | null
  pipeline: string
  kind: PipelineKind
  latest: RunItem
  consecutiveProblems: number
  problemSince: string | null
}

export interface Overview {
  stats: { windowHours: number; runs: number; problems: number; failingPipelines: number }
  recentProblems: RunItem[]
  pipelines: PipelineStatus[]
}

export interface RunDetail {
  run: Run
  failures: Failure[]
  problem: boolean
  resolvedBy: Run | null
  latestOfPipeline: Run | null
  recurrences: RunItem[]
  trace: RunItem[]
}

export interface CommitTrace {
  sha: string
  runs: RunItem[]
}

export interface CollectorStatus {
  name: string
  enabled: boolean
  pollInterval: string
}

export interface LlmStatus {
  enabled: boolean
  provider: string
  model: string
  remainingToday: number
  /** ISO-8601 기간 (예: PT24H). PT0S 면 자동 분석 안 함 */
  autoAnalyzeWithin: string
}

export interface Status {
  version: string
  demo: boolean
  collectors: CollectorStatus[]
  runCount: number
  llm: LlmStatus
}

export interface AnalyzeResult {
  outcome: 'ANALYZED' | 'REUSED' | 'ALREADY'
  classification: Classification
}
