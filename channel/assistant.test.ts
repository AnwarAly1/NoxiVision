import { describe, expect, test } from 'bun:test'
import {
  CONFIRM_TIMEOUT_MS,
  actionArgs,
  actionTimeout,
  confirmFrame,
  describeTool,
  fieldsFromPreview,
  isNotice,
  isPermissionRequest,
  noticeContent,
  phoneContext,
  profileOf,
  RETELL_MESSAGES,
  RETELL_MS,
  PHONE_TOOLS,
  PHONE_TOOL_NAMES,
  words,
} from './assistant.ts'

describe('describeTool', () => {
  test('a claude.ai connector', () => {
    expect(describeTool('mcp__claude_ai_Gmail__send_message')).toEqual({ app: 'Gmail', action: 'Send message' })
    expect(describeTool('mcp__claude_ai_Google_Calendar__create_event')).toEqual({ app: 'Google Calendar', action: 'Create event' })
  })

  test('a local MCP server and a built-in tool', () => {
    expect(describeTool('mcp__noxivision__send_text')).toEqual({ app: 'Noxi Vision', action: 'Send text' })
    expect(describeTool('mcp__files__readFile')).toEqual({ app: 'files', action: 'Read file' })
    expect(describeTool('Read')).toEqual({ app: 'Claude Code', action: 'Read' })
  })

  test('words', () => {
    expect(words('sendMessage')).toBe('Send message')
    expect(words('list-events')).toBe('List events')
    expect(words('')).toBe('')
  })
})

describe('fieldsFromPreview', () => {
  test('JSON input becomes named lines', () => {
    const fields = fieldsFromPreview(JSON.stringify({ to: ['sara@example.com', 'ali@example.com'], subject: 'Dinner', body: 'At 8?', cc: null }))
    expect(fields).toEqual([
      { name: 'To', value: 'sara@example.com, ali@example.com' },
      { name: 'Subject', value: 'Dinner' },
      { name: 'Body', value: 'At 8?' },
    ])
  })

  test('a preview cut short is one line', () => {
    expect(fieldsFromPreview('{"to":"sara@example.com","body":"a long')).toEqual([{ name: 'Details', value: '{"to":"sara@example.com","body":"a long' }])
  })

  test('long values are clipped, empty input gives nothing', () => {
    const [field] = fieldsFromPreview(JSON.stringify({ body: 'x'.repeat(2000) }))
    expect(field.value.length).toBe(600)
    expect(field.value.endsWith('…')).toBe(true)
    expect(fieldsFromPreview(undefined)).toEqual([])
    expect(fieldsFromPreview('   ')).toEqual([])
  })
})

describe('confirmFrame', () => {
  test('from a permission request', () => {
    const request = {
      request_id: 'r1',
      tool_name: 'mcp__claude_ai_Gmail__send_message',
      description: 'Send an email',
      input_preview: '{"to":"sara@example.com"}',
    }
    expect(isPermissionRequest(request)).toBe(true)
    expect(confirmFrame(request)).toEqual({
      type: 'confirm',
      id: 'r1',
      tool: 'mcp__claude_ai_Gmail__send_message',
      app: 'Gmail',
      action: 'Send message',
      description: 'Send an email',
      fields: [{ name: 'To', value: 'sara@example.com' }],
      timeout_ms: CONFIRM_TIMEOUT_MS,
    })
  })

  test('requests without an id or a tool are not permission requests', () => {
    expect(isPermissionRequest({ tool_name: 'x' })).toBe(false)
    expect(isPermissionRequest({ request_id: '', tool_name: 'x' })).toBe(false)
    expect(isPermissionRequest(null)).toBe(false)
  })
})

describe('phone actions', () => {
  test('arguments go to the phone as strings', () => {
    expect(actionArgs({ text: 'Tea', in_minutes: 20, at: undefined, ok: true })).toEqual({ text: 'Tea', in_minutes: '20', ok: 'true' })
  })

  test('actions the user confirms wait longer', () => {
    expect(actionTimeout('call')).toBeGreaterThan(CONFIRM_TIMEOUT_MS)
    expect(actionTimeout('screen_action')).toBeGreaterThan(CONFIRM_TIMEOUT_MS)
    expect(actionTimeout('screen_control')).toBeGreaterThan(CONFIRM_TIMEOUT_MS)
    expect(actionTimeout('find_contact')).toBeLessThan(CONFIRM_TIMEOUT_MS)
  })

  test('photos and videos wait for the glasses to start', () => {
    expect(actionTimeout('take_photo')).toBeGreaterThan(actionTimeout('open_app'))
    expect(actionTimeout('record_video')).toBe(actionTimeout('take_photo'))
  })

  test('every phone tool has a schema, and names its required arguments', () => {
    for (const tool of PHONE_TOOLS) {
      expect(tool.inputSchema.type).toBe('object')
      const required = (tool.inputSchema as { required?: readonly string[] }).required ?? []
      for (const key of required) expect(Object.keys(tool.inputSchema.properties)).toContain(key)
    }
    expect(PHONE_TOOLS.map(t => t.name)).toEqual(expect.arrayContaining(['open_app', 'play_music', 'take_photo', 'record_video', 'read_screen', 'screen_action', 'screen_control']))
  })
})

describe('notices', () => {
  test('what Claude reads', () => {
    const notice = { type: 'notice' as const, id: 'n1', app: 'Instagram', sender: 'Ali', text: 'are you coming?', conversation: 'Friends' }
    expect(isNotice(notice)).toBe(true)
    const told = noticeContent(notice)
    expect(told.startsWith('[Notification] Instagram, from Ali in "Friends": "are you coming?" (message_id n1).')).toBe(true)
    expect(noticeContent({ ...notice, conversation: 'Ali' }).startsWith('[Notification] Instagram, from Ali: "are you coming?" (message_id n1).')).toBe(true)
  })

  test('Claude is told to say who and what kind, not the words', () => {
    const told = noticeContent({ type: 'notice', id: 'n2', app: 'LinkedIn', sender: 'Sara', text: 'Sara reacted to your post' })
    expect(told).toContain('only the app, who, and what kind of thing it is')
    expect(told).toContain('not what it says')
  })

  test('incomplete notices are refused', () => {
    expect(isNotice({ type: 'notice', id: 'n1', app: 'X', sender: 'Y' })).toBe(false)
  })
})

describe('the phone, told to Claude', () => {
  const hello = {
    type: 'hello',
    platform: 'android',
    device: 'Google Pixel 9, Android 17',
    apps: [
      { name: 'WA Business', aka: ['WhatsApp Business'] },
      { name: 'YT Music ReVanced', aka: ['YouTube Music'], music: true },
      { name: '' },
      'junk',
    ],
    memory: ['Play music in YT Music ReVanced', 42],
  }

  test('the profile keeps names, other names and music apps, and drops the rest', () => {
    const profile = profileOf(hello)
    expect(profile.device).toBe('Google Pixel 9, Android 17')
    expect(profile.apps).toEqual([
      { name: 'WA Business', aka: ['WhatsApp Business'] },
      { name: 'YT Music ReVanced', aka: ['YouTube Music'], music: true },
    ])
    expect(profile.memory).toEqual(['Play music in YT Music ReVanced'])
  })

  test('[Phone] and [Memory] go once, then again only when they change or are due', () => {
    const profile = profileOf(hello)
    const first = phoneContext(profile, { messages: 0, at: 0 }, 1_000)
    expect(first.text).toContain("[Phone] The user's phone: Android, Google Pixel 9, Android 17.")
    expect(first.text).toContain('WA Business (WhatsApp Business); YT Music ReVanced (YouTube Music) [music]')
    expect(first.text).toContain('[Memory] What the user asked you to remember')
    expect(first.text).toContain('- Play music in YT Music ReVanced')

    const second = phoneContext(profile, first.told, 2_000)
    expect(second.text).toBe('')

    const changed = phoneContext({ ...profile, memory: [] }, second.told, 3_000)
    expect(changed.text.startsWith('[Memory] Nothing yet.')).toBe(true)
    expect(changed.text).not.toContain('[Phone]')

    const many = phoneContext(profile, { ...first.told, messages: RETELL_MESSAGES }, 4_000)
    expect(many.text).toContain('[Phone]')
    expect(many.text).toContain('[Memory]')
    const late = phoneContext(profile, { ...first.told, at: 1_000 }, 1_000 + RETELL_MS)
    expect(late.text).toContain('[Phone]')
  })

  test('remember and forget are phone tools; play_music may wait for the app to play', () => {
    expect(PHONE_TOOL_NAMES.has('remember')).toBe(true)
    expect(PHONE_TOOL_NAMES.has('forget')).toBe(true)
    expect(actionTimeout('play_music')).toBeGreaterThan(actionTimeout('open_app'))
  })
})
