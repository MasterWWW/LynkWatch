import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync, existsSync } from 'node:fs'

function readText(path) {
  return readFileSync(new URL(`../${path}`, import.meta.url), 'utf8')
}

test('manifest routes the round 466px watch to the existing Demo page without permissions', () => {
  const manifest = JSON.parse(readText('watch/src/manifest.json'))
  assert.equal(manifest.package, 'com.example.lynkwatch')
  assert.equal(manifest.name, '腕上车况')
  assert.equal(manifest.config.designWidth, 466)
  assert.deepEqual(manifest.deviceTypeList, ['watch'])
  assert.equal(manifest.router.entry, 'pages/Demo')
  assert.equal(manifest.router.pages['pages/Demo'].component, 'index')
  assert.equal(manifest.features.length, 0)
  assert.equal(manifest.permissions, undefined)
  assert.equal(existsSync(new URL(`../watch/src${manifest.icon}`, import.meta.url)), true)
  assert.equal(
    existsSync(new URL('../watch/src/pages/Demo/index.ux', import.meta.url)),
    true
  )
})

test('watch scaffold is ESM-compatible with root tests but declares no guessed build tooling', () => {
  const packageJson = JSON.parse(readText('watch/package.json'))
  assert.equal(packageJson.type, 'module')
  assert.equal(packageJson.private, true)
  assert.equal(packageJson.dependencies, undefined)
  assert.equal(packageJson.devDependencies, undefined)
  assert.equal(packageJson.scripts, undefined)
  assert.match(readText('watch/src/app.ux'), /<script>[\s\S]*onCreate\(\) \{\}/)
})

test('page uses the asynchronous session, explicit boolean targets and cleanup', () => {
  const page = readText('watch/src/pages/Demo/index.ux')
  assert.match(page, /const DEMO_SCENARIO = 'normal'/)
  assert.match(page, /createDemoAdapter/)
  assert.match(page, /createVehicleSession/)
  assert.match(page, /presentVehicle/)
  assert.match(page, /typeof view\.actionTarget !== 'boolean'/)
  assert.match(page, /activeSession\.setClimate\(view\.actionTarget\)/)
  assert.match(page, /onShow\(\)[\s\S]*activeSession\.recheck\(\)/)
  assert.match(page, /onDestroy\(\)[\s\S]*unsubscribe\(\)[\s\S]*activeSession\.dispose\(\)/)
  assert.match(page, /08 EM-P · \{\{sourceLabel\}\}/)
  assert.doesNotMatch(page, /confirmedClimate|vehicle\.read\(|demoVehicle\(/)
  assert.match(page, /value="刷新"/)
  assert.match(page, /value="\{\{actionText\}\}"/)
})
