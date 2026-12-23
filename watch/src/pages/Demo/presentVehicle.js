import { STATE_STALE_MS } from './vehicleSession.js'

const ERROR_TEXT = Object.freeze({
  offline: '当前离线',
  rateLimited: '刷新受限，请稍后再试',
  unauthorized: '授权已失效，请重新授权',
  unavailable: '车况暂不可用',
  denied: '操作已拒绝',
  cancelled: '操作已取消',
  timeout: '响应超时',
  unknown: '查询暂无结论',
  conflict: '回执与目标不一致',
  invalidEvidence: '执行结果不完整'
})

function formatTime(capturedAt) {
  if (!Number.isFinite(capturedAt) || capturedAt < 0) return null
  const date = new Date(capturedAt)
  const hours = String(date.getHours()).padStart(2, '0')
  const minutes = String(date.getMinutes()).padStart(2, '0')
  const seconds = String(date.getSeconds()).padStart(2, '0')
  return `${hours}:${minutes}:${seconds}`
}

function climateLabel(state) {
  if (!state || typeof state.climate !== 'boolean') return '空调状态未知'
  return state.climate ? '空调已开启' : '空调已关闭'
}

function statusFor(snapshot, stale) {
  const state = snapshot.state
  const errorText = ERROR_TEXT[snapshot.error] || '操作未完成'

  if (snapshot.phase === 'sending') return '正在发送指令'
  if (snapshot.phase === 'waiting') return '等待车辆确认'
  if (snapshot.phase === 'needsPhone') return '请在手机确认'
  if (snapshot.phase === 'succeeded') return '操作成功'
  if (snapshot.phase === 'failed') return errorText
  if (snapshot.phase === 'unknown') return '结果待确认'
  if (snapshot.error) return errorText
  if (!state) return snapshot.refreshing ? '正在读取车况' : '尚未读取车况'
  if (stale) {
    return state.capturedAt === null
      ? '时间未知，暂不可操作'
      : '数据已过期，请刷新'
  }
  if (snapshot.refreshing) return '正在刷新车况'
  return '车况已就绪'
}

export function presentVehicle(snapshot, { now = Date.now } = {}) {
  const safeSnapshot = snapshot || {
    source: 'demo',
    state: null,
    refreshing: true,
    phase: 'idle',
    writeEnabled: false,
    canControl: false,
    stale: false,
    error: null
  }
  const state = safeSnapshot.state || null
  const currentTime = typeof now === 'function' ? now() : now
  const stale = Boolean(state) && (
    safeSnapshot.stale ||
    state.capturedAt === null ||
    !Number.isFinite(state.capturedAt) ||
    currentTime - state.capturedAt >= STATE_STALE_MS
  )
  const timeText = state ? formatTime(state.capturedAt) : null
  const climate = climateLabel(state)
  const knownClimate = state && typeof state.climate === 'boolean'
  const showControl = Boolean(safeSnapshot.writeEnabled && knownClimate)
  const sourceLabel = safeSnapshot.source === 'official'
    ? '官方'
    : safeSnapshot.source === 'demo'
      ? '模拟'
      : '来源未知'

  return {
    sourceLabel,
    batteryText: state && Number.isFinite(state.battery) && state.battery >= 0 && state.battery <= 100
      ? `${state.battery}%`
      : '电量未知',
    rangeText: state && Number.isFinite(state.rangeKm) && state.rangeKm >= 0
      ? `纯电 ${state.rangeKm} km`
      : '纯电续航未知',
    lockText: state && state.locked === true
      ? '已锁车'
      : state && state.locked === false
        ? '未锁车'
        : '锁车状态未知',
    climateText: climate,
    updatedText: timeText ? `更新时间 ${timeText}` : '更新时间未知',
    statusText: statusFor(safeSnapshot, stale),
    errorText: safeSnapshot.error ? (ERROR_TEXT[safeSnapshot.error] || '暂不可用') : '',
    showControl,
    actionText: knownClimate
      ? (state.climate ? '关闭空调' : '开启空调')
      : '',
    actionTarget: knownClimate ? !state.climate : null,
    controlDisabled: !safeSnapshot.canControl || stale,
    refreshDisabled: Boolean(safeSnapshot.refreshing),
    isStale: stale
  }
}
