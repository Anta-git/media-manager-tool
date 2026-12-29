import type { Duplicates, Photo, Sort, Stats, TagCount } from './api'

/** What demo/record.mjs saved from the running app. */
type Saved = {
  stats: Stats
  photos: (Photo & { tags: string[] })[]
  order: Record<Sort, number[]>
  searches: Record<string, { photos: number[]; tags: TagCount[] } | { error: string }>
  duplicates: Duplicates
}

let loading: Promise<Saved> | undefined
const saved = (): Promise<Saved> =>
  (loading ??= fetch('saved.json').then((response) => {
    if (!response.ok) throw new Error('The demo could not be loaded. Reload the page to try again.')
    return response.json()
  }))

async function found(q: string) {
  const search = (await saved()).searches[q.trim().toLowerCase().replace(/\s+/g, ' ')]
  if (!search) {
    throw new Error(
      'This demo can’t search for that. It only works with the tags and the example searches under Tips. The full app can search for anything.',
    )
  }
  if ('error' in search) throw new Error(search.error)
  return search
}

const extension = (name: string) => name.slice(name.lastIndexOf('.'))

/** Answers from saved results, for the demo that runs without a server. */
export const demoReads = {
  photos: async (q: string, sort: Sort, _offset: number, _signal?: AbortSignal) => {
    const { photos, order } = await saved()
    const matches = new Set((await found(q)).photos)
    const byId = new Map(photos.map((p) => [p.id, p]))
    const shown = order[sort].filter((id) => matches.has(id)).map((id) => byId.get(id)!)
    return { total: shown.length, photos: shown }
  },
  tagCounts: async (q: string, _signal?: AbortSignal) => (await found(q)).tags,
  stats: async () => (await saved()).stats,
  tags: async (id: number) => (await saved()).photos.find((p) => p.id === id)!.tags,
  duplicates: async (_offset: number) => (await saved()).duplicates,
  removals: async () => [],
  jobs: async () => [],
  thumbnail: (p: Pick<Photo, 'id'>) => `thumbnails/${p.id}.jpg`,
  original: (p: Pick<Photo, 'id' | 'name'>) => `pictures/${p.id}${extension(p.name)}`,
}
