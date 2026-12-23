// 编译后手表首页跨端集成驱动（源自 FINAL-02-home.mjs）：在 Node VM 执行 watch-xlink/build/watch-round/Home/index.js。
// 从仓库根目录运行：CompiledHomeIntegrationTest 以 stdin/stdout 驱动；--probe 跑生命周期探针（旧连接迟到 / 无通知过期）。
import fs from 'node:fs'
import vm from 'node:vm'
import assert from 'node:assert/strict'
import readline from 'node:readline'
const source = name => fs.readFileSync('watch-xlink/build/watch-round/Home/index.' + name, 'utf8')
const template = JSON.parse(source('template.json'))
const buttons = template.children.find(n => n.class === 'buttons').children
let page, conn, request, now = 1800000000000
const timers = new Map()
let key = 0
const sandbox = {
  Date: class extends Date { static now() {return now} },
  setTimeout(fn, delay) {timers.set(++key, {fn,at:now+delay}); return key},
  clearTimeout(k){timers.delete(k)},
  $app_require$(name) {
    assert.equal(name, '@app-module/system.interconnect')
    return { instance() {
      conn = {close(){},send({data,success}){request=data;success()}}
      return conn
    }}
  },
  $app_define$(name, deps, factory) {
    const m={}
    factory(sandbox.$app_require$,{},m)
    page=Object.assign({},m.exports,m.exports.data())
  },
  $app_bootstrap$(){}
}
vm.createContext(sandbox)
vm.runInContext(source('js'), sandbox)
function click(cls) {
  const name = buttons.find(b=>b.class===cls).events.click
  page[name]()
}
function start() {
  if(page.mode==='check') {
    assert.equal(page.statusLabel,'车辆状态')
    click('mode')
  }
  assert.equal(page.action,'刷新')
  now+=100
  request=null
  click('start')
  assert.equal(request?.type,'STATUS_GET')
  return request
}
function receive(data) {
  conn.onMessage({data:JSON.stringify({msg:JSON.stringify(data)})})
  const lines = [page.first,page.second,page.third,page.fourth]
  return {phase:page.heading==='车辆状态' && page.action==='刷新' && page.first.startsWith('电量')?'ok':'other',lines}
}
if(process.argv.includes('--probe')) {
  const first=start()
  const old=conn
  click('next')
  const second=start()
  old.onClose()
  const res = receive({v:1,type:'STATUS_RESULT',id:second.id,ctx:'sample-a',source:'cloud',batteryPct:75,queriedAt:now})
  console.log('late close of previous connection, expected ok, actual',res.phase,res.lines[0])
  click('next')
  const third=start()
  const current=receive({v:1,type:'STATUS_RESULT',id:third.id,ctx:'sample-a',source:'cloud',batteryPct:75,queriedAt:now})
  assert.equal(current.phase,'ok')
  now+=24*60*60*1000
  for (const {at,fn} of [...timers.values()]) if (at<=now) fn()
  console.log('visible after 24 simulated hours',page.first,'remaining timers',timers.size)
  if(res.phase!=='ok' || page.first===current.lines[0]) process.exitCode=1
  page.onDestroy()
} else {
  for await (const line of readline.createInterface({input:process.stdin})) {
    if(line==='START') { console.log('REQ '+JSON.stringify(start())); continue }
    const data=JSON.parse(line)
    const view=receive(data)
    assert.equal(view.phase,'ok')
    assert.ok(view.lines[3].includes(request.id))
    console.log('HANDLED '+(page.action==='刷新'))
    console.log('VIEW '+JSON.stringify(view))
    console.log('CTX '+JSON.stringify(vm.runInContext('statusFlow.ctx()',sandbox)))
  }
  page.onDestroy()
}