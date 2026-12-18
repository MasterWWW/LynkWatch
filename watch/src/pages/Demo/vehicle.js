// Offline fixture only. No network, persisted state or real vehicle credentials.
export function demoVehicle() {
  let climate = false
  return {
    read() {
      return { battery: 76, rangeKm: 108, locked: true, climate }
    },
    setClimate(enabled) {
      if (typeof enabled !== 'boolean') throw new TypeError('Expected boolean')
      climate = enabled
      return { status: 'confirmed', state: this.read() }
    }
  }
}

// A transport ACK does not confirm the vehicle reached the requested state.
export function confirmedClimate(reply, desired) {
  return typeof desired === 'boolean' && !!reply &&
    reply.status === 'confirmed' && !!reply.state && reply.state.climate === desired
}
