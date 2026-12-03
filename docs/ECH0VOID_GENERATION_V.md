# Ech0Void Generation V — native rebuild

## Authoritative product boundary
Build from the latest working HSB Core V4 native branch, not the abandoned Expo/V2 scaffold.
Read ECH0VOID_HSB_CORE_V4.md first. The manual gate is the primary instrument:
the pre-rendered human bank continuously advances, even at zero gate. Only manual
slider position exposes sound; releasing the slider does not close it. No sensor,
AI, dictionary or scheduler may open it or select the voice material. The raw
bank is not a paranormal communication claim.

## Architecture
- Native Android Java, existing app ID app.echovoid.nativev3, version 500.
- Existing eight distinct long human-source proof WAVs; their generation pipeline
  and rights caveat remain intact. Source Lab permits direct audition and shows the
  build manifest. This is engineering proof material, not cleared store distribution.
- ManualGateDsp: pure Java, deterministic continuous sample transport and smooth
  gate/volume ramps; optional sparse finite reverb, cleared at closed gate.
- WordlessGateEngine: AudioTrack streaming worker, block-clocked ledger entries,
  bank PCM SHA-256 and precise segment metadata; configuration changes split segments.
- AsyncWavCapture: bounded reusable PCM queue and dedicated disk writer. Capture
  failure is explicit; partial recordings flagged incomplete.
- SignalAnalysis: actual PCM RMS, signed sample waveform and log-spaced
  Hann-windowed spectral measurements. No simulated anomalous values.
- MainActivity: local foreground investigations, Null/control baseline, separate
  read-only sensor monitor, source lab, instrument controls, notes and markers.
- SessionStore: atomic metadata, backwards compatible V4 loading, periodic draft
  snapshots, separate original tracks. A recovered draft is marked incomplete.
- EvidenceExport: explicit user export with source manifest, original recordings,
  session metadata and SHA-256 manifest. Private content provider grants read-only
  access to a selected archive.
- Direct WAV review has a measured amplitude overview. Both original tracks have
  independent seek and speed playback. Notes and ledger are separate; ledger is
  initially hidden for blind listening.

## Known limitations / remaining acceptance
- Android SDK API compilation and host DSP tests are not a physical-phone test.
- Generated event positions describe rendered samples, not guaranteed speaker
  emission; buffering and route interruptions can cause short discrepancies.
- Room offset uses monotonic start timestamps, not hardware-clock synchronisation.
- A process kill may leave incomplete microphone files; WAV header checkpointing
  improves recovery but does not guarantee a complete recording.
- No live automated semantic analysis, no autonomous gate, and no secondary
  granular engine in the primary core. Experimental engine modes can be evaluated
  separately only after physical manual-gate acceptance.
- Full stereo/48 kHz capture, native audio focus and uninterrupted background
  recording are not claimed. The existing human proof banks are 16 kHz mono.
- No store release before source rights are verified in relevant jurisdictions.

## Local validation
Run `bash nativeapp/tests/run.sh` with a JDK. CI generates the real proof
banks, verifies distinct WAVs and manifest, runs the DSP tests and assembles a
standalone debug APK. The tester artifact is not Play Store signed; preserve
existing installations and export old sessions before installing a differently
signed APK. Validate on the Galaxy S25 Ultra:
closed gate stays silent, cursor moves, gate follows slider, release holds,
manual close silences incl reverb, raw banks differ, mic opt-in works,
Null baseline stays silent, markers/seek/notes work, ZIP contains both original
tracks and hashes, interruption saves partial session correctly.

## Direct engineering tester recovery
The owner's previous V4 APK contained eight intact 180-second proof WAVs. The
new locally assembled test build reuses those exact files, verified against
each previous WAV checksum. PCM SHA-256 is appended to the original bank
manifest. The older manifest contains only the chunk-sequence hash, not the
individual sequence; do not fabricate the missing sequence. The recovered
tester uses the separate package app.echovoid.nativev3.genvtester and label
Ech0Void Gen V so it can live alongside the previously signed V4 app. It is a
locally signed engineering build, not the store or CI upgrade identity.
Reproduce using nativeapp/tools/build_recovered_tester.sh, an Android SDK/JDK,
the owner's V4 APK and a locally controlled signing key. Never commit keys.
