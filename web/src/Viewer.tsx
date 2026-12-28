import { useEffect, useRef, useState } from 'react'
import { api, fileSize, type Photo } from './api'

type Props = {
  photo: Photo
  demo: boolean
  onClose: () => void
  onMove: (step: number) => void
  onFavorite: () => void
  onTag: (tag: string) => void
  onTagsChanged: () => void
}

export function Viewer({ photo, demo, onClose, onMove, onFavorite, onTag, onTagsChanged }: Props) {
  const dialog = useRef<HTMLDialogElement>(null)
  const [tags, setTags] = useState<string[]>([])
  const [name, setName] = useState('')
  const [error, setError] = useState('')

  useEffect(() => {
    dialog.current?.showModal()
    api.tags(photo.id).then(setTags, (e: Error) => setError(e.message))
  }, [photo.id])

  const change = async (request: Promise<string[]>) => {
    try {
      setTags(await request)
      setError('')
      onTagsChanged()
    } catch (e) {
      setError((e as Error).message)
    }
  }

  return (
    <dialog
      ref={dialog}
      aria-label={photo.name}
      onClose={onClose}
      onKeyDown={(e) => {
        if (e.target instanceof HTMLInputElement) return
        if (e.key === 'ArrowLeft') onMove(-1)
        if (e.key === 'ArrowRight') onMove(1)
        if (e.key === 'f' && !demo && !e.ctrlKey && !e.metaKey) onFavorite()
      }}
    >
      <div className="stage">
        {photo.error ? <p>This file can’t be read: {photo.error}</p> : <img src={api.original(photo)} alt={photo.name} />}
      </div>
      <div className="details">
        <div className="actions">
          <button onClick={() => onMove(-1)} aria-label="Previous picture">
            ←
          </button>
          <button onClick={() => onMove(1)} aria-label="Next picture">
            →
          </button>
          {!demo && (
            <button aria-pressed={photo.favorite} onClick={onFavorite}>
              {photo.favorite ? '★ Favorite' : '☆ Favorite'}
            </button>
          )}
          <button className="close" onClick={onClose}>
            Close
          </button>
        </div>
        <h2>{photo.name}</h2>
        <dl>
          <dt>Date</dt>
          <dd>
            {new Date(photo.taken).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' })}
            <small>from {photo.dateSource}</small>
          </dd>
          <dt>Size</dt>
          <dd>
            {photo.width && `${photo.width} × ${photo.height}, `}
            {fileSize(photo.size)}
          </dd>
          {photo.camera && (
            <>
              <dt>Camera</dt>
              <dd>{photo.camera}</dd>
            </>
          )}
          {photo.author && (
            <>
              <dt>Photographer</dt>
              <dd>{photo.author}</dd>
            </>
          )}
          <dt>Location</dt>
          <dd className="wrap">{photo.path}</dd>
        </dl>
        <h3>Tags</h3>
        <ul className="chips">
          {tags.map((tag) => (
            <li key={tag}>
              <button onClick={() => onTag(tag)}>{tag}</button>
              {!demo && (
                <button aria-label={`Remove tag ${tag}`} onClick={() => change(api.removeTag(photo.id, tag))}>
                  ×
                </button>
              )}
            </li>
          ))}
        </ul>
        {!demo && (
          <form
            className="add"
            onSubmit={(e) => {
              e.preventDefault()
              change(api.addTag(photo.id, name))
              setName('')
            }}
          >
            <input aria-label="New tag" placeholder="Add a tag" value={name} onChange={(e) => setName(e.target.value)} />
            <button disabled={!name.trim()}>Add</button>
          </form>
        )}
        {error && (
          <p className="error" role="alert">
            {error}
          </p>
        )}
      </div>
    </dialog>
  )
}
