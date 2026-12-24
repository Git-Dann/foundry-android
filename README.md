# Foundry by Gitwork: Android

The native Android app for [Foundry](https://foundry.gitwork.co.uk): clients, tasks, wikis and the
team's day. Kotlin and Jetpack Compose with Google's Material 3 Expressive. It matches the iPhone
app's features. It has its own note taker,
built on the recorder from Foundry OS; the two are separate apps, and both can be on one phone.

Read [`docs/playbook.md`](docs/playbook.md) before changing anything.

```
core/     Plain Kotlin: the API client, sign-in token, models and their rules
mywork/   A person's own to-dos. Never reaches an AI
app/      The app: one package per area
```

Needs JDK 21 and the Android SDK (platform 37.1). Build with `./gradlew :app:assembleDebug`.

The bundled fonts (Inter, JetBrains Mono, DM Serif Display) are under the SIL Open Font License; the
texts are in [`docs/font-licences/`](docs/font-licences/). The speech engine and its models are listed in
[`docs/licences.md`](docs/licences.md). The first build downloads the engine (52 MB) and checks it.
