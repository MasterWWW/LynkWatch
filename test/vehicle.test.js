import test from 'node:test'
import assert from 'node:assert/strict'
import { demoVehicle, confirmedClimate } from '../watch/src/pages/Demo/vehicle.js'

test('snapshot changes cannot alter the vehicle', () => {
  const car = demoVehicle()
  car.read().locked = false
  assert.equal(car.read().locked, true)
  assert.equal(car.unlock, undefined)
})

test('repeated requests set a target instead of toggling', () => {
  const car = demoVehicle()
  for (const desired of [true, true, false, false]) {
    assert.equal(confirmedClimate(car.setClimate(desired), desired), true)
    assert.equal(car.read().climate, desired)
  }
})

test('invalid values cannot change state', () => {
  const car = demoVehicle()
  for (const value of [null, 1, 'false', undefined]) {
    assert.throws(() => car.setClimate(value), TypeError)
  }
  assert.equal(car.read().climate, false)
})

test('reject missing, pending, failed or contradictory confirmations', () => {
  for (const reply of [null, {}, {status:'confirmed'}, {status:'accepted', state:{climate:true}},
    {status:'failed', state:{climate:true}}, {status:'confirmed', state:{climate:false}}]) {
    assert.equal(confirmedClimate(reply, true), false)
  }
})
