/**
 * Paired phones (docs/channel-server.md, "Paired phones").
 *
 * With NOXIVISION_DEVICE_KEYS=required, every request the token guards must also be signed by a
 * phone this server knows. Each phone makes an ECDSA P-256 key pair once and keeps the private key
 * in its secure hardware (Android Keystore, the iPhone's Secure Enclave). A leaked channel token
 * is then not enough to talk to Claude: the phone itself is needed too.
 *
 * A request carries:
 *   X-Noxi-Device     the phone's id: the first 32 hex digits of SHA-256 over its public key
 *   X-Noxi-Time       the phone's clock, in milliseconds since 1970
 *   X-Noxi-Signature  base64 of the DER ECDSA signature (SHA-256) over `signedText(...)`
 * and, on the WebSocket upgrade only:
 *   X-Noxi-Key        base64 of the public key (DER SubjectPublicKeyInfo)
 *   X-Noxi-Name       the phone's name, shown in `noxivision.sh devices`
 *
 * Pairing: an unknown phone that shows its key is paired when pairing is open, that is when no
 * phone is paired yet (the first one), or until the time in `pairing-open-until` (seconds since
 * 1970; `noxivision.sh pair` writes it). Otherwise it is refused with `device_not_paired`.
 */
import { createHash, createPublicKey, verify as verifySignature } from 'node:crypto'
import { readFileSync, writeFileSync, mkdirSync, statSync } from 'node:fs'
import { dirname } from 'node:path'

export type Device = {
  id: string
  name: string
  /** base64 DER SubjectPublicKeyInfo. */
  key: string
  added: string
  last_seen?: string
}

export type DeviceCheck =
  | { ok: true; device: Device; paired: boolean }
  | { ok: false; reason: 'missing' | 'not_paired' | 'bad_signature' | 'stale' | 'replayed' }

/** The text a phone signs: the same bytes on Android, iOS and here. */
export function signedText(deviceId: string, timeMs: string, method: string, path: string): string {
  return `noxivision-device-v1\n${deviceId}\n${timeMs}\n${method.toUpperCase()}\n${path}`
}

/** A phone's id, from its public key. */
export function deviceIdFor(spki: Buffer): string {
  return createHash('sha256').update(spki).digest('hex').slice(0, 32)
}

/** How far a phone's clock may be from ours. */
export const CLOCK_SKEW_MS = 5 * 60_000

type Headers = { get(name: string): string | null }

export class DeviceRegistry {
  private devices: Device[] = []
  /** The file's time when it was read: `noxivision.sh unpair` edits it while the server runs. */
  private readMtime = -1
  /** Signatures seen recently, so a request copied off the wire cannot be sent again. */
  private seen = new Map<string, number>()

  constructor(
    private readonly file: string,
    private readonly pairingFile: string,
    private readonly now: () => number = Date.now,
    private readonly log: (msg: string) => void = () => {},
  ) {
    this.reload()
  }

  list(): Device[] {
    this.reload()
    return this.devices.map(d => ({ ...d }))
  }

  /** Open while no phone is paired, or until the time `noxivision.sh pair` set. */
  pairingOpen(): boolean {
    this.reload()
    if (this.devices.length === 0) return true
    try {
      const until = Number(readFileSync(this.pairingFile, 'utf8').trim())
      return Number.isFinite(until) && until * 1000 > this.now()
    } catch {
      return false
    }
  }

  /**
   * Checks a request's signature. [path] is the URL's path without the query. The key and name
   * headers are read only when [mayPair] (the WebSocket upgrade).
   */
  check(headers: Headers, method: string, path: string, mayPair: boolean): DeviceCheck {
    const id = headers.get('x-noxi-device')?.trim() ?? ''
    const time = headers.get('x-noxi-time')?.trim() ?? ''
    const signature = headers.get('x-noxi-signature')?.trim() ?? ''
    if (!id || !time || !signature) return { ok: false, reason: 'missing' }

    const timeMs = Number(time)
    if (!Number.isFinite(timeMs) || Math.abs(this.now() - timeMs) > CLOCK_SKEW_MS) return { ok: false, reason: 'stale' }

    this.reload()
    let device = this.devices.find(d => d.id === id)
    let pairing = false
    if (!device) {
      const key = mayPair ? headers.get('x-noxi-key')?.trim() : undefined
      if (!key || !this.pairingOpen()) return { ok: false, reason: 'not_paired' }
      let spki: Buffer
      try {
        spki = Buffer.from(key, 'base64')
        createPublicKey({ key: spki, format: 'der', type: 'spki' })
      } catch {
        return { ok: false, reason: 'bad_signature' }
      }
      // The id must be the key's own, so one phone cannot take another's place.
      if (deviceIdFor(spki) !== id) return { ok: false, reason: 'bad_signature' }
      const name = (headers.get('x-noxi-name') ?? '').replace(/[^\p{L}\p{N} ._'()-]/gu, '').trim().slice(0, 60)
      device = { id, name: name || 'Phone', key, added: new Date(this.now()).toISOString() }
      pairing = true
    }

    if (!verifies(device.key, signedText(id, time, method, path), signature)) return { ok: false, reason: 'bad_signature' }

    this.prune()
    if (this.seen.has(signature)) return { ok: false, reason: 'replayed' }
    this.seen.set(signature, this.now())

    if (pairing) {
      this.devices.push(device)
      this.log(`paired a new phone: ${device.name} (${device.id.slice(0, 8)})`)
    }
    // Saved when a phone is paired, and at most once a minute for "last seen".
    const lastSeen = device.last_seen ? Date.parse(device.last_seen) : 0
    if (pairing || this.now() - lastSeen > 60_000) {
      device.last_seen = new Date(this.now()).toISOString()
      this.save()
    }
    return { ok: true, device: { ...device }, paired: pairing }
  }

  private prune() {
    const oldest = this.now() - 2 * CLOCK_SKEW_MS
    for (const [sig, at] of this.seen) if (at < oldest) this.seen.delete(sig)
  }

  /** Reads the file again when it changed since it was last read or written. */
  private reload() {
    let mtime: number
    try {
      mtime = statSync(this.file).mtimeMs
    } catch {
      mtime = 0
    }
    if (mtime === this.readMtime) return
    this.readMtime = mtime
    try {
      const parsed = JSON.parse(readFileSync(this.file, 'utf8')) as { devices?: Device[] }
      this.devices = (parsed.devices ?? []).filter(d => typeof d.id === 'string' && typeof d.key === 'string')
    } catch {
      this.devices = []
    }
  }

  private save() {
    try {
      mkdirSync(dirname(this.file), { recursive: true })
      writeFileSync(this.file, JSON.stringify({ devices: this.devices }, null, 2) + '\n', { mode: 0o600 })
      this.readMtime = statSync(this.file).mtimeMs
    } catch (e) {
      this.log(`could not save the paired phones: ${e}`)
    }
  }
}

function verifies(keyBase64: string, text: string, signatureBase64: string): boolean {
  try {
    const key = createPublicKey({ key: Buffer.from(keyBase64, 'base64'), format: 'der', type: 'spki' })
    return verifySignature('sha256', Buffer.from(text, 'utf8'), { key, dsaEncoding: 'der' }, Buffer.from(signatureBase64, 'base64'))
  } catch {
    return false
  }
}
