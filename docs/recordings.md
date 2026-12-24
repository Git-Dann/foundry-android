# Notes: how a recording becomes a note

Ported from Foundry OS. The rules are plain Kotlin in `core/…/recorder/`; `app/…/notes/` is the phone's side.

1. **Record.** `RecordingService` (a microphone foreground service) keeps `CaptureEngine` going with the
   screen off. Sound is 16 kHz mono WAV in one-minute parts under `files/recordings/<id>/`, about 115 MB an hour.
   Each part is hashed when it's finished.
2. **Cut off?** `RecordingStore.recover()` runs once, before anything else touches a recording. It measures
   and hashes every file again and keeps what's there. At most the last moment is lost.
   "Couldn't be read" is never taken for "empty": a recording is dropped only when its files were read and hold
   no sound. Otherwise it's kept, says so, and is tried again at the next launch.
3. **Transcribe.** `TranscribeWorker` runs the models on the phone, a piece at a time, and carries on from
   where it stopped. It steps aside while something is being recorded.
4. **Send.** `UploadWorker` sends to `/api/recordings/uploads`, one step at a time, saving after each.
   The sound goes as soon as recording ends; the transcript follows when it's made.
5. **Read.** Foundry writes the summary. The list and the page show the phone's copy until Foundry's is ready.

Things to keep true:

- A 404 from the upload address means the server hasn't got it yet: the recording waits, and nothing is lost.
- A recording belongs to whoever made it. Signing out leaves what hasn't been sent on the phone, out of
  anyone else's sight. A sign-in that runs out does not stop a recording in progress.
- Sound is deleted from the phone only once Foundry has all of it and the transcript. Bookmarks go too, and
  any Foundry refuses stay here for a month and are offered again.
- A transcript with no words in it is still sent: it's how Foundry knows nothing was heard.
- The models are fetched only when someone taps Download, over Wi-Fi unless they choose otherwise, and a
  file that doesn't match its hash is thrown away.

## The speech engine

`sherpa-onnx` isn't on Maven, so `fetchSherpa` in `app/build.gradle.kts` downloads its AAR once to
`third_party/` and checks its hash. Release builds carry arm64 only; debug adds x86_64 for emulators.
To move to a newer one, change the version and the hash together. `proguard-rules.pro` keeps its classes,
because its native code looks them up by name.

To try it on an emulator without a microphone (`-no-audio` gives silence): start a recording, kill the app,
put a 16 kHz mono WAV in place of `part-00000.wav` with `run-as`, and open the app again.
