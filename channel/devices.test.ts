import { describe, expect, test, beforeEach } from 'bun:test'
import { generateKeyPairSync, sign, type KeyObject } from 'node:crypto'
import { mkdtempSync, writeFileSync, readFileSync, utimesSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { CLOCK_SKEW_MS, DeviceRegistry, deviceIdFor, signedText } from './devices.ts'

type Phone = { id: string; key: string; privateKey: KeyObject }

function phone(): Phone {
  const { publicKey, privateKey } = generateKeyPairSync('ec', { namedCurve: 'P-256' })
  const spki = publicKey.export({ format: 'der', type: 'spki' }) as Buffer
  return { id: deviceIdFor(spki), key: spki.toString('base64'), privateKey }
}

function headers(p: Phone, timeMs: number, method: string, path: string, withKey: boolean, name = 'Galaxy S26') {
  const signature = sign('sha256', Buffer.from(signedText(p.id, String(timeMs), method, path)), { key: p.privateKey, dsaEncoding: 'der' })
  const map = new Map<string, string>([
    ['x-noxi-device', p.id],
    ['x-noxi-time', String(timeMs)],
    ['x-noxi-signature', signature.toString('base64')],
  ])
  if (withKey) {
    map.set('x-noxi-key', p.key)
    map.set('x-noxi-name', name)
  }
  return { get: (n: string) => map.get(n.toLowerCase()) ?? null }
}

let dir: string
let now: number
let registry: DeviceRegistry

beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), 'noxi-devices-'))
  now = 1_765_000_000_000
  registry = new DeviceRegistry(join(dir, 'devices.json'), join(dir, 'pairing-open-until'), () => now)
})

describe('pairing', () => {
  test('the first phone pairs on its WebSocket upgrade, and is kept', () => {
    const a = phone()
    const check = registry.check(headers(a, now, 'GET', '/ws', true), 'GET', '/ws', true)
    expect(check.ok && check.paired).toBe(true)
    expect(registry.list().map(d => d.name)).toEqual(['Galaxy S26'])
    const saved = JSON.parse(readFileSync(join(dir, 'devices.json'), 'utf8'))
    expect(saved.devices[0].id).toBe(a.id)
    // A new registry reads it back: pairing is closed now.
    const again = new DeviceRegistry(join(dir, 'devices.json'), join(dir, 'pairing-open-until'), () => now)
    expect(again.pairingOpen()).toBe(false)
  })

  test('a second phone is refused until pairing is opened', () => {
    registry.check(headers(phone(), now, 'GET', '/ws', true), 'GET', '/ws', true)
    const b = phone()
    expect(registry.check(headers(b, now, 'GET', '/ws', true), 'GET', '/ws', true)).toEqual({ ok: false, reason: 'not_paired' })
    writeFileSync(join(dir, 'pairing-open-until'), String(Math.floor(now / 1000) + 600))
    const check = registry.check(headers(b, now + 1, 'GET', '/ws', true), 'GET', '/ws', true)
    expect(check.ok).toBe(true)
    expect(registry.list().length).toBe(2)
  })

  test('only the upgrade may pair, and a key must match its id', () => {
    const a = phone()
    expect(registry.check(headers(a, now, 'POST', '/upload', true), 'POST', '/upload', false)).toEqual({ ok: false, reason: 'not_paired' })
    const b = phone()
    const forged = headers({ ...b, id: a.id }, now, 'GET', '/ws', true)
    expect(registry.check(forged, 'GET', '/ws', true)).toEqual({ ok: false, reason: 'bad_signature' })
  })
})

describe('signed requests', () => {
  let a: Phone
  beforeEach(() => {
    a = phone()
    registry.check(headers(a, now, 'GET', '/ws', true), 'GET', '/ws', true)
  })

  test('a paired phone signs each request', () => {
    expect(registry.check(headers(a, now + 5, 'POST', '/upload', false), 'POST', '/upload', false).ok).toBe(true)
  })

  test('the signature covers the method and the path', () => {
    expect(registry.check(headers(a, now + 5, 'POST', '/upload', false), 'POST', '/message', false)).toEqual({ ok: false, reason: 'bad_signature' })
    expect(registry.check(headers(a, now + 6, 'GET', '/ws', false), 'POST', '/ws', false)).toEqual({ ok: false, reason: 'bad_signature' })
  })

  test('a request seen once is refused the second time', () => {
    const h = headers(a, now + 7, 'POST', '/message', false)
    expect(registry.check(h, 'POST', '/message', false).ok).toBe(true)
    expect(registry.check(h, 'POST', '/message', false)).toEqual({ ok: false, reason: 'replayed' })
  })

  test('a clock too far off is refused', () => {
    expect(registry.check(headers(a, now - CLOCK_SKEW_MS - 1, 'GET', '/ws', false), 'GET', '/ws', false)).toEqual({ ok: false, reason: 'stale' })
  })

  test('missing headers', () => {
    expect(registry.check({ get: () => null }, 'GET', '/ws', true)).toEqual({ ok: false, reason: 'missing' })
  })
})

test('a phone forgotten in the file (noxivision.sh unpair) is refused at once', () => {
  const a = phone()
  registry.check(headers(a, now, 'GET', '/ws', true), 'GET', '/ws', true)
  const b = phone()
  writeFileSync(join(dir, 'pairing-open-until'), String(Math.floor(now / 1000) + 600))
  registry.check(headers(b, now + 1, 'GET', '/ws', true), 'GET', '/ws', true)
  writeFileSync(join(dir, 'pairing-open-until'), '0')
  // Another process rewrites the file with only b; the mtime moves on.
  const kept = JSON.parse(readFileSync(join(dir, 'devices.json'), 'utf8')).devices.filter((d: { id: string }) => d.id === b.id)
  writeFileSync(join(dir, 'devices.json'), JSON.stringify({ devices: kept }))
  utimesSync(join(dir, 'devices.json'), new Date(Date.now() + 5000), new Date(Date.now() + 5000))
  expect(registry.check(headers(a, now + 2, 'POST', '/message', false), 'POST', '/message', false)).toEqual({ ok: false, reason: 'not_paired' })
  expect(registry.check(headers(b, now + 3, 'POST', '/message', false), 'POST', '/message', false).ok).toBe(true)
})

test('the signed text is the same on every platform', () => {
  expect(signedText('abc', '123', 'get', '/ws')).toBe('noxivision-device-v1\nabc\n123\nGET\n/ws')
})
