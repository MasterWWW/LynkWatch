import test from 'node:test'
import assert from 'node:assert/strict'
import { check } from '../src/check.js'

function run(t, overrides = {}, phone = o => o.success({status:1})) {
  t.mock.timers.enable({apis:['setTimeout']})
  const state = {closed:0}
  const conn = {
    getPeerDeviceClientVersion(o) { o.success({ version:3 }) },
    getReadyState(o) { o.success({status:1}) },
    send(o) { state.payload = o.data; o.success() },
    close() { state.closed++ },
    ...overrides
  }
  state.conn = conn
  state.stop = check(() => ({
    getPeerDeviceStatus:phone,
    instance(o) { state.target = o.package; state.fingerprint = o.fingerprint; return conn }
  }), (rows,done) => { state.rows=rows; state.done=done })
  return state
}

test('target, version, ping, events and cleanup', t => {
  const s=run(t)
  assert.equal(s.target,'dev.lynkco.probe')
  assert.equal(s.fingerprint,'874c2dbb74505da9fa0547725dc6e948ec4a08d7d01b574676f9cda839bba368')
  assert.equal(s.payload.type,'PING')
  assert.match(s.payload.id,/^[0-9]{8}$/)
  s.conn.onOpen()
  s.conn.onClose()
  t.mock.timers.tick(8000)
  assert.ok(s.done)
  assert.match(s.rows[1],/已连接 1/)
  assert.match(s.rows[3],/版本号 3/)
  assert.match(s.rows[5],/调用成功/)
  assert.match(s.rows[6],/开关/)
  assert.equal(s.closed,1)
})

test('missing module, exception and missing method do not hang', () => {
  for (const load of [()=>null,()=>{throw {code:402}},()=>({})]) {
    let result
    check(load,(rows,done)=>{if(done)result=rows})
    assert.match(result[0]+result[2],/模块为空|E402|缺少接口/)
    assert.match(result[4],/跳过/)
  }
})

test('device offline, missing app, ready status 2 and both error formats', t => {
  const s=run(t,{
    getPeerDeviceClientVersion(o){ o.success({version:-1}) },
    getReadyState(o){ o.success({status:2}) },
    send(o){ o.fail('offline',1006) }
  },o=>o.success({status:0}))
  s.conn.onError({code:1002})
  s.conn.onError('bad fingerprint',1007)
  t.mock.timers.tick(8000)
  for(const value of ['未连接 0','未安装 -1','未连接 2','E1006','E1002','E1007']) {
    assert.ok(s.rows.join(' ').includes(value))
  }
})

test('four independent timeouts, duplicate and late results ignored', t => {
  let late
  const s=run(t,{getPeerDeviceClientVersion(){},getReadyState(){},send(){}},o=>{late=o})
  for(let i=0;i<4;i++)t.mock.timers.tick(4000)
  late.success({status:1})
  t.mock.timers.tick(8000)
  assert.equal(s.rows.filter(x=>x.includes('超时')).length,4)
  assert.ok(s.done)
  s.conn.onError({code:1000})
  assert.match(s.rows[7],/未收到/)
})

test('cancel, missing API and errors without codes', t=>{
  const s=run(t,{getReadyState:undefined,send(o){o.fail('unknown');o.success()}})
  assert.match(s.rows[4],/缺少接口/)
  assert.match(s.rows[5],/失败 无码/)
  s.stop()
  s.stop()
  t.mock.timers.tick(5000)
  assert.equal(s.closed,1)
  assert.equal(s.done,false)
})

test('only matching PONG confirms delivery, including wrapped JSON', t=>{
  const s=run(t)
  s.conn.onMessage({data:{type:'PONG',id:'other'}})
  assert.match(s.rows[9],/编号不符/)
  s.conn.onMessage({data:JSON.stringify({msg:JSON.stringify({type:'PONG',id:s.payload.id})})})
  t.mock.timers.tick(8000)
  assert.match(s.rows[9],/往返成功/)
})

test('successful send and late PONG do not prove delivery', t=>{
  const s=run(t)
  t.mock.timers.tick(8000)
  s.conn.onMessage({data:{type:'PONG',id:s.payload.id}})
  assert.match(s.rows[9],/未收到/)
})
