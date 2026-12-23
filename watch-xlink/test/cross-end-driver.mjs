// 跨端集成验证驱动：手表状态机（watch-xlink/src/status.js，真实实现）<-> 手机 StatusResponder（真实 Kotlin）。
// 由 CrossEndIntegrationTest.kt 启动：stdin 收命令，stdout 回结果。
// 命令：START（发起一次刷新，输出 REQ <json>）；<STATUS_RESULT/ERROR json>（喂给状态机）；
//       INVALIDATE（失效）；VIEW（读当前视图）。
import { createStatusFlow } from '../src/status.js'
import readline from 'node:readline'

const rl = readline.createInterface({ input: process.stdin, crlfDelay: Infinity })
const out = (s) => process.stdout.write(s + '\n')
const flow = createStatusFlow({
  send: (req) => { out('REQ ' + JSON.stringify(req)) },
  onChange: () => {}
})

async function main() {
  for await (const raw of rl) {
    const cmd = String(raw).trim()
    if (!cmd) continue
    if (cmd === 'START') { flow.start(); continue }
    if (cmd === 'INVALIDATE') { flow.invalidate(); out('VIEW ' + JSON.stringify(flow.view())); continue }
    if (cmd === 'VIEW') { out('VIEW ' + JSON.stringify(flow.view())); out('CTX ' + JSON.stringify(flow.ctx())); continue }
    let parsed
    try { parsed = JSON.parse(cmd) } catch (e) { out('BAD ' + e.message); continue }
    const handled = flow.onMessage(parsed)
    out('HANDLED ' + handled)
    out('VIEW ' + JSON.stringify(flow.view()))
    out('CTX ' + JSON.stringify(flow.ctx()))
  }
}
main().catch((e) => { out('ERR ' + (e && e.message)); process.exit(1) })
