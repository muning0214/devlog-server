// Node 22+. Only creates/updates/deletes cards carrying this run's unique test prefix.
// Credentials are read from the environment and never printed or written to disk.
const assert = require('node:assert/strict')
const { randomUUID } = require('node:crypto')

const apiBase = (process.env.DEVLOG_API_URL || 'http://127.0.0.1:18180/api').replace(/\/$/, '')
const email = process.env.DEVLOG_ADMIN_EMAIL
const password = process.env.DEVLOG_ADMIN_PASSWORD
const runPrefix = `__creative_check_${Date.now()}_${randomUUID().slice(0, 8)}_`
const created = new Set()
const checks = []
let token = ''

async function request(method, path, body, expectedStatus = 200, authenticated = true) {
  const headers = { Accept: 'application/json' }
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  if (authenticated && token) headers.Authorization = 'Bearer ' + token
  const response = await fetch(apiBase + path, {
    method, headers,
    body: body === undefined ? undefined : JSON.stringify(body),
    signal: AbortSignal.timeout(20000),
  })
  // Do not include response bodies in errors: login responses contain a bearer token.
  const payload = await response.json()
  if (method === 'POST' && path === '/author/creative-cards' && ownedTestCard(payload.data)
      && Number.isSafeInteger(payload.data.id)) created.add(payload.data.id)
  assert.equal(response.status, expectedStatus, `${method} ${path}: unexpected HTTP status`)
  assert.equal(payload.code, expectedStatus, `${method} ${path}: unexpected business status`)
  return payload.data
}

async function list() {
  const cards = await request('GET', '/author/creative-cards')
  assert.ok(Array.isArray(cards), 'Creative-card list must be a simple data array')
  return cards
}

function ownedTestCard(card) {
  // The note marker also identifies a failed blank-title validation safely.
  return (typeof card?.title === 'string' && card.title.startsWith(runPrefix))
    || (typeof card?.note === 'string' && card.note.startsWith(runPrefix))
}

async function cleanup() {
  if (!token) return
  // A create may have committed even if a network error prevented reading its returned id.
  // Recover only this run's unguessable prefix, never another run's or a user's regular cards.
  const pending = await list()
  for (const card of pending) if (ownedTestCard(card)) created.add(card.id)
  for (const id of [...created]) {
    const card = pending.find(item => item.id === id)
    if (!card || !ownedTestCard(card)) continue
    await request('DELETE', `/author/creative-cards/${id}`)
    created.delete(id)
  }
  assert.ok(!(await list()).some(ownedTestCard), 'This run left creative-card fixtures behind')
}

;(async () => {
  if (typeof fetch !== 'function') throw new Error('Run this check with Node 22 or newer')
  if (!email || !password) throw new Error('Set DEVLOG_ADMIN_EMAIL and DEVLOG_ADMIN_PASSWORD')
  const url = new URL(apiBase)
  assert.ok(['http:', 'https:'].includes(url.protocol), 'DEVLOG_API_URL must use HTTP or HTTPS')
  let failed = false
  try {
    await request('GET', '/author/creative-cards', undefined, 401, false)
    checks.push('anonymous access rejected')
    const login = await request('POST', '/auth/login', { email, password }, 200, false)
    assert.equal(login.user.role, 'ADMIN', 'Use the designated administrator for this regression')
    token = login.token
    assert.ok(typeof token === 'string' && token.length > 0, 'Login did not return a token')
    assert.ok((await list()).length < 200, 'Creative inbox is full; no user cards will be removed')

    const fixture = { title: runPrefix + 'idea', note: runPrefix + '回归检查临时笔记', stage: 'question', article_id: null, review_at: null }
    for (const [name, invalid] of [
      ['blank title', { ...fixture, title: '   ' }],
      ['unknown stage', { ...fixture, stage: 'published' }],
      ['oversized note', { ...fixture, note: runPrefix + '记'.repeat(4001) }],
      ['oversized title', { ...fixture, title: runPrefix + '题'.repeat(161) }],
      ['negative article id', { ...fixture, article_id: -1 }],
    ]) {
      await request('POST', '/author/creative-cards', invalid, 400)
      checks.push(name + ' rejected')
    }

    let card = await request('POST', '/author/creative-cards', fixture)
    assert.ok(Number.isSafeInteger(card.id) && card.id > 0, 'Created card has no safe numeric id')
    created.add(card.id)
    assert.equal(card.title, fixture.title)
    assert.equal(card.user_id, login.user.id)
    const persisted = (await list()).find(item => item.id === card.id)
    assert.equal(persisted?.note, fixture.note)
    assert.equal(persisted?.stage, 'question')
    checks.push('create and list persistence')

    // The API accepts a Shanghai wall-clock datetime without converting it to UTC.
    const reviewAt = '2027-01-02 18:30:00'
    for (const stage of ['question', 'experiment', 'writing', 'revisit']) {
      card = await request('PUT', `/author/creative-cards/${card.id}`, { ...fixture, stage, review_at: reviewAt })
      assert.equal(card.stage, stage)
      assert.equal(card.review_at, reviewAt)
      const roundTrip = (await list()).find(item => item.id === card.id)
      assert.equal(roundTrip?.stage, stage)
      assert.equal(roundTrip?.review_at, reviewAt)
    }
    checks.push('all four stages persist')
    checks.push('review_at Shanghai wall-clock round trip')

    const articles = await request('GET', '/author/articles?page=1&size=1')
    assert.ok(Array.isArray(articles.list) && articles.list.length > 0, 'Need one existing owned article to verify association')
    const article = articles.list[0]
    card = await request('PUT', `/author/creative-cards/${card.id}`, {
      ...fixture, stage: 'writing', article_id: article.id, review_at: reviewAt,
    })
    assert.equal(card.article_id, article.id)
    assert.equal(card.article_title, article.title)
    assert.equal(card.article_slug, article.slug)
    checks.push('existing owned article association without public detail read')

    const unavailableId = Number.MAX_SAFE_INTEGER
    await request('PUT', `/author/creative-cards/${card.id}`, { ...fixture, article_id: unavailableId }, 400)
    const unchanged = (await list()).find(item => item.id === card.id)
    assert.equal(unchanged?.article_id, article.id)
    checks.push('invalid association rejected without changing stored association')
    await request('PUT', `/author/creative-cards/${unavailableId}`, fixture, 404)
    checks.push('missing card update rejected')

    card = await request('PUT', `/author/creative-cards/${card.id}`, { ...fixture, stage: 'revisit' })
    assert.equal(card.article_id, null)
    assert.equal(card.review_at, null)
    checks.push('association and reminder can be cleared')
    await request('DELETE', `/author/creative-cards/${card.id}`)
    created.delete(card.id)
    assert.ok(!(await list()).some(item => item.id === card.id), 'Deleted card is still listed')
    checks.push('delete persistence')
  } catch (error) {
    failed = true
    console.error(error.message)
    process.exitCode = 1
  } finally {
    try { await cleanup() }
    catch (error) {
      failed = true
      console.error('Fixture cleanup failed: ' + error.message)
      process.exitCode = 1
    }
    if (!failed) console.log(JSON.stringify({ passed: checks.length, checks, fixturesCleaned: true }, null, 2))
  }
})().catch(error => { console.error(error.message); process.exitCode = 1 })
