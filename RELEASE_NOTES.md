# Stash for Android v2.1.0

Installs as an update over v2.0.x; your sign-in and settings are kept.

## Pinch to resize scene thumbnails

- On any scene list, pinch to make thumbnails smaller or spread your fingers to make them bigger, from one large thumbnail per row down to five small ones. The size is remembered.
- Pinch once more past the smallest size to switch to a **detail list**, like a file manager's details view: thumbnail, name, franchise, length, resolution and file size, plus date on wide screens. Tap a column heading to sort by it, and again to reverse. Spread your fingers to go back to thumbnails.
- Scenes can also be sorted by Resolution and Size from the sort sheet.

## Edit scene metadata

- On a scene's page, tap the title, franchise, date, details, performers, authors, characters or galleries to change them. Empty fields show an Add button. Changes are saved to Stash immediately.
- Tapping a performer, character or other linked item now opens its editor; each item in the editor has a button to open its page.
- Markers, code, director and links are not editable yet.

## Fixes

- File sizes under 1 MB show in KB.
- Watch-progress tracking no longer restarts, or counts a second play, when a scene reloads after an edit.

# Stash for Android v2.0.1

Installs as an update over v2.0.0; your sign-in and settings are kept.

- Category names now match the library's Stash, which relabels them with the Stash Vocabulary Labels plugin: Groups are shown as **Authors**, Studios as **Franchises** and Tags as **Characters**. This applies to the library menu, page titles, filters, scene pages, detail pages and search. The data the app reads is unchanged.
- The library menu lists categories in the same order as the Stash menu: Scenes, Audio, Images, Authors, Markers, Galleries, Performers, Franchises, Characters.
- Search covers audio as well, in the same order.

Tested on a Galaxy S25 Ultra over Tailscale.

# Stash for Android v2.0.0

The app is now a native Android app instead of a WebView wrapper around the Stash web UI. It talks to Stash's GraphQL API directly over Tailscale and needs no extra server.

It has a new app ID (`com.localstash.app`) and a new signing key, so it installs **next to** the v1.x wrapper instead of updating it. You can keep the wrapper as a fallback or uninstall it.

## New

- Library menu that slides in from the screen edge (left or right, set in Settings) listing every category with counts: Scenes, Performers, Studios, Groups, Tags, Markers, Galleries, Images, and Audio when the server supports it.
- A separate page for each category, each with its own grid, sorting, search and filters.
- Detail pages for performers, studios, tags and groups, with tabs for their scenes, galleries, images and related items.
- Home screen with Continue watching, Recently added, and filters pinned with "Save to Home".
- Search across scenes, performers, studios, groups, tags and galleries.
- Native video player (Media3 / ExoPlayer): quality, speed and sizing controls, immersive fullscreen, marker list, and automatic fallback to a Stash transcode when the phone cannot decode the original file.
- Resume position and play count saved to Stash (can be turned off), and scene ratings.
- Full-screen image viewer with swipe and zoom.
- Audio mini-player that keeps playing while you browse.

## Carried over from the wrapper

- Quality choices limited to the file's own resolution, with Source always available.
- Fit, Fill / crop, Zoom 110%, Zoom 125% and Stretch sizing.
- Quality, speed and sizing choices kept for later videos while the app is open.
- "Prefer mobile transcodes" setting (starts videos at 720p).
- Tailscale-only networking. No port forwarding and no public exposure.

## Not included

- Editing metadata, scans and other tasks, plugins, and Stash's settings pages. Settings has an entry that opens the Stash web UI in your browser for these.
- A play queue.
- Audio keeps playing only while the app is open; there is no background playback or notification controls.

## Security changes

- Plain HTTP is allowed only to Tailscale addresses (`100.64.0.0/10`, Tailscale's IPv6 prefix, `*.ts.net`); other addresses must use HTTPS. v1.x allowed plain HTTP to one fixed address. The rule is now enforced in the app's single HTTP client rather than in Android's network security config.
- If Stash requires a login, the app signs in through Stash's login form. The password is not stored. The session cookie is stored encrypted with an Android Keystore key.
- The app now also declares `ACCESS_NETWORK_STATE`, required by the media and image libraries.

## Testing

Tested in an Android 14 emulator against Stash v0.31.1 with no login configured: browsing every category, filters, search, original and transcoded playback, fullscreen for portrait and landscape videos, the image viewer, audio, and both drawer sides. The login screen and gesture-navigation edge swipe have not been exercised on a real device.

## Artifacts

- `Stash-v2.0.0.apk`: R8-optimized release APK.
- `Stash-Tailscale-web-UI-Android-app-v2.0.0-source.zip`: project source archive.
- `SHA256SUMS.txt`: SHA-256 checksums for both.
