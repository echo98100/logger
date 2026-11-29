import { useState } from 'react'

export function CopyButton({ text, label = '복사' }: { text: string; label?: string }) {
  const [copied, setCopied] = useState(false)
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(text)
      setCopied(true)
      window.setTimeout(() => setCopied(false), 1500)
    } catch {
      // http 로 띄워 clipboard 를 못 쓰는 경우: 사용자가 직접 선택해 복사
    }
  }
  return (
    <button type="button" className="btn btn-small" onClick={copy}>
      {copied ? '복사됨' : label}
    </button>
  )
}

/** 복사 버튼이 달린 명령 한 줄 */
export function Command({ command }: { command: string }) {
  return (
    <div className="command">
      <code>{command}</code>
      <CopyButton text={command} />
    </div>
  )
}
