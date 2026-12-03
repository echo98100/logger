import { useState, type FormEvent } from 'react'
import { NavLink, Route, Routes, useNavigate } from 'react-router'
import { api } from './api'
import { useAsync } from './hooks'
import { StatusContext } from './status'
import { CommitPage } from './pages/CommitPage'
import { NotFoundPage } from './pages/NotFoundPage'
import { OverviewPage } from './pages/OverviewPage'
import { RunDetailPage } from './pages/RunDetailPage'
import { RunsPage } from './pages/RunsPage'

function CommitSearch() {
  const navigate = useNavigate()
  const [value, setValue] = useState('')
  const valid = /^[0-9a-fA-F]{4,40}$/.test(value.trim())
  const submit = (e: FormEvent) => {
    e.preventDefault()
    if (valid) navigate(`/commits/${value.trim().toLowerCase()}`)
  }
  return (
    <form className="search" onSubmit={submit} role="search">
      <input
        type="search"
        className="mono"
        placeholder="커밋 sha 로 흐름 찾기"
        aria-label="커밋 sha"
        value={value}
        onChange={(e) => setValue(e.target.value)}
      />
      <button type="submit" className="btn" disabled={!valid}>
        찾기
      </button>
    </form>
  )
}

export function App() {
  const status = useAsync(api.status, [])
  const demo = status.status === 'success' && status.data.demo

  return (
    <StatusContext.Provider value={status.status === 'success' ? status.data : null}>
      <header className="topbar">
        <div className="topbar-inner">
          <NavLink to="/" className="brand">
            logger
          </NavLink>
          <nav className="nav">
            <NavLink to="/" end>
              개요
            </NavLink>
            <NavLink to="/runs">실행 목록</NavLink>
          </nav>
          <CommitSearch />
        </div>
      </header>
      {demo && <div className="demo-bar">데모 데이터입니다. 실제로 수집한 실행이 아닙니다.</div>}
      <main className="main">
        <Routes>
          <Route path="/" element={<OverviewPage />} />
          <Route path="/runs" element={<RunsPage />} />
          <Route path="/runs/:runId" element={<RunDetailPage />} />
          <Route path="/commits/:sha" element={<CommitPage />} />
          <Route path="*" element={<NotFoundPage />} />
        </Routes>
      </main>
      {status.status === 'success' && (
        <footer className="footer muted small">
          logger {status.data.version} ·{' '}
          {status.data.collectors.map((c) => `${c.name} ${c.enabled ? '켜짐' : '꺼짐'}`).join(' · ')} · AI 분석{' '}
          {status.data.llm.enabled
            ? `${status.data.llm.model} (오늘 ${status.data.llm.remainingToday}회 남음)`
            : '꺼짐'}
        </footer>
      )}
    </StatusContext.Provider>
  )
}
