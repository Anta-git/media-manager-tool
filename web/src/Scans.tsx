import { useState } from 'react'
import { api, type Job } from './api'

export function Scans({ onStart }: { onStart: (request: Promise<Job>) => Promise<boolean> }) {
  const [path, setPath] = useState('')
  return (
    <section>
      <h2>Add a folder</h2>
      <form
        className="add"
        onSubmit={async (e) => {
          e.preventDefault()
          if (await onStart(api.scan(path))) setPath('')
        }}
      >
        <input aria-label="Folder path" placeholder="Paste a folder path" value={path} onChange={(e) => setPath(e.target.value)} />
        <button disabled={!path.trim()}>Scan</button>
      </form>
    </section>
  )
}
