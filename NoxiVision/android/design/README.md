# android/design

How the Android app looks, and why.

| file | what it is |
|---|---|
| `DESIGN.md` | The design system: colour, type, spacing, corners, motion, the components and the rules. The source of truth for all UI work; change it first to deviate |
| `DECISIONS.md` | Each design decision, with its date, who made it and the variants it beat |
| `proposals/` | HTML mock-ups drawn with the app's own tokens (`tokens.css`, `kit.js`, `icons.js`): three session variants and the Settings index. Open them in a browser at 390 px wide |

The values live in code, not here: `core/ui/.../theme/` (`Color.kt`, `Type.kt`, `Shape.kt`,
`Motion.kt`) and `core/ui/.../component/`.

## Screenshots

The session screen, every Settings page and the splash at six moments are drawn on the JVM with
Robolectric and Roborazzi, so they can be looked at without a phone:

```sh
./gradlew :feature:session:testDebugUnitTest :feature:settings:testDebugUnitTest \
  :core:ui:testDebugUnitTest -Pscreenshots --tests '*ScreenshotTest*'
```

The pictures land in `build/outputs/roborazzi/` under `feature/session`, `feature/settings` and
`core/ui`, at 411 × 891 dp (xxhdpi). The tests are `SessionScreenshotTest`, `SettingsScreenshotTest`
and `SplashScreenshotTest`; a painted desk stands in for the camera.

Without `-Pscreenshots` they are left out of the test run: the first run downloads an Android image,
and the pictures are for looking at, not for comparing. They are not checked in.
