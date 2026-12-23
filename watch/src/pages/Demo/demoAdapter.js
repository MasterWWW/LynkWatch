import { demoVehicle } from './vehicle.js'

export const DEMO_SCENARIOS = Object.freeze([
  'normal',
  'stale',
  'accepted',
  'timeout',
  'disconnect',
  'phoneCancel',
  'denied',
  'conflict',
  'confirmed'
])

const VEHICLE_KEY = 'demo-1'
const FIVE_MINUTES = 5 * 60 * 1000

function readClock(now) {
  if (typeof now === 'function') return now
  if (typeof now === 'number' && Number.isFinite(now)) return () => now
  return Date.now
}

function cloneState(state) {
  return {
    source: state.source,
    vehicleKey: state.vehicleKey,
    capturedAt: state.capturedAt,
    battery: state.battery,
    rangeKm: state.rangeKm,
    locked: state.locked,
    climate: state.climate
  }
}

function cloneReply(reply) {
  if (!reply || typeof reply !== 'object') return reply
  return {
    ...reply,
    state: reply.state ? cloneState(reply.state) : reply.state
  }
}

function validateRequest(enabled, requestId) {
  if (typeof enabled !== 'boolean') throw new TypeError('Expected boolean climate target')
  if (typeof requestId !== 'string' || requestId.trim() === '') {
    throw new TypeError('Expected non-empty requestId')
  }
}

export function createDemoAdapter({ scenario = 'normal', now = Date.now } = {}) {
  if (!DEMO_SCENARIOS.includes(scenario)) throw new TypeError('Unknown demo scenario')

  const getNow = readClock(now)
  let car = demoVehicle()
  let currentScenario = scenario
  let readStateCalls = 0
  let setClimateCalls = 0
  let confirmedWrites = 0
  let getResultCalls = 0
  let initialReadAt = null
  let disconnectQueries = 0
  let generation = 0
  const usedRequestIds = new Set()
  const requests = new Map()
  const results = new Map()

  function snapshot(overrides = {}) {
    return {
      source: 'demo',
      vehicleKey: VEHICLE_KEY,
      capturedAt: getNow(),
      battery: 76,
      rangeKm: 108,
      locked: true,
      climate: car.read().climate,
      ...overrides
    }
  }

  function reset(nextScenario = currentScenario) {
    if (!DEMO_SCENARIOS.includes(nextScenario)) throw new TypeError('Unknown demo scenario')
    generation += 1
    car = demoVehicle()
    currentScenario = nextScenario
    readStateCalls = 0
    setClimateCalls = 0
    confirmedWrites = 0
    getResultCalls = 0
    initialReadAt = null
    disconnectQueries = 0
    usedRequestIds.clear()
    requests.clear()
    results.clear()
  }

  async function readState() {
    readStateCalls += 1

    if (currentScenario === 'stale') {
      if (readStateCalls === 1) {
        const capturedAt = getNow() - FIVE_MINUTES
        initialReadAt = capturedAt
        return cloneState(snapshot({
          capturedAt,
          battery: 0,
          rangeKm: null,
          locked: false,
          climate: false
        }))
      }
      return cloneState(snapshot({
        battery: 0,
        rangeKm: null,
        locked: false,
        climate: false
      }))
    }

    if (currentScenario === 'disconnect') {
      if (readStateCalls === 1) {
        initialReadAt = getNow()
        return cloneState(snapshot({
          capturedAt: initialReadAt,
          climate: false
        }))
      }
      if (readStateCalls === 2) {
        return cloneState(snapshot({ climate: true }))
      }
      return cloneState(snapshot({
        capturedAt: initialReadAt,
        climate: false
      }))
    }

    return cloneState(snapshot())
  }

  async function setClimate(enabled, requestId) {
    validateRequest(enabled, requestId)
    if (usedRequestIds.has(requestId)) throw new TypeError('Duplicate requestId')

    usedRequestIds.add(requestId)
    setClimateCalls += 1
    const request = {
      requestId,
      enabled,
      requestedAt: getNow(),
      generation
    }
    requests.set(requestId, request)

    const base = {
      vehicleKey: VEHICLE_KEY,
      requestId,
      target: enabled
    }

    if (currentScenario === 'timeout') {
      return new Promise(() => {})
    }

    if (currentScenario === 'denied') {
      const reply = { ...base, status: 'failed', reason: 'denied' }
      results.set(requestId, reply)
      return cloneReply(reply)
    }

    if (currentScenario === 'accepted') {
      const reply = { ...base, status: 'accepted' }
      results.set(requestId, reply)
      return cloneReply(reply)
    }

    if (currentScenario === 'phoneCancel') {
      const reply = { ...base, status: 'needsPhone' }
      results.set(requestId, reply)
      return cloneReply(reply)
    }

    if (currentScenario === 'conflict') {
      const reply = { ...base, status: 'accepted' }
      results.set(requestId, reply)
      return cloneReply(reply)
    }

    if (currentScenario === 'confirmed') {
      const reply = { ...base, status: 'accepted' }
      results.set(requestId, reply)
      return cloneReply(reply)
    }

    if (currentScenario === 'disconnect') {
      const reply = { ...base, status: 'accepted' }
      results.set(requestId, reply)
      return cloneReply(reply)
    }

    car.setClimate(enabled)
    confirmedWrites += 1
    const reply = {
      ...base,
      status: 'confirmed',
      state: snapshot({ climate: car.read().climate })
    }
    results.set(requestId, reply)
    return cloneReply(reply)
  }

  async function getResult(requestId) {
    if (typeof requestId !== 'string' || requestId.trim() === '') {
      throw new TypeError('Expected non-empty requestId')
    }

    getResultCalls += 1
    const request = requests.get(requestId)
    if (!request) return { status: 'unknown', vehicleKey: VEHICLE_KEY, requestId }

    if (currentScenario === 'disconnect') {
      disconnectQueries += 1
      if (disconnectQueries === 1) {
        const error = new Error('Demo query is offline')
        error.code = 'offline'
        throw error
      }
      return { status: 'unknown', vehicleKey: VEHICLE_KEY, requestId }
    }

    if (currentScenario === 'timeout') {
      return { status: 'unknown', vehicleKey: VEHICLE_KEY, requestId }
    }

    if (currentScenario === 'phoneCancel') {
      return {
        status: 'failed',
        vehicleKey: VEHICLE_KEY,
        requestId,
        target: request.enabled,
        reason: 'cancelled'
      }
    }

    if (currentScenario === 'conflict') {
      return cloneReply({
        status: 'confirmed',
        vehicleKey: VEHICLE_KEY,
        requestId,
        target: request.enabled,
        state: snapshot({
          capturedAt: Math.max(request.requestedAt, getNow()),
          climate: !request.enabled
        })
      })
    }

    if (currentScenario === 'confirmed') {
      const existing = results.get(requestId)
      if (existing && existing.status === 'confirmed') return cloneReply(existing)
      car.setClimate(request.enabled)
      confirmedWrites += 1
      const reply = {
        status: 'confirmed',
        vehicleKey: VEHICLE_KEY,
        requestId,
        target: request.enabled,
        state: snapshot({
          capturedAt: Math.max(request.requestedAt, getNow()),
          climate: car.read().climate
        })
      }
      results.set(requestId, reply)
      return cloneReply(reply)
    }

    const result = results.get(requestId)
    return result
      ? cloneReply(result)
      : { status: 'unknown', vehicleKey: VEHICLE_KEY, requestId }
  }

  function stats() {
    return {
      readStateCalls,
      setClimateCalls,
      confirmedWrites,
      getResultCalls
    }
  }

  return {
    source: 'demo',
    vehicleKey: VEHICLE_KEY,
    capabilities: { writeClimate: true },
    scenarios: DEMO_SCENARIOS,
    get scenario() {
      return currentScenario
    },
    readState,
    setClimate,
    getResult,
    reset,
    stats
  }
}
