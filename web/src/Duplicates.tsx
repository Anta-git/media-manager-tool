import { useCallback, useEffect, useState } from 'react'
import { api, fileSize, type Copy, type Duplicates as Found, type Job, type Removal } from './api'

const REASON = { best: 'Best copy', exact: 'Identical file', picture: 'Same picture' }

type Props = { version: number; demo: boolean; busy: boolean; onStart: (request: Promise<Job>) => Promise<boolean> }

export function Duplicates({ version, demo, busy, onStart }: Props) {
  const [found, setFound] = useState<Found>()
  const [removals, setRemovals] = useState<Removal[]>([])
  const [offset, setOffset] = useState(0)
  const [confirming, setConfirming] = useState(false)
  const [error, setError] = useState('')

  const load = useCallback(async () => {
    try {
      const [page, log] = await Promise.all([api.duplicates(offset), api.removals()])
      if (offset && !page.shown.length) return setOffset(0) // the last page emptied
      setFound(page)
      setRemovals(log)
      setError('')
    } catch (e) {
      setError((e as Error).message)
    }
  }, [offset])

  useEffect(() => {
    setConfirming(false)
    load()
  }, [load, version])

  const keep = async (copy: Copy, on: boolean) => {
    setConfirming(false)
    try {
      await api.setKeep(copy.id, on)
      await load()
    } catch (e) {
      setError((e as Error).message)
    }
  }

  if (!found) return <main>{error && <p className="error">{error}</p>}</main>
  return (
    <main>
      <div className="bar">
        {!demo && (
          <button disabled={busy} onClick={() => onStart(api.findDuplicates())}>
            Find duplicates
          </button>
        )}
        {found.groups > 0 && (
          <p>
            Pictures with copies: {found.groups.toLocaleString()}. Marked to remove: {found.marked.toLocaleString()}
            {found.marked > 0 && ` (${fileSize(found.bytes)})`}.
          </p>
        )}
        {found.marked > 0 &&
          !demo &&
          (confirming ? (
            <>
              <button
                className="danger"
                disabled={busy}
                onClick={() => (setConfirming(false), onStart(api.removeDuplicates(found.marked)))}
              >
                Yes, move {found.marked.toLocaleString()} to the Recycle Bin
              </button>
              <button onClick={() => setConfirming(false)}>Cancel</button>
            </>
          ) : (
            <button disabled={busy} onClick={() => setConfirming(true)}>
              Remove marked copies…
            </button>
          ))}
      </div>
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      {found.groups === 0 && (
        <p>
          Finds identical files, and the same picture saved at another size, format or quality. Pictures with even a small edit are treated
          as different. You review the results before anything is removed.
        </p>
      )}
      {found.shown.map((group) => (
        <section className="group" key={group[0].id}>
          {group.map((copy) => (
            <div key={copy.id} className={copy.keep ? 'copy' : 'copy remove'}>
              <a href={api.original(copy)} target="_blank" rel="noreferrer">
                <img src={api.thumbnail(copy)} alt={copy.name} loading="lazy" />
              </a>
              <p title={copy.path}>
                {copy.name}
                <small>
                  {REASON[copy.match]}, {copy.width && `${copy.width} × ${copy.height}, `}
                  {fileSize(copy.size)}
                </small>
              </p>
              {!demo && (
                <div className="choice">
                  <button aria-pressed={copy.keep} disabled={busy} onClick={() => keep(copy, true)}>
                    Keep
                  </button>
                  <button className={copy.keep ? '' : 'danger'} aria-pressed={!copy.keep} disabled={busy} onClick={() => keep(copy, false)}>
                    Remove
                  </button>
                </div>
              )}
            </div>
          ))}
        </section>
      ))}
      {(offset > 0 || offset + found.shown.length < found.groups) && (
        <div className="bar">
          <button disabled={!offset} onClick={() => setOffset(offset - 30)}>
            Previous
          </button>
          <button disabled={offset + found.shown.length >= found.groups} onClick={() => setOffset(offset + 30)}>
            Next
          </button>
        </div>
      )}
      {removals.length > 0 && (
        <details className="log">
          <summary>Removed files</summary>
          <ul>
            {removals.map((r, i) => (
              <li key={i}>
                {r.path} {r.error ? <span className="danger">was left alone: {r.error}</span> : r.kept && `(kept ${r.kept})`}
              </li>
            ))}
          </ul>
        </details>
      )}
    </main>
  )
}
