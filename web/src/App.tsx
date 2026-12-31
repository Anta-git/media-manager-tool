import { useCallback, useEffect, useState } from 'react'
import { AddMore, useAdding, Welcome } from './Add'
import { api, DEMO, fileSize, type Photo, type Sort, type Stats, type TagCount } from './api'
import searches from './demo-searches.json'
import { Duplicates } from './Duplicates'
import { useJob } from './jobs'
import { Viewer } from './Viewer'

const EXAMPLES = DEMO
  ? searches
  : [
      ['beach', 'has the tag, or the word in its file name'],
      ['cat or dog', 'either one'],
      ['beach -night', 'the first without the second'],
      ['(cat or dog) year:2023', 'brackets group things together'],
      ['width>=1920 type:png,jpg', 'at least this wide, and one of these types'],
      ['favorite:yes orientation:portrait', 'tall favorites'],
      ['folder:"my trip" size>5', 'folder name, and more than 5 MB'],
    ]

const words = (tag: string) => (tag.includes(' ') ? `tag:"${tag}"` : `tag:${tag}`)
const HOME = DEMO ? './' : '/'
const DUPLICATES = DEMO ? '?page=duplicates' : '/duplicates'
const urlPage = () => ((DEMO ? location.search : location.pathname) === DUPLICATES ? 'duplicates' : 'library')
const urlSearch = () => new URLSearchParams(location.search).get('q') ?? ''

export function App() {
  const [page, setPage] = useState(urlPage)
  const [text, setText] = useState(urlSearch) // what is typed
  const [q, setQ] = useState(urlSearch) // what is searched
  const [sort, setSort] = useState<Sort>('NEWEST')
  const [version, setVersion] = useState(0) // goes up when the library changes
  const [photos, setPhotos] = useState<Photo[]>([])
  const [total, setTotal] = useState<number | null>(null)
  const [tags, setTags] = useState<TagCount[]>([])
  const [stats, setStats] = useState<Stats | null>(null)
  const [error, setError] = useState('')
  const [open, setOpen] = useState<number | null>(null)
  const [help, setHelp] = useState(DEMO && innerWidth > 700)

  useEffect(() => {
    const abort = new AbortController()
    Promise.all([api.photos(q, sort, 0, abort.signal), api.tagCounts(q, abort.signal)])
      .then(([page, counts]) => {
        setPhotos(page.photos)
        setTotal(page.total)
        setTags(counts)
        setError('')
      })
      .catch((e: Error) => abort.signal.aborted || setError(e.message))
    return () => abort.abort()
  }, [q, sort, version])

  useEffect(() => {
    api.stats().then(setStats, () => {})
  }, [version])

  useEffect(() => {
    const back = () => {
      setPage(urlPage())
      setOpen(null)
      setText(urlSearch())
      setQ(urlSearch())
    }
    addEventListener('popstate', back)
    return () => removeEventListener('popstate', back)
  }, [])

  const search = (next: string) => {
    const clean = next.trim()
    setText(clean)
    setOpen(null)
    if (clean === q && page === 'library') return
    setQ(clean)
    setPage('library')
    history.pushState(null, '', clean ? `?${new URLSearchParams({ q: clean })}` : HOME)
  }

  const more = async () => {
    try {
      const page = await api.photos(q, sort, photos.length)
      setPhotos([...photos, ...page.photos.filter((p) => !photos.some((old) => old.id === p.id))])
    } catch (e) {
      setError((e as Error).message)
    }
  }

  const changed = useCallback(() => setVersion((v) => v + 1), [])
  const jobs = useJob(changed)
  const adding = useAdding(jobs, !DEMO)
  const empty = !DEMO && page === 'library' && stats?.photos === 0
  const showDuplicates = () => {
    setPage('duplicates')
    setHelp(false)
    history.pushState(null, '', DUPLICATES)
  }
  const favorite = async (photo: Photo) => {
    try {
      await api.setFavorite(photo.id, !photo.favorite)
      setPhotos((all) => all.map((p) => (p.id === photo.id ? { ...p, favorite: !photo.favorite } : p)))
    } catch (e) {
      setError((e as Error).message)
    }
  }

  return (
    <>
      {DEMO && (
        <p className="demo">
          This is a demo with sample pictures. Only some searches work, and nothing can be changed.{' '}
          <a href="../">Get the full app</a> · <a href="credits.html">Photo credits</a>
        </p>
      )}
      <header>
        <h1>
          <a href={HOME} onClick={(e) => (e.preventDefault(), search(''))}>
            Media Manager
          </a>
        </h1>
        <nav>
          <a
            href={HOME}
            aria-current={page === 'library' ? 'page' : undefined}
            onClick={(e) => (e.preventDefault(), search(q || text))}
          >
            Library
          </a>
          <a
            href={DUPLICATES}
            aria-current={page === 'duplicates' ? 'page' : undefined}
            onClick={(e) => (e.preventDefault(), showDuplicates())}
          >
            Duplicates
          </a>
        </nav>
        <form
          role="search"
          onSubmit={(e) => {
            e.preventDefault()
            search(text)
          }}
        >
          <input
            type="search"
            aria-label="Search"
            placeholder={`Search, such as (cat or dog) ${DEMO ? 'width>=900' : 'year:2023'}`}
            value={text}
            onChange={(e) => {
              setText(e.target.value)
              if (!e.target.value) search('')
            }}
          />
          <button>Search</button>
          <button type="button" aria-expanded={help} onClick={() => setHelp(!help)}>
            Tips
          </button>
        </form>
        <select aria-label="Sort by" value={sort} onChange={(e) => setSort(e.target.value as Sort)}>
          <option value="NEWEST">Newest</option>
          <option value="OLDEST">Oldest</option>
          <option value="LARGEST">Largest</option>
          <option value="NAME">Name</option>
        </select>
      </header>

      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      {help && (
        <dl className="tips">
          {EXAMPLES.map(([example, meaning]) => (
            <div key={example}>
              <dt>
                <button onClick={() => search(example)}>{example}</button>
              </dt>
              <dd>{meaning}</dd>
            </div>
          ))}
        </dl>
      )}

      {adding.over && <div className="dropping">Drop to add</div>}
      {empty ? (
        <Welcome adding={adding} jobs={jobs} />
      ) : (
        <div className="columns">
          <aside>
            {!DEMO && <AddMore adding={adding} jobs={jobs} />}
            {page === 'library' && tags.length > 0 && (
              <section>
                <h2>Tags</h2>
                <ul className="tags">
                  {tags.map((t) => (
                    <li key={t.name}>
                      <button onClick={() => search(q && !DEMO ? `(${q}) ${words(t.name)}` : words(t.name))}>{t.name}</button>
                      <span>{t.count.toLocaleString()}</span>
                    </li>
                  ))}
                </ul>
              </section>
            )}
          </aside>

          {page === 'duplicates' ? (
            <Duplicates version={version} busy={jobs.busy} onStart={jobs.start} />
          ) : (
            <main>
              {total !== null && stats && (
                <p className="count" role="status">
                  {q
                    ? `${total.toLocaleString()} of ${stats.photos.toLocaleString()} pictures`
                    : `${stats.photos.toLocaleString()} pictures, ${fileSize(stats.bytes)}`}
                </p>
              )}
              <ul className="grid">
                {photos.map((photo, i) => (
                  <li key={photo.id}>
                    <button className="tile" onClick={() => setOpen(i)} aria-label={photo.name}>
                      {photo.error ? (
                        <span className="broken">Can’t read {photo.name}</span>
                      ) : (
                        <img src={api.thumbnail(photo)} alt="" loading="lazy" />
                      )}
                    </button>
                    {photo.favorite && (
                      <span className="star" title="Favorite">
                        ★
                      </span>
                    )}
                  </li>
                ))}
              </ul>
              {total !== null && photos.length < total && (
                <button className="more" onClick={more}>
                  Show more
                </button>
              )}
            </main>
          )}
        </div>
      )}

      {open !== null && photos[open] && (
        <Viewer
          key={photos[open].id}
          photo={photos[open]}

          onClose={() => setOpen(null)}
          onMove={(step) => setOpen(Math.min(photos.length - 1, Math.max(0, open + step)))}
          onFavorite={() => favorite(photos[open])}
          onTag={(tag) => search(words(tag))}
          onTagsChanged={() => api.tagCounts(q).then(setTags, () => {})}
        />
      )}
    </>
  )
}
