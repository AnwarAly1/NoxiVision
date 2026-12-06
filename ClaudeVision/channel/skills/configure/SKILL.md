---
name: noxivision-configure
description: Configure Noxi Vision channel settings — ElevenLabs API key, voice, and port
---

# Configure Noxi Vision Channel

The Noxi Vision channel stores its settings in `~/.claude/channels/noxivision/.env`.
An install from before the rename keeps using `~/.claude/channels/visionclaude/` as long as no
`noxivision` folder exists; edit the `.env` in whichever of the two is there.

## Setup Steps

1. **Create the env file** if it doesn't exist:
   ```
   mkdir -p ~/.claude/channels/noxivision
   touch ~/.claude/channels/noxivision/.env
   ```

2. **Set the ElevenLabs API key** for voice responses:
   ```
   ELEVENLABS_API_KEY=your_key_here
   ```

3. **Set the voice** (optional, defaults to Charlotte):
   Available voices:
   - `XB0fDUnXU5powFXDhCwa` — Charlotte (default, warm female)
   - `21m00Tcm4TlvDq8ikWAM` — Rachel (calm female)
   - `29vD33N1CtxCmqQRPOHJ` — Drew (male)
   - `2EiwWnXFnvU5JabPnv8n` — Clyde (deep male)
   - `EXAVITQu4vr4xnSDxMaL` — Sarah (soft female)
   - `MF3mGyEYCl7XYWbV9V6O` — Elli (young female)
   - `TxGEqnHWrfWFTfGW9XjX` — Josh (male)
   - `VR6AewLTigWG4xSOukaG` — Arnold (deep male)
   - `pNInz6obpgDQGcFmaJgB` — Adam (male)
   - `yoZ06aMxZJJ28mfd3POQ` — Sam (male)
   ```
   ELEVENLABS_VOICE_ID=XB0fDUnXU5powFXDhCwa
   ```

4. **Set the port** (optional, defaults to 18790):
   ```
   NOXIVISION_PORT=18790
   ```

5. **Restart the channel** — Claude Code will re-spawn it automatically.

## Connecting the Phone App

1. Make sure your phone is on the same Wi-Fi network as your computer
2. Open Noxi Vision on your phone (Android), or the VisionClaude iOS app
3. Go to Settings and enter your computer's local IP, the port (`18790`) and the channel token
   from the status page (`http://localhost:18790`)
4. The app connects via WebSocket — you'll see "Connected" in the status bar
