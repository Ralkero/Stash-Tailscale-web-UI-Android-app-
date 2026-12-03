# Stash for Android

A native Android companion app for a private [Stash](https://github.com/stashapp/stash) library reached over Tailscale.

From version 2.0 this is a self-contained app, not a WebView wrapper. Its screens are written in Kotlin with Jetpack Compose and filled directly from Stash's own GraphQL API. Video and audio play in Android's media player (Media3 / ExoPlayer) from Stash's existing stream endpoints. There is no extra server: the only things involved are the Tailscale app on the phone and the Stash you already run.

The last wrapper release is [v1.8.0](https://github.com/Ralkero/Stash-Tailscale-web-UI-Android-app-/releases/tag/v1.8.0). The native app has its own app ID (`com.localstash.app`), so it installs next to the wrapper rather than replacing it.

## What it does

- **Library menu.** Swipe in from the screen edge, or tap the menu button in the bottom dock, to see every category with its item count, in the same order as the Stash menu: Scenes, Audio (when the server supports it), Images, Authors, Markers, Galleries, Performers, Franchises and Characters. Settings chooses whether the menu opens from the left or right edge.
- **A page per category.** Each category opens its own page with its own grid, sorting, search and filters. Performers, franchises, characters and authors open a detail page with tabs for their scenes, galleries, images and so on.
- **Category names.** The app uses the names from the library's Stash Vocabulary Labels plugin: Stash's Groups are shown as Authors, Studios as Franchises and Tags as Characters. Only the labels differ; the app still reads Stash's own groups, studios and tags. They are set in `Kind` in `Data.kt`.
- **Home.** Continue watching, recently added scenes, and filters you have pinned with "Save to Home".
- **Thumbnail size.** On scene lists, pinch to change thumbnail size, from one large thumbnail per row down to several small ones. Pinch once more past the smallest size for a detail list (name, length, resolution, size, plus date on wide screens), like a file manager's details view; tap a column heading to sort by it. Spread your fingers to go back. The size is remembered.
- **Editing.** On a scene's page, tap the title, franchise, date, details, performers, authors, characters or galleries to change them. Linked items open from their editor. Changes are saved to Stash straight away.
- **Filters.** Sort order, resolution, rating, tags, performers, studios, unwatched, in progress, has markers, and favourites, depending on the category.
- **Search.** One search across scenes, audio, authors, galleries, performers, franchises and characters.
- **Player.** Quality (Source, plus Stash transcodes below the file's own resolution), speed, and sizing (Fit, Fill / crop, Zoom 110%, Zoom 125%, Stretch). These choices carry over to the next video while the app is open. Fullscreen is immersive and rotates for landscape videos. Markers are listed under the player and jump to their time. If the phone cannot decode the original file, the app switches to a Stash transcode automatically.
- **Watch progress.** Resume position and play count are saved to Stash, as the web player does. This can be turned off in Settings.
- **Ratings.** Rate a scene from its page.
- **Images.** Full-screen viewer with swipe between images, pinch and double-tap zoom.
- **Audio.** A mini-player above the dock keeps playing while you browse (on servers with native audio support).

Not in the app: editing anything other than scene metadata, scanning and other tasks, plugins, and Stash's settings. Settings has an "Open Stash web UI in browser" entry for those.

## Edge swipe and Android's back gesture

With gesture navigation, Android reserves both screen edges for Back and lets an app claim at most 200dp of each edge. The app claims a strip in the middle of the chosen edge for the menu swipe; a swipe that starts just inside the edge also works anywhere on the page. With 3-button navigation the whole edge works. The menu button in the dock always works.

## Security model

- Tailscale remains external and must be connected on the phone. Nothing is exposed publicly and no port forwarding is used.
- **Plain HTTP is only allowed to Tailscale addresses**: `100.64.0.0/10`, Tailscale's IPv6 prefix, and MagicDNS names under `ts.net`. Any other address must use HTTPS. Android's network security config cannot express an address range, so this rule is enforced in code: every request (API, images, video) goes through one HTTP client that rejects anything else. See `HostPolicy` in `Data.kt`.
- **Login.** If your Stash requires a login, the app posts your username and password to Stash's normal login form once. The password is never stored. The session cookie Stash returns is stored encrypted with a key held in the Android Keystore. "Log out" deletes it. If your Stash has no login, nothing is stored but the server address.
- The app stores the server address, your settings, and filters you saved to Home. Android backup is disabled.
- No API key is used and no WebView is embedded.
- Permissions: `INTERNET`, plus `ACCESS_NETWORK_STATE`, which the media and image libraries declare to detect connectivity.

## Phone install

1. Install Tailscale on the phone and connect it to your tailnet.
2. Install the APK from the [latest release](https://github.com/Ralkero/Stash-Tailscale-web-UI-Android-app-/releases/latest).
3. Open Stash, confirm the server address (default `http://100.102.126.109:9999/`), and connect.
4. Sign in if your Stash asks for it.

Stash must listen on an address the phone can reach over Tailscale, not only on `127.0.0.1`.

## Build

Requirements: JDK 17 and the Android SDK (platform 35, build-tools 35). Point `local.properties` at the SDK with `sdk.dir=...`.

```bash
./gradlew assembleDebug
```

```text
app/build/outputs/apk/debug/app-debug.apk
```

On Windows, `tools\bootstrap-android-toolchain.ps1` and `tools\accept-android-sdk-licenses.ps1` set up the toolchain, and `gradlew.bat` replaces `./gradlew`.

### Build types

- `debug`: unshrunk; may also connect to the emulator's host loopback (`10.0.2.2`) over plain HTTP for testing.
- `qa`: the release build with the same R8 shrinking, signed with the debug key, installable next to the real app, also allowed to use the emulator loopback.
- `release`: shrunk and signed with your release key. Tailscale-only for plain HTTP.

### Release signing

Signing details live outside the repository in a properties file:

```properties
storeFile=/absolute/path/to/keystore.jks
storePassword=...
keyAlias=...
keyPassword=...
```

The build reads it from `~/.config/stash-android/signing.properties`, or from the path in the `STASH_SIGNING_PROPERTIES` environment variable.

```bash
./gradlew assembleRelease
```

Updates only install over an existing copy if they are signed with the same key, so keep the keystore and its properties file backed up.

## Stash transcode settings

`tools\configure-stash-mobile-transcodes.ps1` is unchanged from the wrapper releases. It configures Stash's own transcode settings and can pre-generate transcodes; the app's quality menu uses Stash's live transcodes and does not require it.
