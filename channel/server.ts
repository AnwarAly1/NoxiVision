#!/usr/bin/env bun
/**
 * Noxi Vision Channel for Claude Code.
 *
 * Bridges the Noxi Vision phone app (camera + voice + Meta glasses) into a
 * running Claude Code session via the MCP channel contract. Messages from the
 * phone arrive over WebSocket/HTTP and are pushed as channel notifications.
 * Claude replies via the reply tool, which forwards back to the phone.
 *
 * Supports:
 *  - Text messages (voice transcriptions)
 *  - Image uploads (camera frames, glasses frames)
 *  - Voice + image combo (describe what I see)
 *  - File attachments
 *  - ElevenLabs TTS for voice responses
 *  - The assistant (assistant.ts): Claude Code's permission prompts answered on the phone, tools
 *    the phone runs (calls, texts, contacts, reminders, media, its messages), and the phone's
 *    message notifications passed to Claude
 *  - Paired phones (devices.ts): with NOXIVISION_DEVICE_KEYS=required, each request is also
 *    signed by a phone this server knows
 */

import { Server } from '@modelcontextprotocol/sdk/server/index.js'
import { StdioServerTransport } from '@modelcontextprotocol/sdk/server/stdio.js'
import {
  ListToolsRequestSchema,
  CallToolRequestSchema,
} from '@modelcontextprotocol/sdk/types.js'
import { readFileSync, writeFileSync, mkdirSync, statSync, copyFileSync } from 'fs'
import { homedir, networkInterfaces } from 'os'
import { join, extname, basename } from 'path'
import type { ServerWebSocket } from 'bun'
import {
  ASSISTANT_INSTRUCTIONS,
  PHONE_TOOLS,
  PHONE_TOOL_NAMES,
  actionArgs,
  actionTimeout,
  confirmFrame,
  isNotice,
  isPermissionRequest,
  noticeContent,
  phoneContext,
  profileOf,
  type ConfirmFrame,
  type NoticeFrame,
  type PhoneProfile,
  type Told,
} from './assistant.ts'
import { DeviceRegistry } from './devices.ts'

// ── Config ──────────────────────────────────────────────────────────────────
const PORT = Number(process.env.NOXIVISION_PORT ?? 18790)
const STATE_DIR = join(homedir(), '.claude', 'channels', 'noxivision')
const INBOX_DIR = join(STATE_DIR, 'inbox')    // images from phone
const OUTBOX_DIR = join(STATE_DIR, 'outbox')  // files from Claude
const ENV_FILE = join(STATE_DIR, '.env')

// Load .env for ElevenLabs key
try {
  for (const line of readFileSync(ENV_FILE, 'utf8').split('\n')) {
    const m = line.match(/^(\w+)=(.*)$/)
    if (m && process.env[m[1]] === undefined) process.env[m[1]] = m[2]
  }
} catch {}

let ELEVENLABS_KEY = process.env.ELEVENLABS_API_KEY ?? ''
const ELEVENLABS_VOICE = process.env.ELEVENLABS_VOICE_ID ?? 'XB0fDUnXU5powFXDhCwa' // Charlotte
const ELEVENLABS_MODEL = 'eleven_flash_v2_5'

// ── Auth ──────────────────────────────────────────────────────────────────
// Generate a random token on first run, save it, reuse on restarts
function loadOrCreateToken(): string {
  const tokenFile = join(STATE_DIR, '.channel-token')
  try {
    const existing = readFileSync(tokenFile, 'utf8').trim()
    if (existing.length >= 16) return existing
  } catch {}
  // Generate a 32-char hex token
  const token = Array.from(crypto.getRandomValues(new Uint8Array(16)))
    .map(b => b.toString(16).padStart(2, '0'))
    .join('')
  mkdirSync(STATE_DIR, { recursive: true })
  writeFileSync(tokenFile, token, { mode: 0o600 })
  return token
}
const CHANNEL_TOKEN = process.env.NOXIVISION_TOKEN ?? loadOrCreateToken()

// Paired phones (devices.ts). `required` on a server the internet can reach (deploy/box sets it);
// anything else leaves the token alone in charge, as on a laptop on the LAN.
const DEVICE_KEYS = (process.env.NOXIVISION_DEVICE_KEYS ?? '').trim().toLowerCase() === 'required' ? 'required' : 'off'
const devices = new DeviceRegistry(join(STATE_DIR, 'devices.json'), join(STATE_DIR, 'pairing-open-until'), Date.now, m => log(m))

function checkAuth(req: Request): boolean {
  // Check Authorization header: "Bearer <token>"
  const authHeader = req.headers.get('authorization')
  if (authHeader === `Bearer ${CHANNEL_TOKEN}`) return true
  // Check query param: ?token=<token>
  const url = new URL(req.url)
  if (url.searchParams.get('token') === CHANNEL_TOKEN) return true
  return false
}

function unauthorized(): Response {
  return Response.json(
    { error: 'unauthorized', hint: 'Set the channel token in iOS app Settings → Channel Token' },
    { status: 401 }
  )
}

// ── Types ───────────────────────────────────────────────────────────────────
type WireOut =
  | { type: 'reply'; id: string; text: string; audio_url?: string }
  | { type: 'status'; status: string }
  | { type: 'thinking'; text: string }
  | ConfirmFrame
  | { type: 'confirm_closed'; id: string; reason: 'answered' | 'timeout' }
  | { type: 'action'; id: string; name: string; args: Record<string, string> }

/** One phone's WebSocket: what it said it can do in its `hello` (PROTOCOL.md §1.8). */
type Phone = {
  /** The paired phone's id, when device keys are required. */
  device?: string
  platform?: string
  actions: Set<string>
  since: number
  /** What Claude is told about the phone: its apps, the user's notes (from `hello`). */
  profile?: PhoneProfile
}

const clients = new Set<ServerWebSocket<Phone>>()
let seq = 0
/** What this Claude session has been told about the phone ([Phone], [Memory]). */
let told: Told = { messages: 0, at: 0 }

/** The phone that said the most recently who it is. */
function latestPhone(): ServerWebSocket<Phone> | undefined {
  let best: ServerWebSocket<Phone> | undefined
  for (const ws of clients) {
    if (ws.readyState === 1 && ws.data.profile && (!best || ws.data.since > best.data.since)) best = ws
  }
  return best
}

// Activity log (last 50 messages)
type ActivityEntry = { ts: string; direction: 'in' | 'out'; source: string; text: string; hasImage?: boolean }
const activityLog: ActivityEntry[] = []
function logActivity(entry: ActivityEntry) {
  activityLog.unshift(entry)
  if (activityLog.length > 50) activityLog.length = 50
}

function nextId() { return `vc${Date.now()}-${++seq}` }

function broadcast(m: WireOut) {
  const data = JSON.stringify(m)
  for (const ws of clients) if (ws.readyState === 1) ws.send(data)
}

// ── Permission prompts, answered on the phone ──────────────────────────────
// Claude Code sends each prompt to a channel that declares claude/channel/permission. The phone
// shows it and reads it out; the first answer wins, and no answer within CONFIRM_TIMEOUT_MS is no.
type PendingConfirm = { frame: ConfirmFrame; timer: ReturnType<typeof setTimeout> }
const confirms = new Map<string, PendingConfirm>()

function askPhone(frame: ConfirmFrame) {
  const existing = confirms.get(frame.id)
  if (existing) clearTimeout(existing.timer)
  const timer = setTimeout(() => resolveConfirm(frame.id, false, 'timeout'), frame.timeout_ms)
  confirms.set(frame.id, { frame, timer })
  broadcast(frame)
  logActivity({ ts: new Date().toISOString(), direction: 'out', source: 'confirm', text: `${frame.app}: ${frame.action}` })
  log(`? asked the phone: ${frame.app}: ${frame.action} (${clients.size} phone(s) connected)`)
}

function resolveConfirm(id: string, allow: boolean, reason: 'answered' | 'timeout') {
  const pending = confirms.get(id)
  if (!pending) return
  clearTimeout(pending.timer)
  confirms.delete(id)
  void mcp.notification({
    method: 'notifications/claude/channel/permission',
    params: { request_id: id, behavior: allow ? 'allow' : 'deny' },
  })
  broadcast({ type: 'confirm_closed', id, reason })
  log(`${allow ? '✓ allowed' : '✗ declined'}: ${pending.frame.app}: ${pending.frame.action}${reason === 'timeout' ? ' (no answer in time)' : ''}`)
}

// ── Tools that run on the phone ────────────────────────────────────────────
type ActionResult = { ok: boolean; text: string }
type PendingAction = { ws: ServerWebSocket<Phone>; resolve: (r: ActionResult) => void; timer: ReturnType<typeof setTimeout> }
const actions = new Map<string, PendingAction>()

/** The phone that last connected and can run [name]. */
function phoneFor(name: string): ServerWebSocket<Phone> | undefined {
  let best: ServerWebSocket<Phone> | undefined
  for (const ws of clients) {
    if (ws.readyState !== 1 || !ws.data.actions.has(name)) continue
    if (!best || ws.data.since > best.data.since) best = ws
  }
  return best
}

function runOnPhone(name: string, args: Record<string, unknown>): Promise<ActionResult> {
  const ws = phoneFor(name)
  if (!ws) {
    const anyPhone = [...clients].some(c => c.readyState === 1 && c.data.platform)
    return Promise.resolve({
      ok: false,
      text: anyPhone
        ? `The connected phone cannot do ${name}${name.endsWith('_message') || name === 'list_messages' ? ' (Android only, with message notifications on in its Settings)' : ''}.`
        : 'No phone is connected to run this.',
    })
  }
  const id = `a${Date.now()}-${++seq}`
  return new Promise(resolve => {
    const timer = setTimeout(() => finishAction(id, { ok: false, text: 'The phone did not answer in time.' }), actionTimeout(name))
    actions.set(id, { ws, resolve, timer })
    ws.send(JSON.stringify({ type: 'action', id, name, args: actionArgs(args) } satisfies WireOut))
    log(`→ phone action ${name}`)
  })
}

function finishAction(id: string, result: ActionResult) {
  const pending = actions.get(id)
  if (!pending) return
  clearTimeout(pending.timer)
  actions.delete(id)
  pending.resolve(result)
}

function log(msg: string) {
  process.stderr.write(`[noxivision] ${msg}\n`)
}

// ── ElevenLabs TTS ──────────────────────────────────────────────────────────
async function generateTTS(text: string): Promise<string | undefined> {
  if (!ELEVENLABS_KEY) return undefined
  try {
    const resp = await fetch(
      `https://api.elevenlabs.io/v1/text-to-speech/${ELEVENLABS_VOICE}`,
      {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'xi-api-key': ELEVENLABS_KEY,
        },
        body: JSON.stringify({
          text: text.slice(0, 2000),
          model_id: ELEVENLABS_MODEL,
          voice_settings: { stability: 0.5, similarity_boost: 0.75 },
        }),
      }
    )
    if (!resp.ok) {
      log(`TTS error: ${resp.status}`)
      return undefined
    }
    mkdirSync(OUTBOX_DIR, { recursive: true })
    const buf = Buffer.from(await resp.arrayBuffer())
    const name = `tts-${Date.now()}.mp3`
    writeFileSync(join(OUTBOX_DIR, name), buf)
    return `/files/${name}`
  } catch (e) {
    log(`TTS error: ${e}`)
    return undefined
  }
}

// ── MCP Channel Server ──────────────────────────────────────────────────────
const mcp = new Server(
  { name: 'noxivision', version: '1.0.0' },
  {
    capabilities: {
      tools: {},
      // claude/channel/permission: Claude Code relays its permission prompts here, and the
      // phone answers them (askPhone).
      experimental: { 'claude/channel': {}, 'claude/channel/permission': {} },
    },
    instructions: [
      'Noxi Vision bridges a phone app (Android or iOS) with camera, voice, and Meta glasses.',
      '',
      'Messages arrive as <channel source="noxivision" ...>.',
      'If the tag has a file_path attribute, Read that file — it is an image from the phone camera or glasses.',
      '',
      'IMPORTANT VISION INSTRUCTIONS:',
      '- When an image is attached, ALWAYS describe what you see with high specificity.',
      '- Read all visible text exactly (signs, screens, labels, brands, prices).',
      '- Use proper nouns: "silver MacBook Pro" not "a laptop", "iPhone 15 Pro" not "a phone".',
      '- Note spatial relationships: "to the left of", "behind the", "on top of".',
      '- Be conversational — the user is wearing glasses or holding a phone, speak naturally.',
      '',
      'Reply ONLY through the reply tool — your transcript output never reaches the phone.',
      'Keep replies concise (1-3 sentences) for voice responses unless asked for detail.',
      `The phone app connects via WebSocket at ws://localhost:${PORT}/ws.`,
      '',
      ASSISTANT_INSTRUCTIONS,
    ].join('\n'),
  },
)

// ── Tools: reply + reply_with_voice ─────────────────────────────────────────
mcp.setRequestHandler(ListToolsRequestSchema, async () => ({
  tools: [
    {
      name: 'reply',
      description: 'Send a text reply to the Noxi Vision phone app. If ElevenLabs is configured, TTS audio is generated automatically.',
      inputSchema: {
        type: 'object',
        properties: {
          text: { type: 'string', description: 'The reply text' },
          reply_to: { type: 'string', description: 'Message ID to reply to (optional)' },
          files: { type: 'array', items: { type: 'string' }, description: 'File paths to attach' },
        },
        required: ['text'],
      },
    },
    {
      name: 'edit_message',
      description: 'Edit a previously sent reply.',
      inputSchema: {
        type: 'object',
        properties: {
          message_id: { type: 'string' },
          text: { type: 'string' },
        },
        required: ['message_id', 'text'],
      },
    },
    ...PHONE_TOOLS,
  ],
}))

mcp.setRequestHandler(CallToolRequestSchema, async req => {
  const args = (req.params.arguments ?? {}) as Record<string, unknown>
  try {
    switch (req.params.name) {
      case 'reply': {
        const text = args.text as string
        const id = nextId()

        // Generate TTS audio in parallel
        const audioPromise = generateTTS(text)

        // Handle file attachments
        const files = (args.files as string[] | undefined) ?? []
        if (files[0]) {
          mkdirSync(OUTBOX_DIR, { recursive: true })
          const ext = extname(files[0]).toLowerCase()
          const out = `${Date.now()}-${Math.random().toString(36).slice(2, 8)}${ext}`
          copyFileSync(files[0], join(OUTBOX_DIR, out))
        }

        const audioUrl = await audioPromise
        broadcast({ type: 'reply', id, text, audio_url: audioUrl })
        logActivity({ ts: new Date().toISOString(), direction: 'out', source: 'claude', text: text.slice(0, 100) })
        log(`→ reply: ${text.slice(0, 80)}${text.length > 80 ? '...' : ''}`)

        return { content: [{ type: 'text', text: `sent ${id}${audioUrl ? ' (with audio)' : ''}` }] }
      }

      case 'edit_message': {
        broadcast({ type: 'reply', id: args.message_id as string, text: args.text as string })
        return { content: [{ type: 'text', text: 'ok' }] }
      }

      default: {
        if (PHONE_TOOL_NAMES.has(req.params.name)) {
          const result = await runOnPhone(req.params.name, args)
          logActivity({ ts: new Date().toISOString(), direction: 'out', source: 'action', text: `${req.params.name}: ${result.text.slice(0, 80)}` })
          return { content: [{ type: 'text', text: result.text }], ...(result.ok ? {} : { isError: true }) }
        }
        return { content: [{ type: 'text', text: `unknown: ${req.params.name}` }], isError: true }
      }
    }
  } catch (err) {
    return {
      content: [{ type: 'text', text: `${req.params.name}: ${err instanceof Error ? err.message : err}` }],
      isError: true,
    }
  }
})

// Claude Code's permission prompts (claude/channel/permission) come as notifications with no
// handler of their own in the SDK, so they arrive here.
mcp.fallbackNotificationHandler = async notification => {
  if (notification.method === 'notifications/claude/channel/permission_request' && isPermissionRequest(notification.params)) {
    askPhone(confirmFrame(notification.params))
  }
}

// Connect MCP over stdio
await mcp.connect(new StdioServerTransport())

// ── Deliver messages from iOS to Claude ─────────────────────────────────────
// `source` on the wire is "iphone" (the phone's camera, on any phone) or "rayban" (the glasses);
// Claude is told "phone" or "glasses", and which phone it is.
function deliver(
  id: string,
  text: string,
  source: 'iphone' | 'rayban',
  image?: { path: string; name: string },
  from?: ServerWebSocket<Phone>,
): void {
  const camera = source === 'rayban' ? 'glasses' : 'phone'
  const phone = from?.data.profile ? from : latestPhone()
  let content = text || (image ? `(image from the ${camera === 'glasses' ? 'glasses' : 'phone camera'})` : '(empty)')
  if (phone?.data.profile) {
    const context = phoneContext(phone.data.profile, told, Date.now())
    told = context.told
    if (context.text) content = `${context.text}\n\n${content}`
  }
  void mcp.notification({
    method: 'notifications/claude/channel',
    params: {
      content,
      meta: {
        chat_id: 'phone',
        message_id: id,
        user: 'phone',
        source: camera,
        ...(phone?.data.platform ? { phone: phone.data.platform } : {}),
        ts: new Date().toISOString(),
        ...(image ? { file_path: image.path } : {}),
      },
    },
  })
  log(`← ${source}: ${text.slice(0, 60)}${image ? ` [+image: ${image.name}]` : ''}`)
}

/** A message that arrived as a notification on the phone, for Claude to tell the user about. */
function deliverNotice(notice: NoticeFrame): void {
  void mcp.notification({
    method: 'notifications/claude/channel',
    params: {
      content: noticeContent(notice),
      meta: {
        chat_id: 'notifications',
        message_id: notice.id,
        user: 'phone',
        kind: 'notification',
        app: notice.app.slice(0, 40),
        ts: new Date().toISOString(),
      },
    },
  })
  logActivity({ ts: new Date().toISOString(), direction: 'in', source: 'notification', text: `${notice.app}: ${notice.sender}` })
  log(`← notification from ${notice.app}`)
}

// ── Who may come in: the token, then the paired phone ──────────────────────
type Gate = { ok: true; device?: string } | { ok: false; response: Response }

/** Requests from inside this machine (the box's own checks, `noxivision.sh ask`) need only the token. */
function fromThisMachine(server: { requestIP(req: Request): { address: string } | null }, req: Request): boolean {
  const caller = server.requestIP(req)?.address ?? ''
  return caller === '127.0.0.1' || caller === '::1' || caller === '::ffff:127.0.0.1'
}

function admit(req: Request, server: { requestIP(req: Request): { address: string } | null }, mayPair = false): Gate {
  if (!checkAuth(req)) return { ok: false, response: unauthorized() }
  if (DEVICE_KEYS !== 'required' || fromThisMachine(server, req)) return { ok: true }
  const path = new URL(req.url).pathname
  const check = devices.check(req.headers, req.method, path, mayPair)
  if (check.ok) return { ok: true, device: check.device.id }
  log(`refused ${req.method} ${path}: device ${check.reason}`)
  const error = check.reason === 'not_paired' ? 'device_not_paired' : 'device_check_failed'
  return { ok: false, response: Response.json({ error, reason: check.reason }, { status: 403 }) }
}

// ── HTTP + WebSocket Server ─────────────────────────────────────────────────
function mime(ext: string) {
  const m: Record<string, string> = {
    '.jpg': 'image/jpeg', '.jpeg': 'image/jpeg', '.png': 'image/png',
    '.gif': 'image/gif', '.webp': 'image/webp', '.mp3': 'audio/mpeg',
    '.mp4': 'video/mp4', '.pdf': 'application/pdf', '.txt': 'text/plain',
  }
  return m[ext] ?? 'application/octet-stream'
}

Bun.serve<Phone>({
  port: PORT,
  hostname: '0.0.0.0',  // allow LAN connections from phone
  async fetch(req, server) {
    const url = new URL(req.url)

    // ── WebSocket upgrade ───────────────────────────────────────────────
    if (url.pathname === '/ws') {
      const gate = admit(req, server, true)
      if (!gate.ok) return gate.response
      if (server.upgrade(req, { data: { device: gate.device, actions: new Set<string>(), since: Date.now() } })) return
      return new Response('upgrade failed', { status: 400 })
    }

    // ── Health check (no auth — just a ping) ─────────────────────────
    if (url.pathname === '/health') {
      return Response.json({
        status: 'ok',
        mode: 'channel',
        clients: clients.size,
        tts: !!ELEVENLABS_KEY,
        auth: 'required',
        device_keys: DEVICE_KEYS,
        features: ['confirm', 'actions', 'notices', 'devices'],
      })
    }

    // ── Local IP endpoint ─────────────────────────────────────────────
    if (url.pathname === '/local-ip') {
      const nets = networkInterfaces()
      const ips: string[] = []
      for (const name of Object.keys(nets)) {
        for (const net of nets[name] ?? []) {
          if (net.family === 'IPv4' && !net.internal) ips.push(net.address)
        }
      }
      return Response.json({ ips, preferred: ips[0] ?? 'unknown' })
    }

    // ── Token endpoint (localhost only — so user can grab it) ────────
    // Local means both: the connection comes from this machine (any client can write a Host
    // header, so it alone let anyone who reached the port read the token), and the request names
    // this machine (so a web page whose domain points at 127.0.0.1 cannot read it either).
    if (url.pathname === '/token') {
      const reqHost = req.headers.get('host') ?? ''
      const caller = server.requestIP(req)?.address ?? ''
      const fromHere = caller === '127.0.0.1' || caller === '::1' || caller === '::ffff:127.0.0.1'
      const isLocal = fromHere && (reqHost.startsWith('localhost') || reqHost.startsWith('127.0.0.1'))
      if (!isLocal) {
        return Response.json({ error: 'token only available from localhost' }, { status: 403 })
      }
      return Response.json({ token: CHANNEL_TOKEN })
    }

    // ── Serve files (TTS audio, attachments) ────────────────────────────
    if (url.pathname.startsWith('/files/')) {
      const f = url.pathname.slice(7)
      if (f.includes('..') || f.includes('/')) return new Response('bad', { status: 400 })
      try {
        return new Response(readFileSync(join(OUTBOX_DIR, f)), {
          headers: {
            'content-type': mime(extname(f).toLowerCase()),
            'access-control-allow-origin': '*',
          },
        })
      } catch {
        return new Response('404', { status: 404 })
      }
    }

    // ── Auth-protected endpoints ────────────────────────────────────────
    if (['/upload', '/message', '/activity', '/send-sms', '/config/tts'].includes(url.pathname)) {
      const gate = admit(req, server)
      if (!gate.ok) return gate.response
    }

    // ── Image upload from the phone ─────────────────────────────────────
    if (url.pathname === '/upload' && req.method === 'POST') {
      return (async () => {
        const form = await req.formData()
        const id = String(form.get('id') ?? nextId())
        const text = String(form.get('text') ?? '')
        const source = (String(form.get('source') ?? 'iphone')) as 'iphone' | 'rayban'
        const f = form.get('image') ?? form.get('file')

        let image: { path: string; name: string } | undefined
        if (f instanceof File && f.size > 0) {
          mkdirSync(INBOX_DIR, { recursive: true })
          const ext = extname(f.name).toLowerCase() || '.jpg'
          const path = join(INBOX_DIR, `${Date.now()}-${source}${ext}`)
          writeFileSync(path, Buffer.from(await f.arrayBuffer()))
          image = { path, name: f.name }
          log(`📷 saved ${source} image: ${path} (${(f.size / 1024).toFixed(0)}KB)`)
        }

        deliver(id, text, source, image)
        return new Response(null, { status: 204 })
      })()
    }

    // ── Text-only message via POST ──────────────────────────────────────
    if (url.pathname === '/message' && req.method === 'POST') {
      return (async () => {
        const body = await req.json() as { text?: string; source?: string; id?: string }
        const id = body.id ?? nextId()
        const source = (body.source ?? 'iphone') as 'iphone' | 'rayban'
        const text = body.text ?? ''
        deliver(id, text, source)
        logActivity({ ts: new Date().toISOString(), direction: 'in', source, text: text.slice(0, 100) })
        return Response.json({ ok: true, id, delivered_to: clients.size, clients: clients.size })
      })()
    }

    // ── Activity log ─────────────────────────────────────────────────────
    if (url.pathname === '/activity') {
      return Response.json({ activity: activityLog })
    }

    // ── Send iMessage/SMS via AppleScript ──────────────────────────────
    if (url.pathname === '/send-sms' && req.method === 'POST') {
      try {
        const body = await req.json() as { phone?: string; message?: string }
        if (!body.phone || !body.message) {
          return Response.json({ error: 'missing phone or message' }, { status: 400 })
        }
        // Support both phone numbers and email addresses (Apple ID)
        const recipient = body.phone.includes('@')
          ? body.phone.trim()  // email — use as-is
          : body.phone.replace(/[^0-9+]/g, '')  // phone — strip non-numeric
        const msg = body.message.replace(/\\/g, '\\\\').replace(/"/g, '\\"') // escape for AppleScript
        const script = `
          tell application "Messages"
            set targetService to 1st service whose service type = iMessage
            set targetBuddy to buddy "${recipient}" of targetService
            send "${msg}" to targetBuddy
          end tell
        `
        const proc = Bun.spawn(['osascript', '-e', script], { stderr: 'pipe', stdout: 'pipe' })
        const exitCode = await proc.exited
        if (exitCode === 0) {
          logActivity({ ts: new Date().toISOString(), direction: 'out', source: 'imessage', text: `→ ${recipient}: ${body.message.slice(0, 60)}` })
          return Response.json({ ok: true, method: 'imessage' })
        } else {
          const stderr = await new Response(proc.stderr).text()
          return Response.json({ ok: false, error: stderr.trim() || 'AppleScript failed' }, { status: 500 })
        }
      } catch (e) {
        return Response.json({ error: String(e) }, { status: 500 })
      }
    }

    // ── CORS preflight ──────────────────────────────────────────────────
    if (req.method === 'OPTIONS') {
      return new Response(null, {
        headers: {
          'access-control-allow-origin': '*',
          'access-control-allow-methods': 'GET, POST, OPTIONS',
          'access-control-allow-headers': 'content-type',
        },
      })
    }

    // ── Save ElevenLabs key ─────────────────────────────────────────────
    if (url.pathname === '/config/tts' && req.method === 'POST') {
      try {
        const body = await req.json() as { key?: string }
        if (!body.key) return Response.json({ error: 'missing key' }, { status: 400 })
        mkdirSync(STATE_DIR, { recursive: true })
        // Read existing .env, update or add ELEVENLABS_API_KEY
        let envContent = ''
        try { envContent = readFileSync(ENV_FILE, 'utf8') } catch {}
        if (envContent.includes('ELEVENLABS_API_KEY=')) {
          envContent = envContent.replace(/ELEVENLABS_API_KEY=.*/, `ELEVENLABS_API_KEY=${body.key}`)
        } else {
          envContent += `\nELEVENLABS_API_KEY=${body.key}`
        }
        writeFileSync(ENV_FILE, envContent.trim() + '\n')
        // Update in-memory key immediately — no restart needed
        ELEVENLABS_KEY = body.key
        process.env.ELEVENLABS_API_KEY = body.key
        log(`🎙 ElevenLabs key updated (live, no restart needed)`)
        return Response.json({ ok: true, applied: true })
      } catch (e) {
        return Response.json({ error: String(e) }, { status: 500 })
      }
    }

    // ── Root: show status page ──────────────────────────────────────────
    if (url.pathname === '/') {
      try {
        const html = readFileSync(join(import.meta.dir, 'status.html'), 'utf8')
        return new Response(html, {
          headers: { 'content-type': 'text/html; charset=utf-8' },
        })
      } catch {
        return new Response('Status page not found', { status: 500 })
      }
    }

    return new Response('404', { status: 404 })
  },

  websocket: {
    open: ws => {
      clients.add(ws)
      log(`📱 client connected (${clients.size} total)`)
      ws.send(JSON.stringify({ type: 'status', status: 'connected' }))
      // Prompts asked while no phone was there.
      for (const { frame } of confirms.values()) ws.send(JSON.stringify(frame))
    },
    close: ws => {
      clients.delete(ws)
      log(`📱 client disconnected (${clients.size} total)`)
      for (const [id, pending] of actions) {
        if (pending.ws === ws) finishAction(id, { ok: false, text: 'The phone disconnected before it answered.' })
      }
    },
    message: (ws, raw) => {
      try {
        const msg = JSON.parse(String(raw)) as {
          type?: string
          id?: string
          text?: string
          source?: string
          image?: string  // base64
          allow?: boolean
          ok?: boolean
          platform?: string
          actions?: unknown
        }

        // The assistant's frames (PROTOCOL.md §1.8). A frame with no type is a message for Claude.
        switch (msg.type) {
          case 'hello': {
            // Sent on connect, and again when the phone's apps or the user's notes change.
            ws.data.platform = String(msg.platform ?? '').slice(0, 20)
            ws.data.actions = new Set(Array.isArray(msg.actions) ? msg.actions.filter((a): a is string => typeof a === 'string') : [])
            ws.data.profile = profileOf(msg as unknown as Record<string, unknown>)
            log(`📱 ${ws.data.platform || 'phone'} can run: ${[...ws.data.actions].join(', ') || 'nothing'}; ` +
              `${ws.data.profile.apps.length} apps, ${ws.data.profile.memory.length} notes`)
            return
          }
          case 'confirm_answer':
            if (typeof msg.id === 'string') resolveConfirm(msg.id, msg.allow === true, 'answered')
            return
          case 'action_result':
            if (typeof msg.id === 'string') finishAction(msg.id, { ok: msg.ok === true, text: String(msg.text ?? '').slice(0, 4000) || (msg.ok ? 'Done.' : 'It did not work.') })
            return
          case 'notice': {
            const frame = msg as unknown as Record<string, unknown>
            if (isNotice(frame)) deliverNotice(frame)
            return
          }
          case undefined:
          case 'message':
            break
          default:
            log(`WS: ignored a '${msg.type}' frame`)
            return
        }

        const id = msg.id ?? nextId()
        const source = (msg.source ?? 'iphone') as 'iphone' | 'rayban'

        // If image is included as base64, save to disk
        let image: { path: string; name: string } | undefined
        if (msg.image) {
          mkdirSync(INBOX_DIR, { recursive: true })
          const buf = Buffer.from(msg.image, 'base64')
          const path = join(INBOX_DIR, `${Date.now()}-${source}.jpg`)
          writeFileSync(path, buf)
          image = { path, name: `${source}-frame.jpg` }
          log(`📷 saved ${source} frame via WS (${(buf.length / 1024).toFixed(0)}KB)`)
        }

        if (msg.text?.trim() || image) {
          deliver(id, msg.text?.trim() ?? '', source, image, ws)
        }
      } catch (e) {
        log(`WS parse error: ${e}`)
      }
    },
  },
})

log(`🚀 Noxi Vision channel running on http://0.0.0.0:${PORT}`)
log(`   WebSocket: ws://localhost:${PORT}/ws`)
log(`   Health:    http://localhost:${PORT}/health`)
log(`   Upload:    POST http://localhost:${PORT}/upload`)
log(`   TTS:       ${ELEVENLABS_KEY ? '✅ ElevenLabs configured' : '❌ No ElevenLabs key'}`)
log(`   Phones:    ${DEVICE_KEYS === 'required' ? `paired phones only (${devices.list().length} paired${devices.pairingOpen() ? ', pairing open' : ''})` : 'any phone with the token'}`)
log(``)
log(`   🔐 Channel Token: ${CHANNEL_TOKEN}`)
log(`   Dashboard:  http://localhost:${PORT}`)
log(`   Enter the token in the app → Settings → Channel Token`)

// Opens the dashboard in the default browser, unless NOXIVISION_NO_BROWSER is set (a server on a
// box with no screen). `open` on macOS, `xdg-open` elsewhere; a missing opener changes nothing.
if (!process.env.NOXIVISION_NO_BROWSER) {
  const opener = process.platform === 'darwin' ? 'open' : process.platform === 'win32' ? null : 'xdg-open'
  if (opener && Bun.which(opener)) {
    try {
      Bun.spawn([opener, `http://localhost:${PORT}`], { stdout: 'ignore', stderr: 'ignore' })
    } catch {
      // No browser to open: the dashboard is still at the address logged above.
    }
  }
}
