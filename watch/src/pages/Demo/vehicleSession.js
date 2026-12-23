export const CLIMATE_TIMEOUT_MS = 30 * 1000
export const STATE_STALE_MS = 5 * 60 * 1000

const BLOCKING_ERRORS = new Set([
  'offline',
  'rateLimited',
  'unauthorized',
  'unavailable'
])
const KNOWN_ERRORS = new Set([
  'offline',
  'rateLimited',
  'unauthorized',
  'unavailable',
  'denied',
  'cancelled',
  'timeout',
  'unknown',
  'conflict',
  'invalidEvidence'
])

let requestSequence = 0

function readClock(now) {
  if (typeof now === 'function') return now
  if (typeof now === 'number' && Number.isFinite(now)) return () => now
  return Date.now
}

function cloneState(state) {
  return state ? { ...state } : null
}

function cloneSnapshot(snapshot) {
  return {
    ...snapshot,
    state: cloneState(snapshot.state)
  }
}

function normalizeError(error) {
  const value = typeof error === 'string'
    ? error
    : error && (error.code || error.reason)
  return KNOWN_ERRORS.has(value) ? value : 'unavailable'
}

function normalizeState(raw) {
  const battery = Number.isFinite(raw.battery) && raw.battery >= 0 && raw.battery <= 100
    ? raw.battery
    : null
  const rangeKm = Number.isFinite(raw.rangeKm) && raw.rangeKm >= 0
    ? raw.rangeKm
    : null
  return {
    source: raw.source,
    vehicleKey: raw.vehicleKey,
    capturedAt: Number.isFinite(raw.capturedAt) && raw.capturedAt >= 0
      ? raw.capturedAt
      : null,
    battery,
    rangeKm,
    locked: typeof raw.locked === 'boolean' ? raw.locked : null,
    climate: typeof raw.climate === 'boolean' ? raw.climate : null
  }
}

function sameClimateState(left, right) {
  return left.battery === right.battery &&
    left.rangeKm === right.rangeKm &&
    left.locked === right.locked &&
    left.climate === right.climate
}

function shouldReplaceState(current, incoming) {
  if (!current) return true
  if (incoming.capturedAt === null) {
    return current.capturedAt === null && sameClimateState(current, incoming)
  }
  if (current.capturedAt === null) return true
  if (incoming.capturedAt > current.capturedAt) return true
  if (incoming.capturedAt < current.capturedAt) return false
  return sameClimateState(current, incoming)
}

export function createVehicleSession({
  adapter,
  now = Date.now,
  nextId = () => `request-${++requestSequence}`,
  schedule = (callback, delay) => setTimeout(callback, delay),
  cancel = handle => clearTimeout(handle)
} = {}) {
  if (!adapter || typeof adapter.readState !== 'function') {
    throw new TypeError('Expected adapter with readState()')
  }
  if (adapter.source !== 'demo' && adapter.source !== 'official') {
    throw new TypeError('Expected adapter source demo or official')
  }

  const getNow = readClock(now)
  const source = adapter.source
  const vehicleKey = adapter.vehicleKey
  const writePermission = typeof adapter.setClimate === 'function' &&
    (!adapter.capabilities || adapter.capabilities.writeClimate !== false)
  const hasResultQuery = typeof adapter.getResult === 'function'

  const listeners = new Set()
  let state = null
  let refreshing = false
  let refreshPromise = null
  let phase = 'idle'
  let pending = null
  let timer = null
  let connectionError = null
  let actionError = null
  let authorized = true
  let disposed = false
  let latestReadSequence = 0

  function currentStale() {
    if (!state) return false
    if (state.capturedAt === null) return true
    return getNow() - state.capturedAt >= STATE_STALE_MS
  }

  function blockingError() {
    return connectionError && BLOCKING_ERRORS.has(connectionError)
      ? connectionError
      : null
  }

  function canControlNow() {
    return !disposed &&
      writePermission &&
      authorized &&
      !pending &&
      !refreshing &&
      Boolean(state) &&
      typeof state.climate === 'boolean' &&
      !currentStale() &&
      !blockingError()
  }

  function currentSnapshot() {
    const writeEnabled = !disposed && writePermission && authorized
    return {
      source,
      state: cloneState(state),
      refreshing,
      phase,
      writeEnabled,
      canControl: canControlNow(),
      stale: currentStale(),
      error: actionError || connectionError,
      pendingTarget: pending ? pending.target : null,
      requestId: pending ? pending.requestId : null
    }
  }

  function notify() {
    if (disposed) return
    for (const listener of [...listeners]) {
      listener(cloneSnapshot(currentSnapshot()))
    }
  }

  function subscribe(listener) {
    if (typeof listener !== 'function') throw new TypeError('Expected listener function')
    if (disposed) return () => {}
    listeners.add(listener)
    listener(cloneSnapshot(currentSnapshot()))
    return () => {
      listeners.delete(listener)
    }
  }

  function clearTimer() {
    if (timer !== null) {
      cancel(timer)
      timer = null
    }
  }

  function isActiveRequest(request) {
    return !disposed && pending === request
  }

  function finishRequest(nextPhase, error = null) {
    clearTimer()
    pending = null
    phase = nextPhase
    actionError = error
  }

  function revokeAuthorization() {
    clearTimer()
    pending = null
    state = null
    authorized = false
    phase = 'failed'
    actionError = 'unauthorized'
    connectionError = 'unauthorized'
  }

  function markUnknown(request, reason = 'timeout', emit = true) {
    if (!isActiveRequest(request)) return
    clearTimer()
    phase = 'unknown'
    actionError = reason
    if (emit) notify()
  }

  function expirePendingIfDue(shouldNotify = false) {
    if (!pending) return false
    if (getNow() < pending.deadline) return false
    if (!['sending', 'waiting', 'needsPhone'].includes(phase)) return false
    clearTimer()
    phase = 'unknown'
    actionError = 'timeout'
    if (shouldNotify) notify()
    return true
  }

  function replyMatchesVehicle(reply) {
    return Boolean(reply) &&
      typeof reply === 'object' &&
      (!vehicleKey || reply.vehicleKey === vehicleKey)
  }

  function replyMatchesRequest(reply, request) {
    if (!replyMatchesVehicle(reply) || reply.requestId !== request.requestId) return false
    if (Object.prototype.hasOwnProperty.call(reply, 'target')) {
      return reply.target === request.target
    }
    return !['accepted', 'needsPhone', 'confirmed'].includes(reply.status)
  }

  function processReply(reply, request, emit = true) {
    if (!isActiveRequest(request) || !replyMatchesRequest(reply, request)) return 'ignored'

    if (reply.status === 'accepted') {
      phase = getNow() >= request.deadline ? 'unknown' : 'waiting'
      actionError = phase === 'unknown' ? 'timeout' : null
      if (emit) notify()
      return 'pending'
    }

    if (reply.status === 'needsPhone') {
      phase = getNow() >= request.deadline ? 'unknown' : 'needsPhone'
      actionError = phase === 'unknown' ? 'timeout' : null
      if (emit) notify()
      return 'pending'
    }

    if (reply.status === 'failed') {
      const reason = normalizeError(reply)
      if (reason === 'unauthorized') {
        revokeAuthorization()
        if (emit) notify()
        return 'terminal'
      }
      if (reason === 'timeout') {
        markUnknown(request, 'timeout', emit)
        return 'inconclusive'
      }
      finishRequest('failed', reason)
      if (emit) notify()
      return 'terminal'
    }

    if (reply.status === 'confirmed') {
      if (!reply.state ||
          reply.state.source !== source ||
          reply.state.vehicleKey !== vehicleKey ||
          reply.state.climate !== request.target) {
        markUnknown(request, 'conflict', emit)
        return 'inconclusive'
      }

      const confirmedState = normalizeState(reply.state)
      if (confirmedState.capturedAt === null ||
          confirmedState.capturedAt < request.startedAt ||
          (state && state.capturedAt !== null &&
            confirmedState.capturedAt < state.capturedAt)) {
        markUnknown(request, 'invalidEvidence', emit)
        return 'inconclusive'
      }

      state = confirmedState
      connectionError = null
      finishRequest('succeeded')
      if (emit) notify()
      return 'terminal'
    }

    if (reply.status === 'unknown') {
      markUnknown(
        request,
        getNow() >= request.deadline ? 'timeout' : 'unknown',
        emit
      )
      return 'inconclusive'
    }

    markUnknown(request, 'invalidEvidence', emit)
    return 'inconclusive'
  }

  async function readForSession() {
    const readSequence = ++latestReadSequence
    try {
      const raw = await adapter.readState()
      if (disposed || readSequence !== latestReadSequence) return false
      if (!raw || raw.source !== source || raw.vehicleKey !== vehicleKey) return false

      const incoming = normalizeState(raw)
      if (shouldReplaceState(state, incoming)) state = incoming
      connectionError = null
      if (!pending) {
        phase = 'idle'
        actionError = null
      }
      return true
    } catch (error) {
      if (disposed || readSequence !== latestReadSequence) return false
      const code = normalizeError(error)
      if (code === 'unauthorized') {
        revokeAuthorization()
        return false
      }
      connectionError = code
      if (!pending) {
        phase = 'idle'
        actionError = null
      }
      return false
    }
  }

  async function runRefresh() {
    refreshing = true
    expirePendingIfDue()
    notify()
    try {
      if (pending) {
        if (!hasResultQuery) {
          await readForSession()
          return
        }

        const request = pending
        let reply
        try {
          reply = await adapter.getResult(request.requestId)
        } catch (error) {
          if (disposed || pending !== request) return
          const code = normalizeError(error)
          if (code === 'unauthorized') {
            revokeAuthorization()
          } else {
            phase = 'unknown'
            actionError = code
            if (code === 'offline' || code === 'unavailable') connectionError = code
          }
          return
        }

        if (disposed || pending !== request) return
        connectionError = null
        const outcome = processReply(reply, request, false)
        if (outcome === 'inconclusive' && pending === request) {
          await readForSession()
        }
        return
      }

      await readForSession()
    } finally {
      if (!disposed) {
        refreshing = false
        refreshPromise = null
        notify()
      }
    }
  }

  function refresh() {
    if (disposed) return Promise.resolve(cloneSnapshot(currentSnapshot()))
    if (refreshPromise) return refreshPromise
    const operation = runRefresh()
    refreshPromise = operation
    return operation
  }

  function handleTransportFailure(error, request) {
    if (!isActiveRequest(request)) return false
    const code = normalizeError(error)
    if (code === 'unauthorized') {
      revokeAuthorization()
    } else {
      phase = 'unknown'
      actionError = code
      if (code === 'offline' || code === 'unavailable') connectionError = code
      clearTimer()
    }
    notify()
    return false
  }

  function setClimate(enabled) {
    if (typeof enabled !== 'boolean') {
      return Promise.reject(new TypeError('Expected boolean climate target'))
    }
    expirePendingIfDue(true)
    if (!canControlNow()) return Promise.resolve(false)
    if (enabled === state.climate) return Promise.resolve(false)

    let requestId
    try {
      requestId = nextId()
    } catch (error) {
      connectionError = 'unavailable'
      notify()
      return Promise.resolve(false)
    }
    if (typeof requestId !== 'string' || requestId.trim() === '') {
      connectionError = 'unavailable'
      notify()
      return Promise.resolve(false)
    }

    const startedAt = getNow()
    const request = {
      requestId,
      target: enabled,
      startedAt,
      deadline: startedAt + CLIMATE_TIMEOUT_MS
    }
    pending = request
    phase = 'sending'
    actionError = null
    connectionError = null
    timer = schedule(() => {
      timer = null
      if (!isActiveRequest(request)) return
      if (getNow() < request.deadline) {
        timer = schedule(() => expirePendingIfDue(true), request.deadline - getNow())
        return
      }
      expirePendingIfDue(true)
    }, CLIMATE_TIMEOUT_MS)
    notify()

    let operation
    try {
      operation = adapter.setClimate(enabled, requestId)
    } catch (error) {
      return Promise.resolve(handleTransportFailure(error, request))
    }

    return Promise.resolve(operation).then(
      reply => {
        if (!isActiveRequest(request)) return false
        processReply(reply, request)
        return currentSnapshot().phase === 'succeeded'
      },
      error => handleTransportFailure(error, request)
    )
  }

  function recheck() {
    if (disposed) return
    expirePendingIfDue()
    notify()
  }

  function dispose() {
    if (disposed) return
    disposed = true
    clearTimer()
    pending = null
    listeners.clear()
    refreshPromise = null
  }

  return {
    subscribe,
    refresh,
    setClimate,
    recheck,
    dispose,
    snapshot: () => cloneSnapshot(currentSnapshot())
  }
}
