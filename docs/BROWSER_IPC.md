# MackDex Browser <-> MackDex helper: screen-frame contract (v1)

The standalone **MackDex Browser** (`io.github.mackdex.browser`) can ask MackDex's MDX helper for screen frames, so a meeting
can share the screen. Android's own screen capture is not available to a WebView, so MackDex's helper runs `screenrecord` and
hands the browser a pipe.

## Who may call

Nobody but the MackDex Browser. Three gates, all required:

1. **Platform:** `FrameService` is `exported="true"` but demands the permission
   `io.github.mackdex.permission.SCREEN_FRAMES`, declared with `protectionLevel="signature"`. Only an app signed with
   MackDex's certificate can hold it, so any other app fails to bind with a `SecurityException`.
2. **Caller:** on every message (`MSG_OPEN`, `MSG_CLOSE`), using the message's `sendingUid`, the service checks that the sending uid belongs to the package
   `io.github.mackdex.browser` and that the package's signing certificate equals MackDex's
   (`PackageManager.checkSignatures(...) == SIGNATURE_MATCH`). A look-alike package with another key is refused.
3. **User:** Settings > Work Mode > "Let MackDex Browser share the screen" must be on (off by default). The browser must
   still ask the user in its own UI each time before it sends `MSG_OPEN`.

**The browser must be signed with the same keystore as MackDex** (same release key), otherwise gates 1 and 2 fail. The browser
declares `<uses-permission android:name="io.github.mackdex.permission.SCREEN_FRAMES"/>` and, on Android 11+,
`<queries><package android:name="io.github.mackdex"/></queries>`.

## Transport

A bound service speaking `android.os.Messenger` (no AIDL).

| Item | Value |
|---|---|
| Service component | `io.github.mackdex/.workmode.FrameService` |
| Bind action | `io.github.mackdex.action.SCREEN_FRAMES` (explicit component, no implicit intents) |
| Permission | `io.github.mackdex.permission.SCREEN_FRAMES` (signature) |

```kotlin
val intent = Intent("io.github.mackdex.action.SCREEN_FRAMES")
    .setComponent(ComponentName("io.github.mackdex", "io.github.mackdex.workmode.FrameService"))
bindService(intent, conn, Context.BIND_AUTO_CREATE)   // false / SecurityException => MackDex missing or not ours
```

### Messages (`Message.what`)

| What | Direction | Fields |
|---|---|---|
| `MSG_OPEN = 1` | browser -> MackDex | `replyTo` = browser's Messenger (required); `data`: `width` (320..1920, default 1280), `height` (200..1200, default 800), `bitrate` (500000..8000000, default 3000000) |
| `MSG_OPENED = 2` | MackDex -> browser | `data`: `pfd` (`ParcelFileDescriptor`, read end), `width`, `height` |
| `MSG_DENIED = 3` | MackDex -> browser | `arg1`: `1` caller not trusted, `2` switch off in MackDex settings, `3` helper unavailable, `4` a stream is already open, `5` bad request |
| `MSG_CLOSE = 4` | browser -> MackDex | none; ends the stream |
| `MSG_ENDED = 5` | MackDex -> browser | `arg1`: `1` closed, `2` capture failed |

### Stream format

Raw **H.264, Annex-B** byte stream (start codes), as produced by `screenrecord --output-format=h264`. Read it from the pfd and
feed a `MediaCodec` decoder (or remux) in the browser. `screenrecord` has a time limit, so the helper restarts it (about every
170 s); expect a new SPS/PPS and IDR then. One stream at a time. The browser must close the pfd and send `MSG_CLOSE` when
sharing stops; a dead browser process also ends the stream at once (MackDex links to the death of the browser's reply Messenger and stops `screenrecord` immediately).

## Paste-ready summary for the browser project

- Package `io.github.mackdex.browser`, same signing key as MackDex (checked by certificate, not just name).
- Declare `uses-permission io.github.mackdex.permission.SCREEN_FRAMES` and `queries` for `io.github.mackdex`.
- Bind explicit component `io.github.mackdex/.workmode.FrameService`, action `io.github.mackdex.action.SCREEN_FRAMES`.
- Send `MSG_OPEN(1)` with `replyTo`; handle `MSG_OPENED(2)` (pfd, H.264 Annex-B), `MSG_DENIED(3)`, `MSG_ENDED(5)`; send `MSG_CLOSE(4)` to stop.
- Ask the user in the browser before every `MSG_OPEN`; show "sharing" UI while the stream is open.
- MackDex opens meeting links in the browser with an explicit `ACTION_VIEW` intent (`setPackage("io.github.mackdex.browser")`).
- Meeting links and "open Work Mode" arrive as `ACTION_VIEW` with an https URL (or `ACTION_MAIN` with no data for the home page).
  MackDex only sends them when the browser's certificate matches its own.

## Verification status

Tested on the Redmi Pad Pro 5G: a shell caller is refused ("Requires permission"), and the signature permission cannot be
granted to a package signed with another key. The real MackDex Browser binds, and with the switch off receives `MSG_DENIED` arg1=2 (log: `bound`, `open requested by uid`, `denied: 2`). Not yet tested: the stream itself and client-death cleanup.

## Note on onBind

`onBind` cannot identify the caller (inside it `Binder.getCallingUid()` is the system server), so it always returns the binder; the signature permission is what keeps other apps from binding.

## Not covered

No audio, no touch injection, no frames without the user's switch. Nothing is stored. The service holds no data between streams.
