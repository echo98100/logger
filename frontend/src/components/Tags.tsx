import { CATEGORY_LABEL, KIND_LABEL } from '../format'
import type { Category, PipelineKind } from '../types'

export function CategoryTag({ category }: { category: Category }) {
  const c = category
  return <span className={`tag tag-${c.toLowerCase()}`}>{CATEGORY_LABEL[c]}</span>
}

export function KindTag({ kind }: { kind: PipelineKind }) {
  return <span className="tag tag-plain">{KIND_LABEL[kind]}</span>
}
