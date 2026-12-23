const labels = ['模块加载', '手机连接', '创建实例', '手机版本', '应用连接', '发送测试', '连接事件', '异步错误', '本轮编号', '手机回执']
const reasons = {
  1000: '未知', 1001: '未安装', 1002: '未接健康', 1006: '蓝牙断开', 1007: '指纹不符',
  400: '权限拒绝', 402: '未声明权限'
}

function number(value) {
  return /^-?[0-9]+$/.test(String(value)) ? String(value) : ''
}

// Some firmware calls fail(data, code), while onError can receive one object.
function error(data, code) {
  const raw = number(code) || number(data && data.code) || number(data && data.errCode) || number(data)
  return raw ? 'E' + raw + (reasons[raw] ? ' ' + reasons[raw] : '') : '失败 无码'
}

function status(data, app) {
  const raw = number(data == null ? undefined : data.status)
  if (raw === '1') return '已连接 1'
  if (raw === '0' || (app && raw === '2')) return '未连接 ' + raw
  return raw ? '未知状态 ' + raw : '缺少状态'
}

function version(data) {
  const raw = number(data == null ? undefined : data.version)
  if (raw === '-1') return '未安装 -1'
  return raw ? '版本号 ' + raw : '缺少版本'
}

export function check(load, render) {
  const values = labels.map(() => '待检测')
  const id = String(Date.now()).slice(-8)
  values[8] = id
  let sent = false
  let matched = false
  let alive = true
  let timer
  let conn
  let events = ''
  const codes = []

  function rows(done) {
    const list = labels.map((label, i) => label + '   ' + (done && values[i] === '待检测' ? '跳过' : values[i]))
    for (let i = 1; i < codes.length; i++) list.push('异步错误   ' + codes[i])
    return list
  }

  function update(index, result) {
    if (!alive) return
    values[index] = result
    render(rows(false), false)
  }

  function stop() {
    if (!alive) return
    alive = false
    clearTimeout(timer)
    try {
      if (conn && typeof conn.close === 'function') conn.close({})
    } catch (e) { /* Only release this test instance. */ }
  }

  function finish() {
    if (!alive) return
    stop()
    render(rows(true), true)
  }

  function call(index, target, method, parse, next, payload) {
    if (!alive) return
    let settled = false
    function settle(text) {
      if (!alive || settled) return
      settled = true
      clearTimeout(timer)
      update(index, text)
      next()
    }
    update(index, '检测中')
    try {
      if (typeof target[method] !== 'function') return settle('缺少接口')
      timer = setTimeout(() => settle('超时 4秒'), 4000)
      const options = {
        success: data => settle(parse(data)),
        fail: (data, code) => settle(error(data, code))
      }
      if (payload) options.data = payload
      target[method](options)
    } catch (e) { settle(error(e)) }
  }

  function observe() {
    // Allow delayed connection errors to arrive after the last method returns.
    timer = setTimeout(() => {
      if (values[6] === '监听中') update(6, '无开关事件')
      if (values[7] === '监听中') update(7, '未收到')
      if (values[9] === '等待中') update(9, '未收到')
      finish()
    }, 8000)
  }

  function create(manager) {
    try {
      if (typeof manager.instance !== 'function') {
        update(2, '缺少接口')
        return finish()
      }
      // SHA-256 of the X300 0.1.2 debug APK signing certificate.
      conn = manager.instance({
        package: 'dev.lynkco.probe',
        fingerprint: '874c2dbb74505da9fa0547725dc6e948ec4a08d7d01b574676f9cda839bba368'
      })
      if (!conn) {
        update(2, '返回空值')
        return finish()
      }
    } catch (e) {
      update(2, error(e))
      return finish()
    }
    update(2, '已创建')
    update(7, '监听中')
    try {
      conn.onError = (data, code) => {
        if (!alive) return
        const result = error(data, code)
        if (codes.indexOf(result) === -1) codes.push(result)
        update(7, codes[0])
      }
    } catch (e) { update(7, error(e)) }
    update(6, '监听中')
    function event(name) {
      events = (events + name).slice(-6)
      update(6, events)
    }
    try {
      conn.onOpen = () => event('开')
      conn.onClose = () => event('关')
    } catch (e) { update(6, error(e)) }
    try {
      conn.onMessage = packet => {
        if (!alive || !sent || matched) return
        let value = packet
        try {
          for (let i = 0; i < 6 && value; i++) {
            if (typeof value === 'string') value = JSON.parse(value)
            if (value.type === 'PONG') {
              matched = value.id === id
              update(9, matched ? '往返成功' : '编号不符')
              return
            }
            value = value.msg || value.data || value.result
          }
        } catch (e) { /* Unrelated or malformed message. */ }
        update(9, '格式不符')
      }
    } catch (e) { update(9, error(e)) }
    call(3, conn, 'getPeerDeviceClientVersion', version, () => {
      call(4, conn, 'getReadyState', data => status(data, true), () => {
        sent = true
        if (values[9] === '待检测') update(9, '等待中')
        call(5, conn, 'send', () => '调用成功', observe, { type: 'PING', id: id })
      })
    })
  }

  let manager
  try {
    manager = load()
    if (manager && manager.default && !manager.instance) manager = manager.default
    if (!manager) update(0, '模块为空')
    else update(0, '已加载')
  } catch (e) {
    update(0, error(e))
    finish()
    return stop
  }
  if (manager) call(1, manager, 'getPeerDeviceStatus', data => status(data, false), () => create(manager))
  else finish()
  return stop
}
