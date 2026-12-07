# Meta glasses

With Meta glasses (Ray-Ban Meta, Oakley Meta), Claude sees through the glasses' camera, hears you
through their microphones and answers in their speakers, while the phone stays in your pocket.
Noxi Vision uses Meta's [Wearables Device Access Toolkit](https://wearables.developer.meta.com/docs/develop/dat/)
(DAT) 1.1 on both Android and iOS.

By using the Device Access Toolkit, you agree to the
[Meta Wearables Developer Terms](https://wearables.developer.meta.com/terms) and
[Acceptable Use Policy](https://wearables.developer.meta.com/acceptable-use-policy).

## 1. Pair the glasses with Meta AI

1. Install the **Meta AI** app ([App Store](https://apps.apple.com/us/app/meta-ai-assistant-glasses/id1558240027),
   [Play Store](https://play.google.com/store/apps/details?id=com.facebook.stella)) and pair your
   glasses in it.
2. Update the Meta AI app and the glasses' software. The versions the toolkit needs are on
   Meta's [version dependencies](https://wearables.developer.meta.com/docs/develop/dat/version-dependencies) page.

## 2. Turn on Developer Mode in Meta AI

Noxi Vision isn't published in Meta's app catalog, so it connects to your glasses in Developer
Mode:

1. In the Meta AI app, open **Settings → App Info**, and tap the **App version** number five times.
2. Turn on **Developer Mode**, then tap **Enable**.

> **From December 9, 2026**, Meta requires your Wearables Developer Center account to be verified
> (business or identity verification) and a designated test account before Developer Mode can be
> used. See Meta's [developer account verification](https://wearables.developer.meta.com/docs/develop/verification/)
> page. Without it, a verified organization can register the app and invite you through a release
> channel instead (next section).

In Developer Mode only one third-party app can be registered at a time: registering Noxi Vision
unregisters any other.

## 3. Connect the glasses in Noxi Vision

1. Open **Settings → Glasses** and tap **Connect glasses via Meta AI**.
2. Meta AI opens and asks you to allow Noxi Vision. Approve.
3. Back in Noxi Vision, the Glasses page shows **Registered** and your glasses.
4. On the session screen, switch the source to **Glasses** (or Settings → Camera → Source).

The first time the glasses stream, Meta AI asks you to allow their camera for Noxi Vision.

Keep the glasses on, with the hinges open, while streaming. They stop streaming when they get too
hot or their battery is low; the status capsule says so.

## Using a registered Meta app instead of Developer Mode

If you (or your organization) register the app in the
[Wearables Developer Center](https://wearables.developer.meta.com/), testers in its release
channel don't need Developer Mode. Put the project's ids in the app's build:

- **Android:** `android/local.properties`

  ```properties
  mwdat_application_id=<app id>
  mwdat_client_token=<client token>
  ```

- **iOS:** `ios/Config/Local.xcconfig`

  ```
  META_APP_ID = <app id>
  CLIENT_TOKEN = <client token>
  DEVELOPMENT_TEAM = <your Apple team id>
  ```

Both files are git-ignored. In the Developer Center, the Android package name and the iOS bundle id
must match the app's (`com.noxideus.noxivision` unless you changed it).

## Hey Meta, start Noxi Vision

Say **"Hey Meta, start Noxi Vision"** to the glasses and Meta AI calls the app: a chime, and it
listens for your question through the glasses. Nothing on the phone listens until then. This is
Meta's voice invocations feature, on Android and iPhone. Meta offers it only to apps in
development and beta release channels, so it needs a project in the
[Wearables Developer Center](https://wearables.developer.meta.com/devcenter/). Set it up once:

1. Create a project for the app, or open yours.
2. Add the Android app configuration with the package name `com.noxideus.noxivision`, and for an
   iPhone the iOS one with the app's bundle id (the same unless you changed it).
3. Set the app name to **Noxi Vision**. It is the word Meta AI listens for after "start". Meta
   advises a clear name without "AI" in it.
4. Under **Experimental capabilities**, select **Voice Invocation** (and the camera), and save.
5. Create a new version: a saved capability doesn't change a version that already exists. Assign
   it to a testing release channel (**Distribute → Release channels → Beta → Version**), and
   invite your Meta account on its **Users** tab.
6. Put the project's ids in `android/local.properties` or `ios/Config/Local.xcconfig` (above),
   rebuild, and connect the glasses again in Settings → Glasses.

Then, with the glasses connected, Settings → Voice → **"Hey Meta, start Noxi Vision"** is on by
default. The app's log (`adb logcat -s NoxiVision`) shows `Hey Meta line: STARTED` once Meta AI
can call it; on an iPhone, Xcode's console shows `Hey Meta line: started`. Meta's guide covers
projects only; it doesn't say whether Developer Mode alone is enough.

## Troubleshooting

| What you see | What to do |
| --- | --- |
| "Meta AI isn't installed" | Install Meta AI, pair the glasses there, then connect again |
| "Meta AI didn't allow Noxi Vision" | Turn on Developer Mode in Meta AI (step 2), then connect again |
| Registered, but the stream doesn't start | Put the glasses on, open the hinges, check they are connected in Meta AI |
| "Glasses camera access denied" | Allow the camera for Noxi Vision in Meta AI |
| "Hey Meta, start Noxi Vision" finds nothing | Check the release channel uses the version with Voice Invocation, and the app name is "Noxi Vision" (above) |
| "Noxi Vision on the glasses needs an update" | Not the glasses' software: in Meta AI, open the glasses' **App connections** and update Noxi Vision. **Update in Meta AI** on Noxi Vision's screen opens it |
| "The glasses' software needs an update" | Update the glasses in Meta AI (**Update in Meta AI** opens it) |
| "This version of Noxi Vision is too old for the glasses" | Install a newer Noxi Vision |
| "Nearby devices access is off" (Android) | Allow Nearby devices for Noxi Vision in Android Settings |

## Developing without glasses

Android debug builds have **Simulated glasses** in Settings → Glasses: Meta's MockDeviceKit stands
in for real glasses and streams a test pattern.
