import { useEffect, useRef, useState } from 'react'
import { api, type Job } from './api'

const active = (job?: Job) => job?.state === 'running' || job?.state === 'queued'

/** Adds folders and shows how the latest scan is going. */
export function Scans({ onChange }: { onChange: () => void }) {
  const [path, setPath] = useState('')
  const [job, setJob] = useState<Job>()
  const [error, setError] = useState('')
  const last = useRef('')
  const busy = active(job)

  useEffect(() => {
    let stop = false
    let timer: number | undefined
    const check = async () => {
      try {
        const jobs = await api.jobs()
        if (stop) return
        const now = jobs.find((j) => j.state === 'running') ?? jobs[0]
        const seen = now ? `${now.id} ${now.state} ${Math.floor(now.done / 500)}` : ''
        if (last.current && seen !== last.current) onChange()
        last.current = seen || 'none'
        setJob(now)
        if (jobs.some(active)) timer = window.setTimeout(check, 700)
      } catch {
        if (!stop) timer = window.setTimeout(check, 3000)
      }
    }
    check()
    return () => {
      stop = true
      clearTimeout(timer)
    }
  }, [busy, job?.id, onChange])

  const add = async () => {
    try {
      setJob(await api.scan(path))
      setPath('')
      setError('')
    } catch (e) {
      setError((e as Error).message)
    }
  }

  return (
    <section>
      <h2>Add a folder</h2>
      <form
        className="add"
        onSubmit={(e) => {
          e.preventDefault()
          add()
        }}
      >
        <input aria-label="Folder path" placeholder="Paste a folder path" value={path} onChange={(e) => setPath(e.target.value)} />
        <button disabled={!path.trim()}>Scan</button>
      </form>
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      {job && (
        <div className="job">
          <p className="path" title={job.argument}>
            {job.argument}
          </p>
          {busy ? (
            <>
              <progress aria-label="Scan progress" {...(job.total ? { value: job.done, max: job.total } : {})} />
              <p>
                {job.total ? `${job.done.toLocaleString()} of ${job.total.toLocaleString()}` : (job.message ?? 'Waiting')}{' '}
                <button onClick={() => api.cancel(job.id).catch((e: Error) => setError(e.message))}>Stop</button>
              </p>
            </>
          ) : (
            <p>{job.message ?? 'Stopped'}</p>
          )}
        </div>
      )}
    </section>
  )
}
