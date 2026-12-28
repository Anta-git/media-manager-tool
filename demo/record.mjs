// Builds the demo for the website into target/demo: runs the app on the sample pictures, saves what it answers, and
// builds the page to use those answers instead of a server.
//   mvn package && node demo/record.mjs
import { execFileSync, spawn } from 'node:child_process'
import { cpSync, mkdirSync, mkdtempSync, readdirSync, realpathSync, rmSync, statSync, utimesSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { extname, join, resolve } from 'node:path'
import { setTimeout as sleep } from 'node:timers/promises'
import searches from '../web/src/demo-searches.json' with { type: 'json' }

const root = resolve(import.meta.dirname, '..')
const out = join(root, 'target/demo')
const work = realpathSync(mkdtempSync(join(tmpdir(), 'media-manager-demo-')))
const port = 8099

async function call(path, body) {
  const response = await fetch(`http://localhost:${port}/api/${path}`, {
    method: body ? 'POST' : 'GET',
    headers: { 'X-Media-Manager': '1', 'Content-Type': 'application/json' },
    body: body && JSON.stringify(body),
  })
  const answer = await response.json()
  if (!response.ok) throw Object.assign(new Error(answer.message), { status: response.status })
  return answer
}

async function until(check, what) {
  for (let i = 0; i < 240; i++) {
    if (await check()) return
    await sleep(500)
  }
  throw new Error(`Gave up waiting for ${what}`)
}

async function finished(job) {
  await until(async () => {
    const { state, message } = (await call('jobs')).find((j) => j.id === job.id)
    if (state === 'failed' || state === 'cancelled') throw new Error(message)
    return state === 'done'
  }, job.type)
}

/** All matching ids. The app answers in pages. */
async function ids(q, sort = 'NEWEST') {
  const found = []
  for (;;) {
    const page = await call(`photos?${new URLSearchParams({ q, sort, offset: found.length })}`)
    found.push(...page.photos.map((p) => p.id))
    if (found.length >= page.total) return found
  }
}

async function record() {
  const pictures = join(work, 'pictures')
  const shorten = (item) => ({ ...item, path: item.path.slice(pictures.length + 1).replaceAll('\\', '/') })
  await finished(await call('scans', { path: pictures }))
  await finished(await call('duplicates/search', {}))

  const order = {}
  for (const sort of ['NEWEST', 'OLDEST', 'LARGEST', 'NAME']) order[sort] = await ids('', sort)

  mkdirSync(join(out, 'thumbnails'))
  mkdirSync(join(out, 'pictures'))
  const photos = await Promise.all(
    order.NAME.map(async (id) => {
      const { photo, tags } = await call(`photos/${id}`)
      const thumbnail = await fetch(`http://localhost:${port}/api/photos/${id}/thumbnail`)
      if (!thumbnail.ok) throw new Error(`No thumbnail for ${photo.path}`)
      writeFileSync(join(out, 'thumbnails', `${id}.jpg`), Buffer.from(await thumbnail.arrayBuffer()))
      cpSync(photo.path, join(out, 'pictures', id + extname(photo.name)))
      return { ...shorten(photo), tags }
    }),
  )

  const names = new Set(photos.flatMap((p) => p.tags))
  const queries = ['', ...searches.map(([q]) => q)]
  for (const name of names) queries.push(name, name.includes(' ') ? `tag:"${name}"` : `tag:${name}`)
  const saved = {}
  for (const q of queries) {
    try {
      saved[q] = { photos: await ids(q), tags: await call(`tags?${new URLSearchParams({ q })}`) }
    } catch (e) {
      if (e.status !== 400) throw e
      saved[q] = { error: e.message }
    }
  }

  const duplicates = await call('duplicates')
  duplicates.shown = duplicates.shown.map((group) => group.map(shorten))
  if (duplicates.shown.length < duplicates.groups) throw new Error('The demo page only holds one page of duplicates')
  writeFileSync(join(out, 'saved.json'), JSON.stringify({ stats: await call('stats'), photos, order, searches: saved, duplicates }))
  console.log(`Saved ${photos.length} pictures, ${Object.keys(saved).length} searches and ${duplicates.groups} groups of duplicates`)
}

execFileSync('npm', ['run', 'build', '--', '--mode', 'demo', '--base', './', '--outDir', '../target/demo', '--emptyOutDir'], {
  cwd: join(root, 'web'),
  stdio: 'inherit',
  shell: process.platform === 'win32',
})
cpSync(join(root, 'demo/pictures'), join(work, 'pictures'), { recursive: true })
cpSync(join(root, 'demo/credits.html'), join(out, 'credits.html'))
// Newest come first, so this puts the near-identical copies last
const copies = join(work, 'pictures/copies')
for (const name of readdirSync(copies)) {
  const { mtimeMs } = statSync(join(copies, name))
  utimesSync(join(copies, name), new Date(), new Date(mtimeMs - 86_400_000))
}

const jar = readdirSync(join(root, 'target')).find((name) => /^media-manager-tool-.*\.jar$/.test(name))
if (!jar) throw new Error('Run mvn package first')
const app = spawn('java', ['-jar', join(root, 'target', jar), `--server.port=${port}`, `--photos.data-dir=${join(work, 'data')}`,
  '--photos.open-browser=false'], { stdio: ['ignore', 'ignore', 'inherit'] })
const stopped = new Promise((done) => app.once('exit', done))
try {
  await until(() => {
    if (app.exitCode !== null) throw new Error('The app stopped. Run it by itself to see why.')
    return call('stats').then(() => true, () => false)
  }, 'the app to start')
  await record()
} finally {
  app.kill()
  await stopped
  rmSync(work, { recursive: true, force: true })
}
