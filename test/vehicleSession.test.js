import test from 'node:test'
import assert from 'node:assert/strict'
import { createDemoAdapter } from '../watch/src/pages/Demo/demoAdapter.js'
import {
  createVehicleSession,
  CLIMATE_TIMEOUT_MS,
  STATE_STALE_MS
} from '../watch/src/pages/Demo/vehicleSession.js'

const START = 1_700_000_000_000

function vehicleState(overrides = {}) {
  return {
    source: 'demo',
    vehicleKey: 'demo-1',
    capturedAt: START,
    battery: 76,
    rangeKm: 108,
    locked: true,
    climate: false,
    ...overrides
  }
}

function deferred() {
  let resolve
  let reject
  const promise = new Promise((resolvePromise, rejectPromise) => {
    resolve = resolvePromise
    reject = rejectPromise
  })
  return { promise, resolve, reject }
}

function createManualClock(start = START) {
  let current = start
  const tasks = []

  function runDue() {
    let ran = true
    while (ran) {
      ran = false
      for (const task of [...tasks]) {
        if (!task.cancelled && !task.done && task.runAt <= current) {
          task.done = true
          task.callback()
          ran = true
        }
      }
    }
  }

  return {
    now: () => current,
    schedule(callback, delay) {
      const task = {
        callback,
        runAt: current + delay,
        cancelled: false,
        done: false
      }
      tasks.push(task)
      return task
    },
    cancel(task) {
      task.cancelled = true
    },
    advance(milliseconds) {
      current += milliseconds
      runDue()
    },
    tasks
  }
}

function createQueuedReadAdapter(readResults) {
  const results = [...readResults]
  let readCalls = 0
  return {
    source: 'demo',
    vehicleKey: 'demo-1',
    capabilities: { writeClimate: true },
    get readCalls() {
      return readCalls
    },
    async readState() {
      readCalls += 1
      const next = results.length > 1 ? results.shift() : results[0]
      if (next instanceof Error) throw next
      return typeof next === 'function' ? next() : { ...next }
    },
    async setClimate() {
      throw new Error('Write should not be called')
    }
  }
}

test('subscription starts with source and null state, and concurrent refreshes are merged', async () => {
  const pendingReads = []
  let readCalls = 0
  const adapter = {
    source: 'demo',
    vehicleKey: 'demo-1',
    capabilities: { writeClimate: true },
    readState() {
      readCalls += 1
      return new Promise(resolve => pendingReads.push(resolve))
    },
    async setClimate() {
      throw new Error('Not expected')
    }
  }

  const session = createVehicleSession({ adapter, now: START })
  const snapshots = []
  const unsubscribe = session.subscribe(snapshot => snapshots.push(snapshot))
  assert.equal(snapshots[0].source, 'demo')
  assert.equal(snapshots[0].state, null)
  assert.equal(snapshots[0].writeEnabled, true)
  assert.equal(snapshots[0].canControl, false)

  const firstRefresh = session.refresh()
  const secondRefresh = session.refresh()
  assert.strictEqual(firstRefresh, secondRefresh)
  assert.equal(readCalls, 1)
  pendingReads[0](vehicleState())
  await firstRefresh

  assert.equal(snapshots.at(-1).state.battery, 76)
  assert.equal(snapshots.at(-1).canControl, true)
  assert.equal(snapshots.at(-1).refreshing, false)
  unsubscribe()
  session.dispose()
})

test('state expires at exactly five minutes and missing time cannot enable control', async () => {
  let current = START
  const adapter = createQueuedReadAdapter([vehicleState()])
  const session = createVehicleSession({ adapter, now: () => current })
  await session.refresh()

  current = START + STATE_STALE_MS - 1
  session.recheck()
  assert.equal(session.snapshot().stale, false)
  assert.equal(session.snapshot().canControl, true)

  current = START + STATE_STALE_MS
  session.recheck()
  assert.equal(session.snapshot().stale, true)
  assert.equal(session.snapshot().canControl, false)
  assert.equal(await session.setClimate(true), false)
  assert.equal(adapter.readCalls, 1)
  session.dispose()

  const unknownTimeAdapter = createQueuedReadAdapter([
    vehicleState({ capturedAt: null })
  ])
  const unknownTimeSession = createVehicleSession({
    adapter: unknownTimeAdapter,
    now: START
  })
  await unknownTimeSession.refresh()
  assert.equal(unknownTimeSession.snapshot().stale, true)
  assert.equal(unknownTimeSession.snapshot().canControl, false)
  assert.equal(await unknownTimeSession.setClimate(true), false)
  unknownTimeSession.dispose()
})

test('read failures retain the last trusted value and require a successful refresh before writing', async () => {
  const offline = new Error('No network')
  offline.code = 'offline'
  const first = vehicleState({ battery: 0, locked: false })
  const adapter = createQueuedReadAdapter([first, offline, first])
  const session = createVehicleSession({ adapter, now: START })

  await session.refresh()
  assert.equal(session.snapshot().state.battery, 0)
  assert.equal(session.snapshot().state.locked, false)

  await session.refresh()
  assert.deepEqual(session.snapshot().state, first)
  assert.equal(session.snapshot().error, 'offline')
  assert.equal(session.snapshot().canControl, false)
  assert.equal(await session.setClimate(true), false)

  await session.refresh()
  assert.equal(session.snapshot().error, null)
  assert.equal(session.snapshot().canControl, true)
  session.dispose()
})

test('stale reads cannot replace newer state or cross a disposed session', async () => {
  const fresh = vehicleState({
    capturedAt: START + 10_000,
    climate: true
  })
  const older = vehicleState({
    capturedAt: START + 5_000,
    climate: false
  })
  const adapter = createQueuedReadAdapter([fresh, older])
  const session = createVehicleSession({ adapter, now: () => START + 10_000 })
  await session.refresh()
  await session.refresh()
  assert.equal(session.snapshot().state.climate, true)
  assert.equal(session.snapshot().state.capturedAt, START + 10_000)
  session.dispose()

  const oldRead = deferred()
  const oldAdapter = {
    source: 'demo',
    vehicleKey: 'old-vehicle',
    capabilities: { writeClimate: true },
    readState() {
      return oldRead.promise
    }
  }
  const oldSession = createVehicleSession({ adapter: oldAdapter, now: START })
  const oldNotifications = []
  oldSession.subscribe(snapshot => oldNotifications.push(snapshot))
  const oldRefresh = oldSession.refresh()
  oldSession.dispose()
  const countAfterDispose = oldNotifications.length

  const newAdapter = createQueuedReadAdapter([
    vehicleState({ climate: true, capturedAt: START + 20_000 })
  ])
  const newSession = createVehicleSession({
    adapter: newAdapter,
    now: START + 20_000
  })
  await newSession.refresh()

  oldRead.resolve(vehicleState({
    vehicleKey: 'old-vehicle',
    climate: false,
    capturedAt: START + 30_000
  }))
  await oldRefresh

  assert.equal(oldNotifications.length, countAfterDispose)
  assert.equal(newSession.snapshot().state.climate, true)
  assert.equal(newSession.snapshot().state.capturedAt, START + 20_000)
  newSession.dispose()
})

test('five rapid clicks send one command and preserve the last trusted climate value', async () => {
  const initial = vehicleState()
  let writeCalls = 0
  const sentIds = []
  const transport = deferred()
  const adapter = {
    source: 'demo',
    vehicleKey: 'demo-1',
    capabilities: { writeClimate: true },
    async readState() {
      return { ...initial }
    },
    setClimate(target, requestId) {
      writeCalls += 1
      sentIds.push({ target, requestId })
      return transport.promise
    }
  }
  const session = createVehicleSession({ adapter, now: START })
  await session.refresh()

  const firstClick = session.setClimate(true)
  for (let index = 0; index < 4; index += 1) {
    assert.equal(await session.setClimate(true), false)
  }
  assert.equal(writeCalls, 1)
  assert.equal(sentIds.length, 1)
  assert.equal(sentIds[0].target, true)
  assert.equal(session.snapshot().phase, 'sending')
  assert.equal(session.snapshot().state.climate, false)
  assert.equal(session.snapshot().canControl, false)

  transport.resolve({
    status: 'accepted',
    vehicleKey: 'demo-1',
    requestId: sentIds[0].requestId,
    target: true
  })
  await firstClick
  assert.equal(session.snapshot().phase, 'waiting')
  assert.equal(session.snapshot().state.climate, false)
  assert.equal(session.snapshot().canControl, false)
  session.dispose()
})

test('timeout boundaries turn both silent and accepted requests into query-only unknown states', async () => {
  for (const acceptedFirst of [false, true]) {
    const initial = vehicleState()
    const clock = createManualClock(START)
    const transport = deferred()
    let resultQueries = 0
    let writes = 0
    let reads = 0
    const adapter = {
      source: 'demo',
      vehicleKey: 'demo-1',
      capabilities: { writeClimate: true },
      async readState() {
        reads += 1
        return { ...initial }
      },
      setClimate() {
        writes += 1
        return transport.promise
      },
      async getResult(requestId) {
        resultQueries += 1
        return { status: 'unknown', vehicleKey: 'demo-1', requestId }
      }
    }
    const session = createVehicleSession({
      adapter,
      now: clock.now,
      schedule: clock.schedule,
      cancel: clock.cancel
    })
    await session.refresh()
    const click = session.setClimate(true)
    if (acceptedFirst) {
      transport.resolve({
        status: 'accepted',
        vehicleKey: 'demo-1',
        requestId: session.snapshot().requestId,
        target: true
      })
      await click
      assert.equal(session.snapshot().phase, 'waiting')
    } else {
      assert.equal(session.snapshot().phase, 'sending')
    }

    clock.advance(CLIMATE_TIMEOUT_MS - 1)
    assert.equal(
      session.snapshot().phase,
      acceptedFirst ? 'waiting' : 'sending'
    )
    clock.advance(1)
    assert.equal(session.snapshot().phase, 'unknown')
    assert.equal(session.snapshot().error, 'timeout')
    assert.equal(session.snapshot().canControl, false)

    await session.refresh()
    assert.equal(writes, 1)
    assert.equal(resultQueries, 1)
    assert.equal(reads, 2)
    assert.equal(session.snapshot().phase, 'unknown')
    assert.equal(session.snapshot().state.climate, false)
    session.dispose()
  }
})

test('wrong vehicle, identifier, target or missing evidence never clears the pending request', async () => {
  const cases = [
    {
      name: 'wrong vehicle',
      result: requestId => ({
        status: 'confirmed',
        vehicleKey: 'demo-2',
        requestId,
        target: true,
        state: vehicleState({ climate: true, capturedAt: START + 1000 })
      }),
      expectedPhase: 'waiting',
      expectedClimate: false
    },
    {
      name: 'wrong identifier',
      result: () => ({
        status: 'confirmed',
        vehicleKey: 'demo-1',
        requestId: 'not-this-request',
        target: true,
        state: vehicleState({ climate: true, capturedAt: START + 1000 })
      }),
      expectedPhase: 'waiting',
      expectedClimate: false
    },
    {
      name: 'wrong target',
      result: requestId => ({
        status: 'confirmed',
        vehicleKey: 'demo-1',
        requestId,
        target: false,
        state: vehicleState({ climate: false, capturedAt: START + 1000 })
      }),
      expectedPhase: 'waiting',
      expectedClimate: false
    },
    {
      name: 'missing final state',
      result: requestId => ({
        status: 'confirmed',
        vehicleKey: 'demo-1',
        requestId,
        target: true
      }),
      expectedPhase: 'unknown',
      expectedClimate: false
    }
  ]

  for (const scenario of cases) {
    const initial = vehicleState()
    const adapter = {
      source: 'demo',
      vehicleKey: 'demo-1',
      capabilities: { writeClimate: true },
      async readState() {
        return { ...initial }
      },
      async setClimate(target, requestId) {
        return {
          status: 'accepted',
          vehicleKey: 'demo-1',
          requestId,
          target
        }
      },
      async getResult(requestId) {
        return scenario.result(requestId)
      }
    }
    const session = createVehicleSession({
      adapter,
      now: () => START + 1000
    })
    await session.refresh()
    await session.setClimate(true)
    await session.refresh()

    assert.equal(session.snapshot().phase, scenario.expectedPhase, scenario.name)
    assert.equal(
      session.snapshot().state.climate,
      scenario.expectedClimate,
      scenario.name
    )
    assert.equal(session.snapshot().canControl, false, scenario.name)
    session.dispose()
  }
})

test('only matching final evidence succeeds once and does not issue another query or write', async () => {
  const initial = vehicleState()
  let queries = 0
  let writes = 0
  const adapter = {
    source: 'demo',
    vehicleKey: 'demo-1',
    capabilities: { writeClimate: true },
    async readState() {
      return { ...initial }
    },
    async setClimate(target, requestId) {
      writes += 1
      return { status: 'accepted', vehicleKey: 'demo-1', requestId, target }
    },
    async getResult(requestId) {
      queries += 1
      return {
        status: 'confirmed',
        vehicleKey: 'demo-1',
        requestId,
        target: true,
        state: vehicleState({
          climate: true,
          capturedAt: START + 1000
        })
      }
    }
  }
  const session = createVehicleSession({
    adapter,
    now: () => START + 1000
  })
  const snapshots = []
  session.subscribe(snapshot => snapshots.push(snapshot))
  await session.refresh()
  await session.setClimate(true)
  await session.refresh()

  assert.equal(session.snapshot().phase, 'succeeded')
  assert.equal(session.snapshot().state.climate, true)
  assert.equal(session.snapshot().pendingTarget, null)
  assert.equal(snapshots.filter(snapshot => snapshot.phase === 'succeeded').length, 1)

  await session.refresh()
  await session.refresh()
  assert.equal(queries, 1)
  assert.equal(writes, 1)
  assert.equal(session.snapshot().phase, 'idle')
  session.dispose()
})

test('dispose cancels timers and ignores late callbacks and repeated terminal results', async () => {
  const interval = createManualClock(START)
  const transport = deferred()
  const initial = vehicleState()
  let writes = 0
  const adapter = {
    source: 'demo',
    vehicleKey: 'demo-1',
    capabilities: { writeClimate: true },
    async readState() {
      return { ...initial }
    },
    setClimate() {
      writes += 1
      return transport.promise
    },
    async getResult() {
      throw new Error('Must not query after disposal')
    }
  }
  const session = createVehicleSession({
    adapter,
    now: interval.now,
    schedule: interval.schedule,
    cancel: interval.cancel
  })
  const seen = []
  session.subscribe(snapshot => seen.push(snapshot))
  await session.refresh()
  const click = session.setClimate(true)
  const notificationsBeforeDispose = seen.length

  session.dispose()
  interval.advance(CLIMATE_TIMEOUT_MS)
  transport.resolve({
    status: 'accepted',
    vehicleKey: 'demo-1',
    requestId: 'late-request',
    target: true
  })
  await click

  assert.equal(seen.length, notificationsBeforeDispose)
  assert.equal(interval.tasks.every(task => task.cancelled || task.done), true)
  assert.equal(writes, 1)
  assert.equal(session.snapshot().canControl, false)
})

test('A01 normal replay writes once for enable and once for disable', async () => {
  const adapter = createDemoAdapter({ now: () => START })
  const session = createVehicleSession({ adapter, now: () => START })
  await session.refresh()
  assert.equal(session.snapshot().state.climate, false)
  await session.setClimate(true)
  assert.equal(session.snapshot().state.climate, true)
  await session.setClimate(false)
  assert.equal(session.snapshot().state.climate, false)
  await session.refresh()
  assert.deepEqual(adapter.stats(), {
    readStateCalls: 2,
    setClimateCalls: 2,
    confirmedWrites: 2,
    getResultCalls: 0
  })
  session.dispose()
})

test('A02 stale replay blocks before refresh and becomes actionable with a fresh timestamp', async () => {
  let current = START
  const adapter = createDemoAdapter({
    scenario: 'stale',
    now: () => current
  })
  const session = createVehicleSession({ adapter, now: () => current })
  await session.refresh()
  assert.equal(session.snapshot().state.battery, 0)
  assert.equal(session.snapshot().state.rangeKm, null)
  assert.equal(session.snapshot().state.locked, false)
  assert.equal(session.snapshot().stale, true)
  assert.equal(await session.setClimate(true), false)
  assert.equal(adapter.stats().setClimateCalls, 0)

  await session.refresh()
  assert.equal(session.snapshot().stale, false)
  assert.equal(session.snapshot().canControl, true)
  assert.equal(session.snapshot().state.battery, 0)
  session.dispose()
})

test('A03 accepted replay stays pending after five clicks', async () => {
  const adapter = createDemoAdapter({
    scenario: 'accepted',
    now: () => START
  })
  const session = createVehicleSession({ adapter, now: () => START })
  await session.refresh()
  await session.setClimate(true)
  for (let index = 0; index < 4; index += 1) {
    assert.equal(await session.setClimate(true), false)
  }
  assert.equal(adapter.stats().setClimateCalls, 1)
  assert.equal(session.snapshot().phase, 'waiting')
  assert.equal(session.snapshot().state.climate, false)
  assert.equal(session.snapshot().canControl, false)
  session.dispose()
})

test('A04 disconnect replay queries three times, keeps newer state and never reports success', async () => {
  let current = START
  const adapter = createDemoAdapter({
    scenario: 'disconnect',
    now: () => current
  })
  const session = createVehicleSession({ adapter, now: () => current })
  await session.refresh()
  const initialCapturedAt = session.snapshot().state.capturedAt
  await session.setClimate(true)

  await session.refresh()
  assert.equal(session.snapshot().phase, 'unknown')
  assert.equal(session.snapshot().error, 'offline')
  assert.equal(session.snapshot().state.climate, false)
  assert.equal(session.snapshot().state.capturedAt, initialCapturedAt)

  current += 10_000
  await session.refresh()
  assert.equal(session.snapshot().phase, 'unknown')
  assert.equal(session.snapshot().state.climate, true)
  assert.equal(session.snapshot().state.capturedAt, current)
  assert.notEqual(session.snapshot().phase, 'succeeded')

  current += 10_000
  await session.refresh()
  assert.equal(session.snapshot().phase, 'unknown')
  assert.equal(session.snapshot().state.climate, true)
  assert.equal(session.snapshot().state.capturedAt, START + 10_000)
  assert.equal(session.snapshot().canControl, false)
  assert.deepEqual(adapter.stats(), {
    readStateCalls: 3,
    setClimateCalls: 1,
    confirmedWrites: 0,
    getResultCalls: 3
  })
  session.dispose()

  const restartedAdapter = createDemoAdapter({
    scenario: 'normal',
    now: () => current
  })
  const restartedSession = createVehicleSession({
    adapter: restartedAdapter,
    now: () => current
  })
  await restartedSession.refresh()
  assert.equal(restartedAdapter.stats().readStateCalls, 1)
  assert.equal(restartedAdapter.stats().setClimateCalls, 0)
  assert.equal(restartedSession.snapshot().state.climate, false)
  restartedSession.dispose()
})

test('A05 phone cancel, denial, conflict and confirmed evidence remain distinguishable', async () => {
  const phoneAdapter = createDemoAdapter({ scenario: 'phoneCancel' })
  const phoneSession = createVehicleSession({ adapter: phoneAdapter })
  await phoneSession.refresh()
  await phoneSession.setClimate(true)
  assert.equal(phoneSession.snapshot().phase, 'needsPhone')
  assert.equal(phoneSession.snapshot().state.climate, false)
  await phoneSession.refresh()
  assert.equal(phoneSession.snapshot().phase, 'failed')
  assert.equal(phoneSession.snapshot().error, 'cancelled')
  assert.equal(phoneSession.snapshot().state.climate, false)
  phoneSession.dispose()

  const deniedAdapter = createDemoAdapter({ scenario: 'denied' })
  const deniedSession = createVehicleSession({ adapter: deniedAdapter })
  await deniedSession.refresh()
  await deniedSession.setClimate(true)
  assert.equal(deniedSession.snapshot().phase, 'failed')
  assert.equal(deniedSession.snapshot().error, 'denied')
  assert.equal(deniedSession.snapshot().state.climate, false)
  deniedSession.dispose()

  const conflictAdapter = createDemoAdapter({ scenario: 'conflict' })
  const conflictSession = createVehicleSession({ adapter: conflictAdapter })
  await conflictSession.refresh()
  await conflictSession.setClimate(true)
  await conflictSession.refresh()
  assert.equal(conflictSession.snapshot().phase, 'unknown')
  assert.equal(conflictSession.snapshot().error, 'conflict')
  assert.equal(conflictSession.snapshot().state.climate, false)
  assert.equal(conflictAdapter.stats().confirmedWrites, 0)
  conflictSession.dispose()

  const confirmedAdapter = createDemoAdapter({
    scenario: 'confirmed',
    now: () => START + 1000
  })
  const confirmedSession = createVehicleSession({
    adapter: confirmedAdapter,
    now: () => START + 1000
  })
  await confirmedSession.refresh()
  await confirmedSession.setClimate(true)
  await confirmedSession.refresh()
  assert.equal(confirmedSession.snapshot().phase, 'succeeded')
  assert.equal(confirmedSession.snapshot().state.climate, true)
  assert.equal(confirmedAdapter.stats().confirmedWrites, 1)
  confirmedSession.dispose()
})
