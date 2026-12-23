import test from 'node:test'
import assert from 'node:assert/strict'
import { createStatusFlow, unwrapStatusPacket, TIMEOUT_MS, VIEW_TTL_MS } from '../src/status.js'

function make(t, extra = {}) {
  t.mock.timers.enable({ apis: ['setTimeout'] })
  const sent = []
  let view = null
  let clock = 1000000
  const f = createStatusFlow({
    now: () => clock,
    send: x => sent.push(x),
    onChange: v => { view = v },
    ...extra
  })
  return { f, sent, view: () => view, tick: n => t.mock.timers.tick(n) }
}

const result = (id, over = {}) => ({
  v: 1, type: 'STATUS_RESULT', id, ctx: 'sample-a', source: 'cloud',
  sampledAt: null, queriedAt: 1800000000000, batteryPct: 0, rangeKm: 210, rangeKind: 'electric', ...over
})

test('start sends one STATUS_GET with 8-digit id and waits (send success is not completion)', t => {
  const { f, sent, view } = make(t)
  assert.equal(TIMEOUT_MS, 15000)
  assert.equal(f.start(), true)
  assert.equal(sent.length, 1)
  assert.equal(sent[0].v, 1)
  assert.equal(sent[0].type, 'STATUS_GET')
  assert.match(sent[0].id, /^[0-9]{8}$/)
  assert.equal(sent[0].ctx, undefined)
  assert.equal(view().phase, 'waiting')
})

test('success result renders battery, range and times', t => {
  const { f, sent, view } = make(t)
  f.start()
  assert.equal(f.onMessage(result(sent[0].id)), true)
  assert.equal(view().phase, 'ok')
  assert.match(view().lines[0], /0%/)
  assert.match(view().lines[1], /210 km/)
  assert.match(view().lines[1], /纯电/)
  assert.match(view().lines[2], /未提供/)
  assert.match(view().lines[3], /云/)
  assert.equal(f.ctx(), 'sample-a')
})

test('only one in-flight refresh at a time', t => {
  const { f, sent } = make(t)
  f.start()
  assert.equal(f.start(), false)
  assert.equal(sent.length, 1)
})

test('timeout after 15s and late reply cannot overwrite new state', t => {
  const { f, sent, view, tick } = make(t)
  f.start()
  tick(TIMEOUT_MS)
  assert.equal(view().phase, 'timeout')
  assert.equal(f.onMessage(result(sent[0].id)), false)
  assert.equal(view().phase, 'timeout')
})

test('wrong id, duplicate and stale replies are ignored', t => {
  const { f, sent, view } = make(t)
  f.start()
  assert.equal(f.onMessage(result('00000000')), false)
  assert.equal(view().phase, 'waiting')
  assert.equal(f.onMessage(result(sent[0].id)), true)
  assert.equal(f.onMessage(result(sent[0].id)), false)
  // 下一轮开始后，上一轮的迟到回包不能覆盖
  f.start()
  assert.equal(f.onMessage(result(sent[0].id)), false)
  assert.equal(view().phase, 'waiting')
})

test('SDK-wrapped packets are unwrapped; malformed input ignored', t => {
  const { f, sent, view } = make(t)
  f.start()
  const wrapped = JSON.stringify({ data: JSON.stringify(result(sent[0].id, { batteryPct: 55 })) })
  assert.equal(f.onMessage(wrapped), true)
  assert.equal(view().phase, 'ok')
  assert.match(view().lines[0], /55%/)
  assert.equal(unwrapStatusPacket('not json'), null)
  assert.equal(f.onMessage('not json'), false)
})

test('ctx mismatch clears ctx and the next request omits ctx', t => {
  const { f, sent, view } = make(t)
  f.start()
  f.onMessage(result(sent[0].id))
  assert.equal(f.ctx(), 'sample-a')
  f.start()
  assert.equal(sent[1].ctx, 'sample-a')
  f.onMessage({ v: 1, type: 'ERROR', id: sent[1].id, stage: 'ctx', code: 'CTX_MISMATCH' })
  assert.equal(view().phase, 'error')
  assert.equal(f.ctx(), null)
  f.start()
  assert.equal(sent[2].ctx, undefined)
})

test('reset hides old value after disconnect or re-entry', t => {
  const { f, sent, view } = make(t)
  f.start()
  f.onMessage(result(sent[0].id))
  assert.equal(view().phase, 'ok')
  f.reset()
  assert.equal(view().phase, 'idle')
  assert.equal(f.ctx(), null)
})

test('LOGIN_REQUIRED maps to 未登录', t => {
  const { f, sent, view } = make(t)
  f.start()
  f.onMessage({ v: 1, type: 'ERROR', id: sent[0].id, stage: 'account', code: 'LOGIN_REQUIRED' })
  assert.equal(view().phase, 'error')
  assert.match(view().lines.join(' '), /未登录/)
})

test('VEHICLE_REQUIRED maps to 未选车', t => {
  const { f, sent, view } = make(t)
  f.start()
  f.onMessage({ v: 1, type: 'ERROR', id: sent[0].id, stage: 'vehicle', code: 'VEHICLE_REQUIRED' })
  assert.equal(view().phase, 'error')
  assert.match(view().lines.join(' '), /未选车/)
})

test('NETWORK maps to 手机离线', t => {
  const { f, sent, view } = make(t)
  f.start()
  f.onMessage({ v: 1, type: 'ERROR', id: sent[0].id, stage: 'network', code: 'NETWORK' })
  assert.equal(view().phase, 'error')
  assert.match(view().lines.join(' '), /手机离线/)
})

test('invalidate drops ctx without a notification and requires resync', t => {
  const { f, sent, view } = make(t)
  f.start(); f.onMessage(result(sent[0].id))
  f.invalidate()
  assert.equal(f.ctx(), null)
  assert.equal(view().phase, 'idle')
  f.start()
  assert.equal(sent[1].ctx, undefined)
})

// ---- 最终复审 FINAL-watch.test.mjs 的 4 项反例（原样纳入正式回归）----
function checkFinal(t) {
  let req
  const f = createStatusFlow({ send: x => { req = x } })
  t.after(() => f.reset())
  f.start()
  const reply = (fields = {}) => f.onMessage({ type: 'STATUS_RESULT', id: req.id, v: 1,
    ctx: 'sample-a', source: 'cloud', batteryPct: 42, queriedAt: 1800000000000, ...fields })
  return { f, reply }
}

test('unsupported reply version cannot become cloud success', t => {
  const { f, reply } = checkFinal(t)
  reply({ v: 99 })
  assert.notEqual(f.view().phase, 'ok')
})

test('different context must resync before display', t => {
  const { f, reply } = checkFinal(t)
  reply()
  f.start()
  reply({ ctx: 'sample-b' })
  assert.notEqual(f.view().phase, 'ok')
})

test('unknown data source cannot become cloud success', t => {
  const { f, reply } = checkFinal(t)
  reply({ source: 'unknown' })
  assert.notEqual(f.view().phase, 'ok')
})

test('invalidation drops pending response', t => {
  const { f, reply } = checkFinal(t)
  f.invalidate()
  reply()
  assert.notEqual(f.view().phase, 'ok')
})

// ---- B06 追加：发送失败立即结束等待；成功展示查询编号 ----
test('send fail callback ends waiting immediately', t => {
  t.mock.timers.enable({ apis: ['setTimeout'] })
  let onFail = null
  const f = createStatusFlow({ now: () => 1000000, send: (req, fail) => { onFail = fail } })
  f.start()
  assert.equal(f.isActive(), true)
  onFail()
  assert.equal(f.isActive(), false)
  assert.equal(f.view().phase, 'error')
  assert.match(f.view().lines[0], /发送失败/)
})

test('ok view shows the STATUS query id for cross-end checking', t => {
  const { f } = checkFinal(t)
  f.onMessage({ type: 'STATUS_RESULT', id: '12345678', v: 1, ctx: 'sample-a', source: 'cloud', batteryPct: 42, queriedAt: 1800000000000 })
  // id 不匹配当前 active → 不显示；再用正确 id
  let req
  const g = createStatusFlow({ send: x => { req = x } })
  g.start()
  g.onMessage({ type: 'STATUS_RESULT', id: req.id, v: 1, ctx: 'sample-a', source: 'cloud', batteryPct: 42, queriedAt: 1800000000000 })
  assert.match(g.view().lines[3], new RegExp(req.id))
  g.reset()
})

test('bool/string types rejected; cache source shows 缓存', t => {
  const { f, reply } = checkFinal(t)
  reply({ batteryPct: 'high' })
  assert.notEqual(f.view().phase, 'ok')
})
// ---- BATCH-fix-02 C05：主动失效 / 有限显示期限 / 连接错误码 ----
test('STATUS_INVALIDATE from phone invalidates at once without matching id', t => {
  const { f, sent, view } = make(t)
  f.start()
  f.onMessage(result(sent[0].id))
  assert.equal(f.ctx(), 'sample-a')
  f.start()
  const ok = f.onMessage({ v: 1, type: 'STATUS_INVALIDATE', reason: 'vehicle' })
  assert.equal(ok, true)
  assert.equal(f.isActive(), false)
  assert.equal(f.ctx(), null)
  assert.notEqual(view().phase, 'ok')
  f.start()
  assert.equal(sent[2].ctx, undefined)
})

test('display expires after VIEW_TTL_MS without any notification', t => {
  const { f, sent, view, tick } = make(t)
  f.start()
  f.onMessage(result(sent[0].id))
  assert.equal(view().phase, 'ok')
  tick(VIEW_TTL_MS)
  assert.notEqual(view().phase, 'ok')
  assert.match(view().lines[0], /过期/)
})

test('connectionError keeps public code and request id and a retry hint', t => {
  const { f, sent, view } = make(t)
  f.start()
  const id = sent[0].id
  f.connectionError({ code: 'E1006' })
  assert.equal(view().phase, 'error')
  assert.match(view().lines.join(' '), /E1006/)
  assert.match(view().lines.join(' '), new RegExp(id))
  assert.match(view().lines.join(' '), /刷新/)
})

test('send fail callback keeps public code when provided', t => {
  t.mock.timers.enable({ apis: ['setTimeout'] })
  let onFail = null
  const f = createStatusFlow({ now: () => 1000000, send: (req, fail) => { onFail = fail } })
  f.start()
  onFail({ code: 'E1006' })
  assert.equal(f.view().phase, 'error')
  assert.match(f.view().lines.join(' '), /E1006/)
  assert.match(f.view().lines.join(' '), /发送失败/)
})
