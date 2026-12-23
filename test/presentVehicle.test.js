import test from 'node:test'
import assert from 'node:assert/strict'
import { presentVehicle } from '../watch/src/pages/Demo/presentVehicle.js'
import { STATE_STALE_MS } from '../watch/src/pages/Demo/vehicleSession.js'

const START = 1_700_000_000_000

function snapshot(overrides = {}) {
  return {
    source: 'demo',
    state: {
      source: 'demo',
      vehicleKey: 'demo-1',
      capturedAt: START,
      battery: 76,
      rangeKm: 108,
      locked: true,
      climate: false
    },
    refreshing: false,
    phase: 'idle',
    writeEnabled: true,
    canControl: true,
    stale: false,
    error: null,
    ...overrides
  }
}

test('presentation preserves zero and false without creating an invalid toggle', () => {
  const view = presentVehicle(snapshot({
    state: {
      source: 'demo',
      vehicleKey: 'demo-1',
      capturedAt: START,
      battery: 0,
      rangeKm: 0,
      locked: false,
      climate: true
    }
  }), { now: START })

  assert.equal(view.batteryText, '0%')
  assert.equal(view.rangeText, '纯电 0 km')
  assert.equal(view.lockText, '未锁车')
  assert.equal(view.climateText, '空调已开启')
  assert.equal(view.showControl, true)
  assert.equal(view.actionText, '关闭空调')
  assert.equal(view.actionTarget, false)
  assert.equal(view.controlDisabled, false)
  assert.match(view.updatedText, /^更新时间 \d{2}:\d{2}:\d{2}$/)
  assert.equal(view.sourceLabel, '模拟')
  assert.equal(view.statusText, '车况已就绪')
})

test('unknown fields and missing time never render nullable units or a guessed control', () => {
  const view = presentVehicle(snapshot({
    state: {
      source: 'demo',
      vehicleKey: 'demo-1',
      capturedAt: null,
      battery: null,
      rangeKm: null,
      locked: null,
      climate: null
    },
    canControl: false
  }), { now: START })

  assert.equal(view.batteryText, '电量未知')
  assert.equal(view.rangeText, '纯电续航未知')
  assert.equal(view.lockText, '锁车状态未知')
  assert.equal(view.climateText, '空调状态未知')
  assert.equal(view.updatedText, '更新时间未知')
  assert.equal(view.showControl, false)
  assert.equal(view.actionText, '')
  assert.equal(view.actionTarget, null)
  assert.equal(view.controlDisabled, true)
  assert.equal(view.statusText, '时间未知，暂不可操作')
  const visibleText = [
    view.sourceLabel,
    view.batteryText,
    view.rangeText,
    view.lockText,
    view.climateText,
    view.updatedText,
    view.statusText,
    view.errorText,
    view.actionText
  ].join(' ')
  assert.equal(/\bnull\b|\bundefined\b/.test(visibleText), false)
})

test('presentation rechecks the five-minute boundary even without a session notification', () => {
  const before = presentVehicle(snapshot(), {
    now: START + STATE_STALE_MS - 1
  })
  assert.equal(before.isStale, false)
  assert.equal(before.controlDisabled, false)

  const atBoundary = presentVehicle(snapshot(), {
    now: START + STATE_STALE_MS
  })
  assert.equal(atBoundary.isStale, true)
  assert.equal(atBoundary.controlDisabled, true)
  assert.equal(atBoundary.statusText, '数据已过期，请刷新')
  assert.equal(atBoundary.climateText, '空调已关闭')
})

test('progress and failure messages keep the trusted climate state separate', () => {
  const sending = presentVehicle(snapshot({ phase: 'sending', canControl: false }), {
    now: START
  })
  assert.equal(sending.statusText, '正在发送指令')
  assert.equal(sending.climateText, '空调已关闭')

  const waiting = presentVehicle(snapshot({ phase: 'waiting', canControl: false }), {
    now: START
  })
  assert.equal(waiting.statusText, '等待车辆确认')
  assert.equal(waiting.climateText, '空调已关闭')

  const phone = presentVehicle(snapshot({
    phase: 'needsPhone',
    canControl: false
  }), { now: START })
  assert.equal(phone.statusText, '请在手机确认')
  assert.equal(phone.climateText, '空调已关闭')

  const cancelled = presentVehicle(snapshot({
    phase: 'failed',
    error: 'cancelled',
    canControl: true
  }), { now: START })
  assert.equal(cancelled.statusText, '操作已取消')

  const denied = presentVehicle(snapshot({
    phase: 'failed',
    error: 'denied',
    canControl: true
  }), { now: START })
  assert.equal(denied.statusText, '操作已拒绝')

  const unknown = presentVehicle(snapshot({
    phase: 'unknown',
    error: 'timeout',
    canControl: false,
    state: {
      ...snapshot().state,
      climate: true
    }
  }), { now: START })
  assert.equal(unknown.statusText, '结果待确认')
  assert.equal(unknown.climateText, '空调已开启')
  assert.notEqual(unknown.statusText, '操作成功')

  const succeeded = presentVehicle(snapshot({
    phase: 'succeeded',
    canControl: true,
    state: {
      ...snapshot().state,
      climate: true
    }
  }), { now: START })
  assert.equal(succeeded.statusText, '操作成功')
  assert.equal(succeeded.climateText, '空调已开启')
})

test('read failures retain formatted state while disabling control', () => {
  const offline = presentVehicle(snapshot({
    canControl: false,
    error: 'offline'
  }), { now: START })
  assert.equal(offline.batteryText, '76%')
  assert.equal(offline.climateText, '空调已关闭')
  assert.equal(offline.statusText, '当前离线')
  assert.equal(offline.controlDisabled, true)

  const unauthorized = presentVehicle(snapshot({
    state: null,
    writeEnabled: false,
    canControl: false,
    error: 'unauthorized'
  }), { now: START })
  assert.equal(unauthorized.statusText, '授权已失效，请重新授权')
  assert.equal(unauthorized.batteryText, '电量未知')
  assert.equal(unauthorized.showControl, false)
})

test('read-only and initial loading snapshots expose no write entry', () => {
  const readOnly = presentVehicle(snapshot({
    source: 'official',
    writeEnabled: false,
    canControl: false
  }), { now: START })
  assert.equal(readOnly.sourceLabel, '官方')
  assert.equal(readOnly.showControl, false)
  assert.equal(readOnly.climateText, '空调已关闭')

  const firstLoad = presentVehicle({
    source: 'demo',
    state: null,
    refreshing: true,
    phase: 'idle',
    writeEnabled: true,
    canControl: false,
    stale: false,
    error: null
  }, { now: START })
  assert.equal(firstLoad.batteryText, '电量未知')
  assert.equal(firstLoad.statusText, '正在读取车况')
  assert.equal(firstLoad.showControl, false)
  assert.equal(firstLoad.refreshDisabled, true)
})
