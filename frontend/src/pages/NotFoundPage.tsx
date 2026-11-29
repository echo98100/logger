import { Link } from 'react-router'

export function NotFoundPage() {
  return (
    <div className="pad">
      <h1>페이지를 찾을 수 없습니다</h1>
      <Link to="/">개요로</Link>
    </div>
  )
}
