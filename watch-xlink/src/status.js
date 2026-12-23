// P3 手表只读状态协议 v1：表端状态机（纯函数，node --test 可测）
export const TIMEOUT_MS = 15000
/** C05：表端显示的有效期（毫秒）。到期自动失效，防止「手机主动通知丢失」时旧值永久留在屏幕上。 */
export const VIEW_TTL_MS = 30 * 60 * 1000

// SDK 可能包一层或几层（对象或 JSON 字符串）；最多 4 层。
export function unwrapStatusPacket(packet) {
  let value = packet
  for (let i = 0; i < 4 && value != null; i++) {
    if (typeof value === 'string') {
      try { value = JSON.parse(value) } catch (e) { return null }
    }
    if (value && typeof value === 'object' && typeof value.type === 'string') return value
    value = value && (value.msg || value.data || value.result)
  }
  return null
}

function fmtTime(ms) {
  if (ms == null) return '未提供'
  try { return new Date(ms).toISOString().replace('T', ' ').slice(0, 19) + 'Z' } catch (e) { return '未提供' }
}

const SAFE_CODE = /^[A-Za-z0-9_]{1,24}$/

function safeCode(raw) {
  if (raw == null) return ''
  const s = String(raw)
  return SAFE_CODE.test(s) ? s : ''
}

function errorLines(data) {
  const stage = data.stage || 'unknown'
  const code = safeCode(data.code)
  const tag = 'code ' + code + ' · 单 ' + String(data.id || '')
  if (code === 'LOGIN_REQUIRED') return ['未登录', '请先在手机登录领克账号', '登录后重试', tag]
  if (code === 'VEHICLE_REQUIRED') return ['未选车', '请在手机选择车辆', '选车后重试', tag]
  if (code === 'CTX_MISMATCH') return ['需要同步', '车辆已切换或状态已失效', '点刷新重新同步', tag]
  if (stage === 'network' || code === 'NETWORK') return ['手机离线', '请确认手机与 vivo 健康已连接', '稍后重试', tag]
  if (stage === 'timeout' || code === 'TIMEOUT') return ['手机无响应', '请确认手机在前台', '稍后重试', tag]
  return ['读取失败 ' + (SAFE_CODE.test(String(stage)) ? stage : 'unknown'), '请在手机查看错误', '稍后重试', tag]
}

const PROTOCOL_LINES = (why) => ['回复校验失败', why, '已隐藏旧值', '点刷新重新同步']

function badResult(data) {
  if (data.v !== 1) return '版本不支持'
  if (data.source !== 'cloud' && data.source !== 'cache') return '来源未知'
  if (typeof data.ctx !== 'string' || !data.ctx) return '缺少上下文'
  const numOrNull = (v) => v === null || v === undefined || typeof v === 'number'
  if (!numOrNull(data.batteryPct)) return '电量类型错误'
  if (!numOrNull(data.rangeKm)) return '续航类型错误'
  if (!numOrNull(data.sampledAt)) return '采样时间类型错误'
  if (typeof data.queriedAt !== 'number') return '查询时间类型错误'
  if (data.rangeKind != null && data.rangeKind !== 'electric' && data.rangeKind !== 'comprehensive') return '续航类型错误'
  return ''
}

export function createStatusFlow(opts = {}) {
  const now = opts.now || (() => Date.now())
  const timeoutMs = opts.timeoutMs || TIMEOUT_MS
  const ttlMs = opts.ttlMs || VIEW_TTL_MS
  const send = opts.send
  const onChange = opts.onChange || (() => {})
  let active = null
  let timer = null
  let expiry = null
  let seq = 0
  let ctx = null
  let view = { phase: 'idle', lines: ['车辆只读状态', '点「刷新」读取', '需手机已登录并选车', '数据仅来自手机'] }

  function emit(next) { view = next; onChange(view) }
  function waiting() { return { phase: 'waiting', lines: ['刷新中…', '正在请求手机', '等待车辆状态', '最长 15 秒'] } }
  function clearExpiry() { if (expiry) { clearTimeout(expiry); expiry = null } }

  // C05：有限显示期限 —— 成功显示后到点自动失效，不依赖「手机主动通知」一定送达。
  function armExpiry() {
    clearExpiry()
    expiry = setTimeout(() => {
      expiry = null
      if (view.phase !== 'ok') return
      emit({ phase: 'stale', lines: ['数据已过期', '超过 ' + Math.round(ttlMs / 60000) + ' 分钟未刷新', '请点「刷新」重新读取', ''] })
    }, ttlMs)
  }

  function start() {
    if (active) return false
    if (typeof send !== 'function') {
      emit({ phase: 'error', lines: ['无法发送', '缺少连接', '请重试', ''] })
      return false
    }
    clearExpiry()
    seq = (seq + 1) % 100
    const id = String((now() % 90000000) + 10000000 + seq).slice(0, 8)
    active = { id, at: now() }
    emit(waiting())
    timer = setTimeout(() => {
      if (!active || active.id !== id) return
      active = null
      emit({ phase: 'timeout', lines: ['刷新超时', '15 秒内没有手机回复', '请检查手机是否在前台', '点「刷新」重试'] })
    }, timeoutMs)
    // 发送失败（SDK fail 回调或抛异常）立即结束等待，不空等 15 秒；保留公开错误码、编号与重试建议。
    const sendFailed = (err) => {
      if (!active || active.id !== id) return
      clearTimeout(timer); active = null
      const code = safeCode(err && (err.code != null ? err.code : err.errCode != null ? err.errCode : err.errno))
      emit({ phase: 'error', lines: ['发送失败', code ? 'code ' + code : '连接异常', '请重试（点「刷新」）', '单 ' + id] })
    }
    try {
      const req = { v: 1, type: 'STATUS_GET', id }
      if (ctx) req.ctx = ctx
      send(req, sendFailed)
      return true
    } catch (e) {
      sendFailed(e)
      return false
    }
  }

  function onMessage(packet) {
    const data = unwrapStatusPacket(packet)
    if (!data) return false
    // C05：手机主动失效通知（退出 / 切车 / 授权撤销）——与当前请求编号无关，随时有效。
    if (data.type === 'STATUS_INVALIDATE') {
      invalidate(typeof data.reason === 'string' ? data.reason : undefined)
      return true
    }
    if (data.type !== 'STATUS_RESULT' && data.type !== 'ERROR') return false
    if (!active || data.id !== active.id) return false
    clearTimeout(timer); active = null
    if (data.type === 'ERROR') {
      if (data.code === 'CTX_MISMATCH') ctx = null
      emit({ phase: 'error', lines: errorLines(data) })
      return true
    }
    // B06：不是任何 STATUS_RESULT 都能当成功。版本/来源/上下文字段逐项校验；失败必须隐藏旧值并重新同步。
    const why = badResult(data)
    if (why) { emit({ phase: 'error', lines: PROTOCOL_LINES(why) }); return true }
    if (ctx !== null && data.ctx !== ctx) {
      ctx = null
      emit({ phase: 'error', lines: ['需要同步', '车辆上下文已变化', '点刷新重新同步', '单 ' + data.id] })
      return true
    }
    ctx = data.ctx // 首次同步（ctx 为空）接受手机发来的 ctx
    const battery = data.batteryPct == null ? '未提供' : data.batteryPct + '%'
    const range = data.rangeKm == null ? '未提供' : data.rangeKm + ' km'
    const kind = data.rangeKind === 'electric' ? '纯电' : data.rangeKind === 'comprehensive' ? '综合' : ''
    emit({
      phase: 'ok',
      lines: [
        '电量 ' + battery,
        '续航 ' + range + (kind ? ' · ' + kind : ''),
        '数据时间 ' + fmtTime(data.sampledAt) + ' · 有效 ' + Math.round(ttlMs / 60000) + ' 分钟',
        (data.source === 'cache' ? '缓存' : '云') + ' · 查询 ' + fmtTime(data.queriedAt) + ' · 单 ' + data.id
      ]
    })
    armExpiry()
    return true
  }

  function reset() {
    clearTimeout(timer); clearExpiry(); active = null; ctx = null
    emit({ phase: 'idle', lines: ['车辆只读状态', '点「刷新」读取', '需手机已登录并选车', '数据仅来自手机'] })
  }

  /** C05：失效。可带原因（phone 主动通知）：account / vehicle / auth；无参保持旧文案（phase=idle）。 */
  function invalidate(reason) {
    ctx = null
    if (active) { clearTimeout(timer); active = null }
    clearExpiry()
    if (reason === 'account') { emit({ phase: 'idle', lines: ['账号已变化', '请重新登录后再同步', '点「刷新」重新读取', ''] }); return }
    if (reason === 'vehicle') { emit({ phase: 'idle', lines: ['车辆已变化', '请重新选车后再同步', '点「刷新」重新读取', ''] }); return }
    if (reason === 'auth') { emit({ phase: 'idle', lines: ['授权已失效', '请先在手机重新授权', '点「刷新」重新读取', ''] }); return }
    if (reason === 'connection') { emit({ phase: 'idle', lines: ['连接已断开', '请确认 vivo 健康已连接', '点「刷新」重试', ''] }); return }
    emit({ phase: 'idle', lines: ['车辆状态已失效', '请重新同步', '点「刷新」读取', ''] })
  }

  /** C05：连接错误（SDK onError）——保留可公开错误码、请求编号与恢复建议。 */
  function connectionError(err) {
    const id = active ? active.id : ''
    const code = safeCode(err && (err.code != null ? err.code : err.errCode != null ? err.errCode : err.errno))
    ctx = null
    if (active) { clearTimeout(timer); active = null }
    clearExpiry()
    emit({
      phase: 'error',
      lines: ['连接已断开', code ? 'code ' + code : '连接异常', '请确认 vivo 健康已连接后点「刷新」重试', id ? '单 ' + id : '']
    })
  }

  return { start, onMessage, reset, invalidate, connectionError, view: () => view, ctx: () => ctx, isActive: () => active != null }
}