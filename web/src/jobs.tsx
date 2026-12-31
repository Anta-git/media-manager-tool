import { useCallback, useEffect, useRef, useState } from 'react'
import { api, type Job } from './api'

const active = (job?: Job) => job?.state === 'running' || job?.state === 'queued'
const title = (job: Job) =>
  ({ scan: job.argument, duplicates: 'Duplicate search', 'remove-duplicates': 'Removing duplicates' })[job.type]

/** Follows the job that is running, or shows how the last one ended. */
export function useJob(onChange: () => void) {
  const [job, setJob] = useState<Job>()
  const [waiting, setWaiting] = useState(0) // jobs after this one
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
        const now = jobs.find((j) => j.state === 'running') ?? jobs.findLast((j) => j.state === 'queued') ?? jobs[0]
        const seen = now ? `${now.id} ${now.state} ${now.type === 'scan' ? Math.floor(now.done / 500) : ''}` : ''
        if (last.current && seen !== last.current) onChange()
        last.current = seen || 'none'
        setJob(now)
        setWaiting(jobs.filter((j) => active(j) && j !== now).length)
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

  /** Returns true if the job was accepted. */
  const start = useCallback(async (request: Promise<Job>) => {
    try {
      setJob(await request)
      setError('')
      return true
    } catch (e) {
      setError((e as Error).message)
      return false
    }
  }, [])

  const cancel = () => job && api.cancel(job.id).catch((e: Error) => setError(e.message))
  return { job, busy, waiting, error, start, cancel }
}

export function JobStatus({ job, busy, waiting, error, cancel }: ReturnType<typeof useJob>) {
  return (
    <div className="job" aria-live="polite">
      {error && <p className="error">{error}</p>}
      {job && (
        <p className="path" title={title(job)}>
          {title(job)}
        </p>
      )}
      {job && busy && (
        <>
          <progress aria-label="Progress" {...(job.total ? { value: job.done, max: job.total } : {})} />
          <p>
            {job.message ?? 'Waiting'}
            {job.total > 0 && `: ${job.done.toLocaleString()} of ${job.total.toLocaleString()}`}{' '}
            <button onClick={cancel}>Stop</button>
          </p>
          {waiting > 0 && <p>{waiting.toLocaleString()} more waiting</p>}
        </>
      )}
      {job && !busy && <p>{job.message ?? 'Stopped'}</p>}
    </div>
  )
}
