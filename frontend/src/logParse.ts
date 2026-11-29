// GitHub Actions·Jenkins 로그 한 줄씩 해석 (표시용)

export type LineKind = 'normal' | 'error' | 'warning' | 'group' | 'command' | 'noise'

export interface LogLine {
  /** 원본 로그 기준 줄 번호 (1부터) */
  no: number
  time: string | null
  text: string
  kind: LineKind
  /** 이 줄이 속한 접힘 묶음 (GHA ##[group]) */
  groupId: number | null
  /** group 줄이면 자기 묶음 id */
  opensGroup: number | null
}

const GHA_TIME = /^(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?Z) /
const JENKINS_TIME = /^(\d{2}:\d{2}:\d{2}) /
const ERROR =
  /##\[error\]|\b(ERROR|FAILED|FAILURE|fatal)\b|\berror\b|\w(Exception|Error)\b|CrashLoopBackOff|ImagePullBackOff|OOMKilled|exit code [1-9]/

export interface ParsedLog {
  lines: LogLine[]
  errorLines: number[]
  groupCount: number
}

export function parseLog(text: string, startLine = 1): ParsedLog {
  const raw = text.replace(/\n$/, '').split('\n')
  const lines: LogLine[] = []
  const errorLines: number[] = []
  let currentGroup: number | null = null
  let groupCount = 0

  raw.forEach((original, index) => {
    const no = startLine + index
    let rest = original
    let time: string | null = null
    const m = GHA_TIME.exec(rest) ?? JENKINS_TIME.exec(rest)
    if (m) {
      time = m[1].length > 8 ? m[1].slice(11, 19) : m[1]
      rest = rest.slice(m[0].length)
    }

    if (rest.startsWith('##[endgroup]')) {
      currentGroup = null
      return // 표시하지 않음
    }
    if (rest.startsWith('##[group]')) {
      groupCount += 1
      currentGroup = groupCount
      lines.push({ no, time, text: rest.slice(9), kind: 'group', groupId: null, opensGroup: groupCount })
      return
    }

    let kind: LineKind = 'normal'
    if (rest.startsWith('##[error]')) {
      rest = rest.slice(9)
      kind = 'error'
    } else if (rest.startsWith('##[warning]')) {
      rest = rest.slice(11)
      kind = 'warning'
    } else if (rest.startsWith('[Pipeline]')) {
      kind = 'noise'
    } else if (ERROR.test(rest)) {
      kind = 'error'
    } else if (rest.startsWith('+ ')) {
      kind = 'command'
    }
    if (kind === 'error') errorLines.push(no)
    lines.push({ no, time, text: rest, kind, groupId: currentGroup, opensGroup: null })
  })

  return { lines, errorLines, groupCount }
}
