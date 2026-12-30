import { useEffect, useRef, useState } from 'react'
import { api, type Added, type Job } from './api'
import { JobStatus, type useJob } from './jobs'

type Dropped = { name: string; file: File }
type Copying = { done: number; total: number }

/** Lists the files in what was dropped, looking inside folders. */
async function filesIn(entries: FileSystemEntry[]) {
  const found: Dropped[] = []
  const visit = async (entry: FileSystemEntry) => {
    if (entry.isFile) {
      const file = await new Promise<File>((done, fail) => (entry as FileSystemFileEntry).file(done, fail))
      found.push({ name: entry.fullPath, file })
      return
    }
    const reader = (entry as FileSystemDirectoryEntry).createReader()
    for (;;) {
      // Gives at most 100 at a time, and none at the end
      const some = await new Promise<FileSystemEntry[]>((done, fail) => reader.readEntries(done, fail))
      if (!some.length) return
      for (const inside of some) await visit(inside)
    }
  }
  for (const entry of entries) await visit(entry)
  return found
}

/** The ways to add pictures: dropping them anywhere on the page, or selecting folders or pictures. */
export function useAdding(jobs: ReturnType<typeof useJob>, enabled: boolean) {
  const [added, setAdded] = useState<Added>()
  const [over, setOver] = useState(false)
  const [picking, setPicking] = useState(false)
  const [copying, setCopying] = useState<Copying>()
  const [note, setNote] = useState('')
  const [error, setError] = useState('')
  const [typing, setTyping] = useState(false) // a path, where the system has no window for selecting folders
  const stop = useRef<AbortController>(undefined)

  useEffect(() => {
    if (enabled) api.added().then(setAdded, () => {})
  }, [enabled])

  const copy = async (list: () => Promise<Dropped[]>) => {
    if (stop.current) {
      setError('Wait until the pictures from before are copied, then add these again.')
      return
    }
    const abort = (stop.current = new AbortController())
    setError('')
    setNote('')
    setCopying({ done: 0, total: 0 })
    try {
      const { path, types } = added ?? (await api.added())
      const all = await list()
      const pictures = all.filter((d) => types.includes(d.name.slice(d.name.lastIndexOf('.') + 1).toLowerCase()))
      if (!pictures.length) throw new Error('No pictures found in that. JPG, PNG, GIF, WebP, BMP and TIFF work.')
      let done = 0
      let saved = 0
      let problem = ''
      const waiting = pictures.values()
      const worker = async () => {
        for (const picture of waiting) {
          if (abort.signal.aborted) return
          try {
            await api.add(picture.name, picture.file, abort.signal)
            saved++
          } catch (e) {
            if (abort.signal.aborted) return
            problem = (e as Error).message
          }
          setCopying({ done: ++done, total: pictures.length })
        }
      }
      await Promise.all([worker(), worker(), worker(), worker()])
      const failed = done - saved
      if (failed)
        setError(`${failed.toLocaleString()} of ${pictures.length.toLocaleString()} pictures could not be copied. ${problem}`)
      const others = all.length - pictures.length
      if (others) setNote(`${others.toLocaleString()} other ${others === 1 ? 'file was' : 'files were'} left out.`)
      if (saved) await jobs.start(api.scan(path))
    } catch (e) {
      setError((e as Error).message)
    } finally {
      stop.current = undefined
      setCopying(undefined)
    }
  }
  const latest = useRef(copy)
  useEffect(() => {
    latest.current = copy
  })

  useEffect(() => {
    if (!enabled) return
    let own = false // a picture dragged from this page itself
    let leaving: number | undefined
    const files = (e: DragEvent) => !own && !!e.dataTransfer?.types.includes('Files')
    const listeners = {
      dragstart: () => (own = true),
      dragend: () => (own = false),
      dragover: (e: DragEvent) => {
        if (!files(e)) return
        e.preventDefault()
        e.dataTransfer!.dropEffect = 'copy'
        setOver(true)
        clearTimeout(leaving) // repeats while the files are over the page, so silence means they left
        leaving = window.setTimeout(() => setOver(false), 400)
      },
      drop: (e: DragEvent) => {
        if (!files(e)) return
        e.preventDefault()
        clearTimeout(leaving)
        setOver(false)
        // The list is emptied as soon as this returns
        const entries = [...e.dataTransfer!.items].map((item) => item.webkitGetAsEntry()).filter((entry) => entry !== null)
        latest.current(() => filesIn(entries))
      },
    }
    for (const [name, listener] of Object.entries(listeners)) addEventListener(name, listener as EventListener)
    return () => {
      clearTimeout(leaving)
      for (const [name, listener] of Object.entries(listeners)) removeEventListener(name, listener as EventListener)
    }
  }, [enabled])

  const pickFolders = async () => {
    setPicking(true)
    setError('')
    setNote('')
    try {
      const [first] = await api.pickFolders()
      if (first) await jobs.start(Promise.resolve<Job>(first))
    } catch (e) {
      setError((e as Error).message)
      setTyping(true)
    } finally {
      setPicking(false)
    }
  }

  return {
    folder: added?.path,
    over,
    picking,
    copying,
    note,
    error,
    typing,
    pickFolders,
    addPictures: (files: File[]) => copy(async () => files.map((file) => ({ name: file.name, file }))),
    cancel: () => stop.current?.abort(),
    scan: (path: string) => jobs.start(api.scan(path)),
  }
}

type Props = { adding: ReturnType<typeof useAdding>; jobs: ReturnType<typeof useJob> }

function Controls({ adding, jobs }: Props) {
  const pictures = useRef<HTMLInputElement>(null)
  const [path, setPath] = useState('')
  const { copying } = adding
  return (
    <>
      <div className="ways">
        <button className="main" disabled={adding.picking} onClick={adding.pickFolders}>
          Select folders
        </button>
        <button disabled={!!copying} onClick={() => pictures.current?.click()}>
          Select pictures
        </button>
        <input
          ref={pictures}
          type="file"
          accept="image/*"
          multiple
          hidden
          onChange={(e) => {
            const files = [...(e.target.files ?? [])]
            e.target.value = '' // so the same pictures can be selected again
            if (files.length) adding.addPictures(files)
          }}
        />
      </div>
      {adding.typing && (
        <form
          className="add"
          onSubmit={async (e) => {
            e.preventDefault()
            if (await adding.scan(path)) setPath('')
          }}
        >
          <input
            aria-label="Folder path"
            placeholder="Or type a folder path"
            value={path}
            onChange={(e) => setPath(e.target.value)}
          />
          <button disabled={!path.trim()}>Add</button>
        </form>
      )}
      <div className="job" aria-live="polite">
        {adding.picking && <p>Select one or more folders in the window that opened.</p>}
        {copying && (
          <>
            <progress aria-label="Copying" {...(copying.total ? { value: copying.done, max: copying.total } : {})} />
            <p>
              {copying.total
                ? `Copying pictures: ${copying.done.toLocaleString()} of ${copying.total.toLocaleString()}`
                : 'Looking for pictures'}{' '}
              <button onClick={adding.cancel}>Stop</button>
            </p>
          </>
        )}
        {adding.error && <p className="error">{adding.error}</p>}
        {adding.note && <p>{adding.note}</p>}
      </div>
      <JobStatus {...jobs} />
    </>
  )
}

/** The page of a library that has no pictures yet. */
export function Welcome(props: Props) {
  return (
    <main className="welcome">
      <section className="drop">
        <svg viewBox="0 0 48 48" aria-hidden="true">
          <path d="M6 38V12a2 2 0 0 1 2-2h11l4 5h17a2 2 0 0 1 2 2v21a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2Zm18-3V22m-6 6 6-6 6 6" />
        </svg>
        <h2>Drop pictures or folders here</h2>
        <p>Add as many as you like at once.</p>
        <Controls {...props} />
      </section>
      <dl>
        <div>
          <dt>Folders you select</dt>
          <dd>Your pictures stay where they are. Nothing in the folder is changed.</dd>
        </div>
        <div>
          <dt>Pictures you drop or select</dt>
          <dd>
            They are copied to <span className="wrap">{props.adding.folder ?? 'your Pictures folder'}</span>. The originals are
            not changed.
          </dd>
        </div>
      </dl>
    </main>
  )
}

/** The same controls beside the library. */
export function AddMore(props: Props) {
  return (
    <section>
      <h2>Add pictures</h2>
      <p className="hint" title={props.adding.folder && `Dropped pictures are copied to ${props.adding.folder}`}>
        Drop pictures or folders anywhere on this page, or:
      </p>
      <Controls {...props} />
    </section>
  )
}
