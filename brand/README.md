# Brand

The Noxi Vision logo and the scripts that turn it into the apps' icons.

| File | What it is |
| --- | --- |
| `noxivision-logo.png` | The logo (1535 × 1024, transparent) |
| `noxivision.py` | Makes the Android logo, launcher icon and themed icon from it: `python3 -I -B noxivision.py <android root>` |
| `noxi-*.svg`, `favicon.svg` | The noxi mark, wordmark and icon as vectors |
| `trace.py` | Traces a logo PNG into those SVGs and the notification icon |
| `readme_images.py` | Makes the README's banner, framed screens and demo GIF in `docs/images/readme/` from the app's screenshot tests: `python3 brand/readme_images.py` (Pillow and ffmpeg; run the tests with `-Pscreenshots` first) |
| `splash-design.html` | The design of the launch splash (open it in a browser) |

The iOS app uses the same logo, mark and colors (`ios/NoxiVision/Assets.xcassets`).
