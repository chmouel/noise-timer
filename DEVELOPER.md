## Building

This project uses the Gradle wrapper, so you don't need Gradle installed
separately — just a JDK 17+ and the Android SDK (command-line tools are
enough; `compileSdk`/`targetSdk` 37 requires a reasonably recent SDK
Manager package list).

```bash
./gradlew assembleDebug    # unsigned debug APK, installable as-is
./gradlew assembleRelease  # minified release APK
```

Output APKs land in `app/build/outputs/apk/{debug,release}/`.

The debug build is signed with the standard Android debug key, so
`app-debug.apk` can be installed directly with `adb install` or by
sideloading. The release build is unsigned by default so the project
builds out of the box on any machine/CI; see below if you want a signed
release build.

### Signing a release build (optional)

If you want a properly signed release APK (e.g. to install updates over
an existing install without uninstalling first), generate your own
keystore and point a local `keystore.properties` file at it. This file is
gitignored — it's per-developer, not checked in.

```bash
keytool -genkeypair -v -keystore /path/to/your.jks \
  -alias noisetimer -keyalg RSA -keysize 2048 -validity 10000
```

Create `keystore.properties` in the project root:

```properties
storeFile=/path/to/your.jks
storePassword=yourStorePassword
keyAlias=noisetimer
keyPassword=yourKeyPassword
```

Then `./gradlew assembleRelease` will automatically pick it up and sign
the release build.

## Releasing

Use `hack/release` from a clean, up-to-date `main` branch:

```bash
hack/release 1.0.2 "Fix timer handling and improve playback stability."
```

The script increments `versionCode`, writes the Fastlane changelog, runs the
tests, lint, and release build, then commits, tags, pushes, and publishes the
GitHub release. Approve the `release` environment deployment in GitHub Actions
to build and upload the signed APK.

While the initial F-Droid inclusion merge request is open, the script updates
that branch. After inclusion, F-Droid reads new tags through its auto-update
job, so the script does not create duplicate update merge requests. Use
`hack/release --fdroid-only VERSION` to retry only the F-Droid step.

## Architecture

- `NoiseEngine` — a singleton object that synthesizes PCM samples on a
  dedicated audio thread and streams them to an `AudioTrack` in
  `MODE_STREAM`. It owns all playback state (noise type, volume, timer,
  fade-out) as a `StateFlow`, persisted via `SharedPreferences`. It's
  independent of any Activity/Service lifecycle.
- `NoiseService` runs in the foreground during playback. With system media
  controls enabled, it keeps the session available for ten minutes after
  pausing. The app can still resume the countdown after the service exits.
  Stop and timer expiry reset the countdown and end the session.
- `MainActivity` — Jetpack Compose UI. It talks to `NoiseEngine` directly
  for settings changes (noise type, volume, timer, fade-out), and only
  goes through `NoiseService` for the actual play/pause action, since
  starting/stopping the foreground service is the service's job.

## Sleep guide audio

The noise thread advances the guide clock in audio frames. It interpolates
between breathing gains for each buffer. Pausing keeps the clock, while
stopping or switching guides starts a new one. The sleep timer is separate.
Breathing defaults to five minutes, with spoken cues only during the first
minute. Its four-second rise and six-second fall stay the same at shorter
durations. Word shuffle defaults to 15 minutes. It spaces out the words
during the middle third and fades the voice during the last third.
Changing the duration keeps the elapsed guide time.

A native MediaPlayer prepares one bundled clip at a time on the main looper
with prepareAsync. Both audio paths use the same master volume and timer fade.
The Noise and Voice sliders scale their channels independently. A spoken
guide keeps the same background level even when the voice is muted or
has finished. Preview keeps that balance until the sheet closes or the
preview settings change.

### Regenerating voices (optional)

Gradle packages the checked-in Ogg Opus files as they are. Builds and
playback need no API key or voice service.

For new recordings, install FFmpeg with libopus and the Python package
`websocket-client`. Export `OPENAI_API_KEY` in your shell. Each language has a
column in both `hack/voices/*.tsv` files and a matching direction file
such as `hack/voices/pt.txt`. The generator reads the language codes from
the header of `clips.tsv`. Keep IDs stable across languages.

```sh
hack/generate-voices --dry-run
hack/generate-voices --audition --output /tmp/audition
hack/generate-voices --language fr --recording breathing/in --regenerate
hack/generate-voices --jobs 4
```

Listen to the audition before generating a batch. The script uses Marin
with OpenAI Realtime by default. Override either with `--voice` or `--model`.
The cost estimate uses typical clip length and Realtime 2.1 mini token
prices. It excludes retries. Only the generation script sends text to OpenAI.

The script rejects incomplete responses and compares the full output
transcript with the requested words, ignoring case and punctuation. Review
pronunciation by ear. FFmpeg trims silence, normalises loudness and encodes
24 kHz mono source audio at 24 kbps. Rerun after interruption to fill missing
files. Use `--regenerate` when changing text or delivery for an existing ID.

Each row of `shuffle.tsv` describes the same image in every language. The prefix
identifies its category. Keep the counts in `WordShuffle.categories` in sync
with the file. The player shuffles these IDs once per session and skips
past entries in the previous category. Changing language keeps the same
sequence. Run `./gradlew test` to check the vocabulary and packaged files.
