# MeTube

An unofficial phone YouTube client, a fork of [NewTube](https://github.com/aleixrodriala/newtube)
(built on [SmartTube](https://github.com/yuliskov/SmartTube) by [@yuliskov](https://github.com/yuliskov)).

The fork's package id is `io.github.aleixrodriala.arc` — it is brand-neutral on purpose, so the app
can be renamed without touching the package. It keeps NewTube's engine, its sign-in, and its
SponsorBlock / DeArrow / Return YouTube Dislike integrations, and defaults to YouTube's servers.

## What this fork adds

On top of upstream NewTube, this fork ships:

- **Guest mode** — browse, watch, keep history, Watch later, local follows and local playlists
  with no YouTube account at all. Guest data stays on the phone and is independent of any
  signed-in account, so signing in later never touches it and signing out brings it back.
- **Unlimited playback queue** — a per-profile queue that is not capped and survives a restart.
- **Offline downloads** — save videos *and* their subtitles for offline playback; saved items
  play in the same player and show up in the gallery.
- **Enhanced channel page** — banner, avatar, name/subscriber count and a Follow/Subscribe
  control with a notification bell.
- **Reorganized captions** — auto-translated subtitle tracks are grouped in the caption sheet.
- **Auto-remove watched** — an opt-in switch that takes a video off Watch later once it's
  finished.
- **Privacy hardening** — a set of switches that block telemetry, strip tracking parameters from
  shared links, gate watch-history reporting, and let you auto-remove watched videos. Everything
  is opt-in/opt-out and the app still works against YouTube's normal servers.
- **Quick wins** — quick-access sleep timer, an audio default fallback, a fix for high-bitrate
  video, a hidden cast control, and a default link handler.

The launcher icon and app name are rebranded (MeTube), with an optional "camouflage" mode that
shows a YouTube-looking launcher instead.

## Getting the app

- **APKs** are built by [GitHub Actions](.github/workflows/release.yml) from a `v*` tag and attached
  to a draft release at [bunrat7/metube/releases](https://github.com/bunrat7/metube/releases). Each
  build is signed with the fork's release key and carries a build attestation you can check with
  `gh attestation verify NewTube_<version>_arm64-v8a.apk -R bunrat7/metube`.
- **Requires Android 7.0+.** It has its own package id, so it installs next to the YouTube or
  SmartTube app.
- **Updates:** install a newer APK over the old one, or use
  [Obtainium](https://obtainium.imranr.dev) and paste `https://github.com/bunrat7/metube`.

### Your own build

```sh
ANDROID_HOME=<sdk> ./gradlew :smarttubetv:assembleStmobileRelease   # distribution
ANDROID_HOME=<sdk> ./gradlew :smarttubetv:assembleStmobileDebug     # on-device checks
# -> smarttubetv/build/outputs/apk/stmobile/<type>/NewTube_<ver>_<abi>.apk
```

See [docs/BUILDING.md](docs/BUILDING.md) for the full build notes.

## Privacy

MeTube has no analytics, no crash reporting and no ad SDKs, and it sends nothing to the
developer. It talks to YouTube (which sees what you watch, as anywhere), to the optional
community services (SponsorBlock, DeArrow, Return YouTube Dislike) that you can switch off, and to
GitHub for updates. The fork adds explicit controls for telemetry, link sanitizing and
watch-history reporting. Details are in [PRIVACY.md](PRIVACY.md).

## Credits & license

| Project | By | Used for |
|:--|:--|:--|
| [SmartTube](https://github.com/yuliskov/SmartTube) | [@yuliskov](https://github.com/yuliskov) and contributors | The engine, accounts and integrations |
| [NewTube](https://github.com/aleixrodriala/newtube) | upstream maintainers | The phone interface and player this fork starts from |
| [SponsorBlock](https://sponsor.ajay.app) · [DeArrow](https://dearrow.ajay.app) | Ajay Ramachandran and contributors | Segment and title data (CC BY-NC-SA 4.0) |
| [Return YouTube Dislike](https://returnyoutubedislike.com) | RYD contributors | Dislike counts |
| [androidx Media3](https://developer.android.com/media/media3) | Google (Apache-2.0) | Playback |

Full notices are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
SmartTube's original README is kept at [docs/UPSTREAM_README_SmartTube.md](docs/UPSTREAM_README_SmartTube.md).

[MIT](LICENSE), the same as SmartTube and NewTube.

---

*MeTube is an independent, unofficial project. It is not affiliated with, funded, authorized or
endorsed by Google LLC, YouTube, or the SmartTube / NewTube maintainers, and it hosts no content.
Save only what the law and the platform's terms allow you to. YouTube, Android and Google are
trademarks of Google LLC.*
