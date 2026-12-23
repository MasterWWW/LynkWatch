import test from 'node:test'
import assert from 'node:assert/strict'
import { createDemoAdapter, DEMO_SCENARIOS } from '../watch/src/pages/Demo/demoAdapter.js'

test('demo adapter returns isolated snapshots and keeps valid zero and false values', async () => {
  let now = 1_700_000_000_000
  const adapter = createDemoAdapter({ scenario: 'stale', now: () => now })

  const first = await adapter.readState()
  assert.deepEqual(first, {
    source: 'demo',
    vehicleKey: 'demo-1',
    capturedAt: now - 5 * 60 * 1000,
    battery: 0,
    rangeKm: null,
    locked: false,
    climate: false
  })

  first.battery = 99
  first.locked = true
  assert.equal((await adapter.readState()).battery, 0)
  assert.equal((await adapter.readState()).locked, false)

  now += 1
  const fresh = await adapter.readState()
  assert.equal(fresh.capturedAt, now)
  assert.equal(fresh.battery, 0)
  assert.equal(fresh.locked, false)
})

test('demo adapter accepts absolute targets only and rejects invalid input', async () => {
  const adapter = createDemoAdapter({ now: 1_700_000_000_000 })
  assert.equal(adapter.unlock, undefined)

  for (const target of [true, true, false, false]) {
    const reply = await adapter.setClimate(target, `request-${adapter.stats().setClimateCalls}`)
    assert.equal(reply.status, 'confirmed')
    assert.equal(reply.target, target)
    assert.equal(reply.state.climate, target)
  }

  const callsBeforeInvalid = adapter.stats().setClimateCalls
  let invalidIndex = 0
  for (const value of [null, 1, 'false', undefined]) {
    await assert.rejects(
      adapter.setClimate(value, `invalid-${invalidIndex++}`),
      TypeError
    )
  }
  await assert.rejects(adapter.setClimate(true, ''), TypeError)
  assert.equal(adapter.stats().setClimateCalls, callsBeforeInvalid)
  assert.equal((await adapter.readState()).climate, false)

  await adapter.setClimate(true, 'unique-id')
  await assert.rejects(adapter.setClimate(true, 'unique-id'), TypeError)
  assert.equal(adapter.stats().setClimateCalls, callsBeforeInvalid + 1)
})

test('demo adapter scenarios keep progress, rejection, phone confirmation and evidence separate', async () => {
  assert.deepEqual(DEMO_SCENARIOS, [
    'normal', 'stale', 'accepted', 'timeout', 'disconnect',
    'phoneCancel', 'denied', 'conflict', 'confirmed'
  ])

  const accepted = createDemoAdapter({ scenario: 'accepted' })
  assert.equal((await accepted.setClimate(true, 'accepted-1')).status, 'accepted')
  assert.equal((await accepted.getResult('accepted-1')).status, 'accepted')
  assert.equal((await accepted.readState()).climate, false)
  assert.equal(accepted.stats().confirmedWrites, 0)

  const phoneCancel = createDemoAdapter({ scenario: 'phoneCancel' })
  assert.equal((await phoneCancel.setClimate(true, 'phone-1')).status, 'needsPhone')
  assert.deepEqual(
    await phoneCancel.getResult('phone-1'),
    {
      status: 'failed',
      vehicleKey: 'demo-1',
      requestId: 'phone-1',
      target: true,
      reason: 'cancelled'
    }
  )

  const denied = createDemoAdapter({ scenario: 'denied' })
  assert.equal((await denied.setClimate(true, 'denied-1')).reason, 'denied')
  assert.equal((await denied.readState()).climate, false)
  assert.equal(denied.stats().confirmedWrites, 0)

  const conflict = createDemoAdapter({ scenario: 'conflict' })
  assert.equal((await conflict.setClimate(true, 'conflict-1')).status, 'accepted')
  const conflictReply = await conflict.getResult('conflict-1')
  assert.equal(conflictReply.status, 'confirmed')
  assert.equal(conflictReply.target, true)
  assert.equal(conflictReply.state.climate, false)
  assert.equal(conflict.stats().confirmedWrites, 0)

  const confirmed = createDemoAdapter({ scenario: 'confirmed' })
  assert.equal((await confirmed.setClimate(false, 'confirmed-1')).status, 'accepted')
  assert.equal((await confirmed.getResult('confirmed-1')).state.climate, false)
  assert.equal(confirmed.stats().confirmedWrites, 1)
  await confirmed.getResult('confirmed-1')
  assert.equal(confirmed.stats().confirmedWrites, 1)
})

test('timeout and disconnect scenarios expose query-only recovery without extra writes', async () => {
  const timeout = createDemoAdapter({ scenario: 'timeout' })
  const hanging = timeout.setClimate(true, 'timeout-1')
  assert.equal(timeout.stats().setClimateCalls, 1)
  assert.equal((await timeout.getResult('timeout-1')).status, 'unknown')
  assert.equal(timeout.stats().confirmedWrites, 0)
  assert.equal(typeof hanging.then, 'function')

  let now = 1_700_000_000_000
  const disconnect = createDemoAdapter({ scenario: 'disconnect', now: () => now })
  const initial = await disconnect.readState()
  assert.equal(initial.climate, false)
  assert.equal((await disconnect.setClimate(true, 'disconnect-1')).status, 'accepted')

  await assert.rejects(
    disconnect.getResult('disconnect-1'),
    error => error.code === 'offline'
  )

  now += 10_000
  assert.equal((await disconnect.getResult('disconnect-1')).status, 'unknown')
  const current = await disconnect.readState()
  assert.equal(current.climate, true)
  assert.equal(current.capturedAt, now)

  now += 10_000
  assert.equal((await disconnect.getResult('disconnect-1')).status, 'unknown')
  const old = await disconnect.readState()
  assert.equal(old.climate, false)
  assert.equal(old.capturedAt, initial.capturedAt)

  assert.deepEqual(disconnect.stats(), {
    readStateCalls: 3,
    setClimateCalls: 1,
    confirmedWrites: 0,
    getResultCalls: 3
  })
})

test('reset starts a clean scenario and drops old request identifiers', async () => {
  const adapter = createDemoAdapter()
  await adapter.setClimate(true, 'old-request')
  assert.equal(adapter.stats().confirmedWrites, 1)

  adapter.reset('accepted')
  assert.equal(adapter.scenario, 'accepted')
  assert.deepEqual(adapter.stats(), {
    readStateCalls: 0,
    setClimateCalls: 0,
    confirmedWrites: 0,
    getResultCalls: 0
  })
  assert.equal((await adapter.readState()).climate, false)
  assert.equal((await adapter.setClimate(true, 'old-request')).status, 'accepted')
})
