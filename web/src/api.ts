import { demoReads } from './demo'

export type Photo = {
  id: number
  path: string
  name: string
  size: number
  modifiedNs: number
  width: number | null
  height: number | null
  taken: string
  dateSource: string
  camera: string | null
  author: string | null
  error: string | null
  favorite: boolean
}
export type Page = { total: number; photos: Photo[] }
export type TagCount = { name: string; count: number }
export type Stats = { photos: number; bytes: number; unreadable: number }
/** Where dropped pictures are copied, and the kinds the app reads. */
export type Added = { path: string; types: string[] }
export type Job = {
  id: number
  type: 'scan' | 'duplicates' | 'remove-duplicates'
  argument: string
  state: 'queued' | 'running' | 'done' | 'failed' | 'cancelled'
  message: string | null
  done: number
  total: number
}
export type Copy = Pick<Photo, 'id' | 'path' | 'name' | 'size' | 'modifiedNs' | 'width' | 'height'> & {
  match: 'best' | 'exact' | 'picture'
  keep: boolean
}
export type Duplicates = { groups: number; marked: number; bytes: number; shown: Copy[][] }
export type Removal = { path: string; kept: string | null; error: string | null; removedAt: string }
export type Sort = 'NEWEST' | 'OLDEST' | 'LARGEST' | 'NAME'

async function call<T>(path: string, init: RequestInit = {}): Promise<T> {
  const response = await fetch(`/api/${path}`, {
    ...init,
    headers: {
      'X-Media-Manager': '1',
      'Content-Type': init.body instanceof Blob ? 'application/octet-stream' : 'application/json',
    },
  }).catch((e) => {
    if (init.signal?.aborted) throw e
    throw new Error('Media Manager is not running. Start it, then reload this page.')
  })
  const text = await response.text()
  const body = text ? JSON.parse(text) : undefined
  if (!response.ok) throw new Error(body?.message || `Something went wrong (${response.status})`)
  return body
}

const send = <T>(method: string, path: string, body: unknown) => call<T>(path, { method, body: JSON.stringify(body) })
const query = (values: Record<string, string | number>) =>
  new URLSearchParams(Object.entries(values).map(([k, v]) => [k, String(v)])).toString()

const server = {
  photos: (q: string, sort: Sort, offset: number, signal?: AbortSignal) =>
    call<Page>(`photos?${query({ q, sort, offset })}`, { signal }),
  tagCounts: (q: string, signal?: AbortSignal) => call<TagCount[]>(`tags?${query({ q })}`, { signal }),
  stats: () => call<Stats>('stats'),
  tags: async (id: number) => (await call<{ tags: string[] }>(`photos/${id}`)).tags,
  addTag: (id: number, name: string) => send<string[]>('POST', `photos/${id}/tags`, { name }),
  removeTag: (id: number, name: string) => call<string[]>(`photos/${id}/tags?${query({ name })}`, { method: 'DELETE' }),
  setFavorite: (id: number, on: boolean) => send<void>('PUT', `photos/${id}/favorite`, { on }),
  scan: (path: string) => send<Job>('POST', 'scans', { path }),
  pickFolders: () => call<Job[]>('scans/pick', { method: 'POST' }),
  added: () => call<Added>('added'),
  add: (name: string, file: File, signal: AbortSignal) =>
    call<void>(`added?${query({ name, modified: file.lastModified })}`, { method: 'PUT', body: file, signal }),
  duplicates: (offset: number) => call<Duplicates>(`duplicates?${query({ offset })}`),
  findDuplicates: () => call<Job>('duplicates/search', { method: 'POST' }),
  setKeep: (id: number, keep: boolean) => send<void>('PUT', `duplicates/${id}`, { keep }),
  removeDuplicates: (count: number) => send<Job>('POST', 'duplicates/removal', { count }),
  removals: () => call<Removal[]>('duplicates/removals'),
  jobs: () => call<Job[]>('jobs'),
  cancel: (id: number) => call<void>(`jobs/${id}/cancel`, { method: 'POST' }),
  thumbnail: (p: Pick<Photo, 'id' | 'modifiedNs'>) => `/api/photos/${p.id}/thumbnail?v=${p.modifiedNs}`,
  original: (p: Pick<Photo, 'id' | 'name'>) => `/api/photos/${p.id}/file`,
}

/** The website's demo is this same page, built to run from saved results. The controls that change things are hidden in it. */
export const DEMO = import.meta.env.MODE === 'demo'
export const api = DEMO ? { ...server, ...demoReads } : server

export function fileSize(bytes: number) {
  const [unit, scale] = bytes >= 1e9 ? ['GB', 1e9] : bytes >= 1e6 ? ['MB', 1e6] : ['KB', 1e3]
  return `${(bytes / (scale as number)).toFixed(unit === 'KB' ? 0 : 1)} ${unit}`
}
