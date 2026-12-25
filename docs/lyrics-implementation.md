# Lyrics and karaoke implementation

## Existing integration

The player remains Kotlin/Jetpack Compose with Media3 ExoPlayer. `AudioPlayerManager` owns the player and its existing playback-position flow, sampled while playback is advancing and corrected by Media3 discontinuity callbacks. Lyrics rendering consumes that position; it does not create another audio clock or network work from composables.

`LyricsHelper` owns lookup, local files, manual overrides, compatibility cache reads, provider fallback and request cancellation. Provider and format parsing are separate, and the renderer consumes the normalized `LyricsDocument` model.

## Lookup and matching

Automatic lookup order is manual override, compatible local sidecar, LRCLIB, LRC-Mux, then lyrics.ovh. An acceptable LRCLIB word-synced record wins; LRC-Mux can replace a weaker LRCLIB result with word timing only when its matched recording is sufficiently close. Line-synced LRCLIB remains preferred to unrelated or weak word-timed results. lyrics.ovh is last and supplies plain text only.

LRCLIB exact and search requests include title, artist, optional album and duration. Candidates are deterministically scored for title, artist, album, duration and version compatibility. Any result with a known duration must be within two seconds, whether synced or plain. The `hasWordSync` field is treated as a hint: Lyricsfile contents are parsed and word timing validated independently. LRC-Mux track metadata is checked before accepting its lyrics.

The lyrics.ovh endpoint returns only a lyrics string, without recording metadata. Its exact artist/title lookup is therefore labeled as an unverified plain-text fallback; it cannot qualify for karaoke timing. Owners who need every displayed remote lyric to have independently verified album and duration metadata should disable this fallback until that source provides such metadata.

Requests use the app/version User-Agent, sequential spacing, bounded response reads, timeouts, cancellation checks and `Retry-After` handling. Same-track concurrent lookups share one in-flight result. A negative-result marker expires after two minutes; network and rate-limit failures are not stored as permanent misses.

## Formats

- **Lyricsfile 1.0:** Safe YAML loading; duplicate keys and custom tags rejected; aliases disabled; input, nesting, line and word limits enforced. Unicode and segment whitespace are retained. Unknown versions fail. Overlaps and equal timestamps are accepted. Invalid word timing degrades to line timing. The draft's unresolved `metadata.offset_ms` is ignored and reported.
- **LRC / Enhanced LRC:** Metadata tags, global offset, fractional timestamps, multiple timestamps, empty timed lines, Unicode and angle-bracket word timestamps. Invalid or absent word timing does not get fabricated.
- **TTML subset:** Namespace-aware paragraph and nested-span timing; clock and offset expressions; `media` timebase, frame rate, frame-rate multiplier, subframe rate and tick rate. Unsupported timebases fail closed. XML DTD and external entities are disabled. Formatting-only spans do not become word timing.
- **Plain text:** Readable, scrollable and explicitly unsynchronized.
- **Local/manual:** Manual corrections, compatible same-basename `.lrc`, `.ttml`, `.lyricsfile.yaml`, `.yaml`, `.yml` and `.txt` sidecars, then embedded lyrics are checked before remote lookup even when a specific provider is selected. User-selected documents are copied into app-private storage and override remote results for that track. No broad storage permission was added.
- **Embedded audio tags:** A bounded reader now extracts ID3v2 USLT plain lyrics and SYLT timestamps from local files or the existing MediaStore audio URI. It validates tag/frame sizes, supports v2.2/v2.3/v2.4 frame layouts and ID3 text encodings, preserves millisecond-timed SYLT words as karaoke words, and keeps phrase-timed entries at line sync. It fails closed for tag-wide or frame-level unsynchronization, compressed/encrypted frames, malformed tags, and oversized data. SYLT MPEG-frame timestamps (no reliable sample/frame-rate source), MP4 metadata atoms and other container-specific tags are not parsed; sidecar/import remains the supported synchronized local path.

## Playback and UI behavior

Word-level karaoke progressively fills each validated word from the actual Media3 position; explicit ends are used when present, otherwise only real adjacent lyric boundaries are used for display progress. Pausing stops position progression; seeks and track transitions update from the existing player flow. Timed line taps seek to the line; valid word segments seek to their own start. Untimed lines are not seekable and never receive guessed timing.

Full lyrics follow the active line until the user drags the list. A **Jump to current** action resumes follow mode. Timing offset is adjustable and stored per track. The existing player controls, ads, theme surfaces and playback engine were not redesigned.

## Cache and rights state

The JSON cache remains bounded to 32 MiB, has mode-specific expiry and reads older supported schemas only when the stored source is recognized; entries with unknown source provenance are discarded. New persistent remote lyric writes are policy-gated. LRCLIB, LRC-Mux and lyrics.ovh are currently marked `UNKNOWN` for content rights and not authorized for persistent remote lyric caching. Manual user-selected overrides remain app-private and local.

This implementation does **not** establish commercial display rights. The app is ad-supported, so owner review and documented permission for each remote lyrics source is a release blocker. The API being free/open, the provider software license, and the right to display or retain a lyric are separate questions. LRC-Mux requests use a strict upstream allow-list (`deezer`, `kugou`, `ytmusic`), and the client rejects results whose source ID is outside that list. Provider policies can block a source without affecting playback, and the UI has a distinct policy-unavailable state.

The only dependency added for this lyrics work is SnakeYAML 2.2 (Apache License 2.0), used with its safe constructor and strict parser limits.

## Verification and remaining device checks

Executed with Gradle offline:

```text
./gradlew :app:testDebugUnitTest :app:assembleRelease --offline --console=plain
62 unit tests passed; 0 failures; 0 skipped.
Debug and release Kotlin compilation succeeded; `:app:assembleRelease` completed successfully.
```

The current tests cover parsers (including ID3 USLT encodings, SYLT word-vs-line timing and malformed tags), Unicode, duration/version/artist matching, word-progress boundaries, line overlap, offset behavior, cache expiry/source provenance/negative-cache policy, provider policy, LRC-Mux source filtering/payload validation and in-flight request deduplication. They do not execute Android `Context` disk-cache I/O or live network requests. No emulator or device was attached, so Compose rendering and Media3 behavior were not device-validated.

Before release, test on a physical device:

1. Play, pause, seek in both directions, change speed, buffer, skip and use notification controls while word-synced lyrics are open.
2. Drag full lyrics away from the active line; verify auto-scroll pauses and **Jump to current** resumes it.
3. Try Hindi/Devanagari, Bangla, Arabic and a long wrapped line with accessibility font scaling and TalkBack.
4. Try a local Enhanced LRC, Lyricsfile YAML and TTML sidecar plus a user-imported correction.
5. Confirm offline legacy-cache and manual-override display, provider 429 handling, and that playback continues through every lyrics failure.
6. Complete and document commercial lyrics display/caching authorization before shipping remote lyrics with ads.


## Live preview loading fix

The device's `LyricsState.message` identified an ID3 stream buffer overrun:
`length=42922; regionStart=10; regionLength=42922`. Reading the full tag length
after copying its ten-byte header exceeded the destination buffer. The bounded
stream reader now fills only the remaining bytes and rejects truncated or oversized
tags. Local files without embedded lyrics can proceed to provider lookup.

Untimed local/embedded text and untimed legacy cache entries no longer finish
automatic lookup before synchronized providers are consulted. Timed local lyrics
and explicit manual corrections retain priority; plain local lyrics remain usable
when timed lyrics cannot be found. A timed LRC-Mux result can also improve an
untimed LRCLIB result. Successful fetches clear negative markers independently of
the remote persistence policy. Strict title, artist, version and two-second
duration validation are retained.

The artwork line and compact bottom lyrics entry both render the active timed
line from the same playback position and offset. The entry still opens full
lyrics. Local source implementation labels are hidden; remote attribution remains
in the full lyrics sheet. Untimed text is never assigned invented timestamps.

Before the user's request to stop testing, the buffer regression and existing
unit suite passed (65 tests), and the updated debug build on the connected device
loaded 34 embedded plain lyric lines for the previously failing track instead of
ERROR. That observation exposed the plain-local priority issue addressed above.
No further tests or device checks were run after that request; the subsequent
changes are packaged by building the APK only.


## Per-track synchronization refinements

The shared lyric clock keeps negative adjusted positions until a positive delay
has elapsed, including for lines or words stamped at zero. A source's explicit
line end (or complete explicit word ends) ends its active interval; instrumental
gaps do not advance to the next vocal before its timestamp. Untimed end points
are not invented. Overlapping vocal intervals remain supported.

Automatic lookup accepts a word-timed replacement for an existing LRCLIB timeline
only when at least three distinct shared lyric anchors across the track agree:
all within one second and at least 90 percent within 600 ms. This checks source
consistency, not alignment to the actual audio. Explicit solo/male/female/reprise
variants are also distinguished during recording matching. No automatic offset
is guessed from a different provider.

The per-track timing control is available in the player More menu and full lyrics
options. Earlier/Later actions offer 0.1, 0.5 and 1 second increments over a saved
range of minus/plus 30 seconds. Positive values delay lyrics. Artwork, compact
preview, full lyrics, word highlighting and lyric-tap seeks share that adjustment.
An incorrect recording or unevenly authored timestamps still require selecting
the correct lyrics or importing a correction; one constant delay cannot repair
arbitrary drift. No tests or device playback checks were run for these changes,
following the user's instruction.


## Automatic lyrics in the user interface

Settings no longer exposes lyrics providers or a provider selector. The player
always requests automatic lookup, including for installs that previously saved
a single-provider preference. The internal LRCLIB primary, LRC-Mux additional
source and lyrics.ovh fallback remain available in the resolver. Source-specific
lookup remains an internal API capability. Manual lyric corrections, per-track
timing adjustments and full-lyrics attribution are unaffected.
