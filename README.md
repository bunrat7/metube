## MeTube
An unofficial phone YouTube client or alternative frontend if you will, and a fork of [NewTube](https://github.com/aleixrodriala/newtube)
(built on [SmartTube](https://github.com/yuliskov/SmartTube) by [@yuliskov](https://github.com/yuliskov)).

It has NewTube as a base but adds additional features for useability and privacy / security. 

> [!NOTE]
> This entire repository, like the repo it was forked from is in it's entirety vibe-coded by AI. I believe that AI usage should always be disclosed. 
>
> This fork was built using Deepseek-V4.1-Flash-1017 and Deepseek-V4.1-Flash-1214 in T3 Code on OpenCode's free plan.
> I root for democratization of AI, and FOSS. 

## What this fork adds

On top of upstream NewTube, this fork ships:

- **Guest mode** — browse, watch, keep history, Watch later, local follows and local playlists
  with no YouTube account at all. Guest data stays on the phone and is seperated from sign-in mode data so signing in later never touches it and signing out brings it back.
- **Better offline downloads** — progressive downloads that can be played while they download, whole-playlist downloads in order, a choice of audio and subtitle languages before quality, and automatic Like / Dislike counts, top comments and YouTube channel icons, all toggleable and configurable in the settings. Offline likes, dislikes and comments sync back when you reconnect. Videos still show up in your gallery, just like for NewTube.
- **Unlimited playback queue** — a simple queue for videos that survives app restarts.
- **Improved channel page** — real banner, avatar, name/subscriber count and a Follow/Subscribe
  control with the notification bell show up, toggleable in settings. 
- **Feed controls** — hide, dim or keep watched videos on Home and Subscriptions, and manage blocked channels and keywords from Settings.
- **Clearer settings** — grouped, clearly labelled sections with search for every option.
- **Auto-remove watched videos** — option to automatically remove videos from the 'Watch Later' after being watched. 
- **Player upgrades** — a combined Save menu, subtitle priority with an audio-language picker, a sleep timer that can close the app and lock the phone, reorderable or hideable player icons, Picture-in-Picture over Settings, and 1080p held on Wi-Fi when buffered.
- **Quality of life kmpeovements** — quick-access sleep timer, an audio default fallback, a fix to get high-bitrate. 
  video, a hidden cast control, and a default link handler.
- **Privacy hardening** — a set of switches that block telemetry, strip tracking extensions from
  shared links and end watch-history reporting, plus an optional privacy-friendly YouTube proxy for public channel data. All this without breaking the app or YouTube access.

The launcher icon and app name are rebranded (MeTube), with an optional Inconspicuous mode that
shows a YouTube-looking launcher instead.

## Getting the app

- **APKs** are built by [GitHub Actions](.github/workflows/release.yml) from a `v*` tag and published
  at [/releases](https://github.com/bunrat7/metube/releases). Each build is signed with
  the fork's release key and carries a build attestation you can check with
  `gh attestation verify MeTube_<version>_arm64-v8a.apk -R bunrat7/metube`.
- **Requires Android 7.0+.** It has its own package id, so it installs next to the YouTube. 
- **Updates:** install a newer APK over the old one, or use
  [Obtainium](https://obtainium.imranr.dev) and paste `https://github.com/bunrat7/metube`.

### Your own build

```sh
ANDROID_HOME=<sdk> ./gradlew :smarttubetv:assembleStmobileRelease   # distribution
ANDROID_HOME=<sdk> ./gradlew :smarttubetv:assembleStmobileDebug     # on-device checks
# -> smarttubetv/build/outputs/renamed_apks/stmobile<type>/MeTube_<ver>_<abi>.apk
```

See [docs/BUILDING.md](docs/BUILDING.md) for the full build notes.

## Privacy

MeTube has no analytics, no crash reporting and no ad SDKs, and it sends nothing to any devs. It talks to YouTube (which sees what you watch, as anywhere), to the optional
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

*MeTube was not created in affiliation with Google, YouTube, SmartTube and NewTube. It's literally it's own seperate thing built to be better. Nothing is hosted here, everything is down to your own hardware. Plz dont sue if you somehow can.*
