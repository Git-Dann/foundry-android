# Foundry for Android: the playbook

Read this before writing anything. The app is the Android version of the iPhone app
(`~/Developer/New project/Apex`), for the whole team and for clients. It does everything the iPhone
app does, but it is a **Google** app in look and behaviour, not a copy of the iPhone's.

## 0. The privacy wall
A person's own to-dos (`:mywork`) never reach an AI, Dispatch, the system's assistant or an app
function. "Draft with Dispatch" is for client tasks only. `PrivacyWallTests` enforces it.

## 1. Google first
- Use a Material 3 component from `androidx.compose.material3` 1.5 (Expressive) before drawing
  anything. Its source is the documentation: `/private/tmp/claude-501/s/713981338227/ref/material3-android`.
  Look up the real signature there; don't guess. `python3 -I /private/tmp/claude-501/s/713981338227/scratchpad/sigs.py <dir> "Name Name"`
  prints signatures.
- No Google component does it? Say so in a one-line comment and build the smallest thing that does.
- No new library without a reason written down. Only stable versions.

What an iPhone part becomes here:

| iPhone | Android |
|---|---|
| Grouped `List` | `header(…)` + `group(…) { GroupRow }` (`SegmentedListItem`), or plain `ListItem` for long feeds |
| `.sheet` with a short job | `FoundrySheet` (`ModalBottomSheet`) |
| `.sheet` with a form | `FormScreen`: a full-screen dialog with ✕ and Save, as Google Calendar edits an event |
| `.swipeActions` | `SwipeToDismissBox` for the one main action, and the same actions in a long-press menu |
| `.contextMenu` | long press → `DropdownMenuPopup` |
| `Picker` menu | `DropdownMenu` from the row, or `SingleChoiceSegmentedButtonRow` / connected `ButtonGroup` for 2–4 choices |
| `DatePicker` | `DatePickerDialog`, `TimePickerDialog` |
| `.confirmationDialog`, `.alert` | `AlertDialog` |
| Pill filters | `FilterChip` in a `LazyRow` |
| `ContentUnavailableView` | `EmptyState` |
| `ProgressView` | `LoadingIndicator`; `LinearWavyProgressIndicator` for progress towards something |
| Toast, undo | `Snackbar` through `LocalSnackbar` |
| `.refreshable` | `PullToRefreshBox` |
| `.searchable` | the search app bar |
| zoom transitions | `SharedTransitionLayout` container transforms |
| sensory feedback | `LocalHapticFeedback` with the matching `HapticFeedbackType` |
| SF Symbols | `androidx.compose.material.icons.rounded` (`Icons.Rounded.*`, `Icons.AutoMirrored.Rounded.*`) |
| ShareLink, Quick Look | the system share sheet, `ACTION_VIEW` with `FileProvider` |

## 2. Dan's design rules
- **Simple.** A card or row shows the thing, its state and its main action. Details live on the
  thing's own page or a prefilled form.
- At most one coloured element in a row. No decorative icon tiles, no icon on every row, never the
  same icon down a list. Icons only where they tell rows apart.
- Nothing clipped: horizontal rows run to the screen's edge (`contentPadding`, never `padding`).
  Card grids have no gaps.
- Client pages take their colours from the client's logo (`ClientTheme`). Logos fill their shape;
  never a white box. People have their real photo (`Avatar` with the URL) everywhere they appear.
- No painted gradients behind bars, no cheap fades. Motion comes from `MaterialTheme.motionScheme`.
- Colour only from `MaterialTheme.colorScheme` and `FoundryTheme.severity`. Type only from
  `MaterialTheme.typography`, plus `FoundryTheme.figure` for one big number. Pages are
  `FoundryTheme.page`; what sits on them (rows, cards, tiles) is `FoundryTheme.card`.
- Touch targets 48dp. Text must survive font scale 2.0 (rows grow or wrap, nothing cut off). Every
  icon-only button has a `contentDescription`. Works in light, dark and landscape.
- When something is changed in one place, change it everywhere it appears.
- Money shows only to people the iPhone app would show it to. Keep every permission check it has.

Words: plain British English, sentence case, short. Copy the iPhone app's words, except where they
name an Apple thing or use Title Case for buttons ("Sign out", "Add developer").

## 3. Code
- `:core` and `:mywork` are plain Kotlin with no Android in them. Warnings are errors.
- An `Endpoint` is built by a function in an `object` named for its area (`TasksApi.board(...)`),
  next to the models it returns. Paths are written once.
- Models are `@Serializable data class`es with the server's field names. Dates are `Timestamp`.
  A field the Swift reads as optional is `T? = null`; one it requires has **no default**. A Swift
  `init(from:)` that forgives something (unknown enum value, a bad item in a list) must forgive the
  same thing here.
- Unknown enum values never crash: same fallback as the Swift.
- `FoundryJson` drops nulls when sending. Where the Swift sends an explicit null to clear a field,
  build a `JsonObject` with `JsonNull`.
- Pure rules (sorting, labels, what someone may do) live with the models, with tests.
- Screen state lives in a `ViewModel` exposing Compose state; it opens on `api.cached(...)`, then
  refreshes. Changes show at once and roll back with a snackbar if the server refuses.
- Comments say why, in one or two lines. No em dashes, no file headers, no commented-out code.
- Names and sample data are invented, never a real client or person outside Gitwork.
- Never print, log or commit a token.

## 4. The pieces you have
Read the file before using one; the signatures are short. Extend a shared piece rather than writing
a second one, and say so in your report.

- **`ui/Rows.kt`** `GroupRow(title, position, supporting, overline, leading, trailing, onLongClick) { onClick }`
  (or with its own content), `RowPosition(index, count)`, and for a `LazyColumn`:
  `header("Today", action = "See all") { }`, `group(items, key = { it.id }) { item, position -> GroupRow(…) }`,
  `SectionHeader`, `GroupNote`, `PageMargin`, and `Facts("Label" to value, …)` for a thing's details in a sheet
  (a blank value is left out).
- **`ui/AddButton.kt`** `AddButton("New task") { }` is every page's add button, and `AddMenu(listOf(AddChoice(…)))` where there
  are several things to add. Never a bare `FloatingActionButton`: its default colour vanishes under a dark brand.
- `ui/Files.kt` saves, opens and shares files; `ui/Pictures.kt` is the full-screen picture viewer, and
  `rememberPictureSource` + `PictureMenu` (take a photo or choose one, no permission) wherever a picture is added; `ui/SearchPage.kt` is a
  pushed page headed by a search bar; `ui/ClientPicker.kt` picks a client.
- `ui/Swipe.kt`: `ActionRow(position, start = SwipeAction(…), end = …) { menu -> GroupRow(…, onLongClick = menu) }` is a
  row whose swipes are also in its long-press menu. Prefer it to pairing `SwipeRow` and `ActionMenu` by hand.
- **`ui/States.kt`** `Loadable` (Loading, Ready, Failed), `LoadableContent(state, onRetry) { value -> }`,
  `LoadingState`, `EmptyState`, `Refreshable({ model.refresh() }) { list }`.
- **`ui/Pages.kt`** `DetailPage(title, onBack, subtitle, actions, floatingActionButton) { padding -> }`,
  `FoundrySheet(onDismiss, title) { close -> }`, `FormScreen(title, saveLabel, onDismiss, edited, canSave, onSave)`
  (`onSave` returns null or what went wrong), `ConfirmDialog`, `MessageDialog`, `FullScreenDialog`, `LocalSnackbar`.
- **`ui/Fields.kt`** `TextFieldRow`, `SwitchRow`, `ChoiceRow`, `ChoiceMenu`, `ActionMenu(open, onDismiss, listOf(MenuAction(…)))`,
  `OverflowMenu(actions)`, `EitherButtons(first, second, isSecond)`, `DateRow`, `DayPicker`, `TimeRow`.
- **`ui/Logo.kt`** `ClientMark(name, logoUrl, brandHex, size)`, `ClientTheme(name, logoUrl, brandHex) { }`,
  `Avatar(name, url, size)`, `AvatarStack(listOf(Face(name, url)))`. Pass URLs through `api.absoluteUrl(…)`.
- **`ui/MarkdownText.kt`** `MarkdownText(markdown, folds, streaming)`, `inlineMarkdown(text)`.
- **`shell/`** `TabPage(floatingActionButton) { padding -> }` for a tab's root, `Routes.kt` (every page),
  `LocalNavigator.current.open(route)`, `.back()`, `.reselected` (scroll to top), `openWeb(context, link)`.
- **`portal/`** what a client signs in to: `PortalRoot` in place of the team's shell, with their own tabs and
  menu. It shows the team's own `wiki/` pages. `model.isClient` and `model.rights` decide the words and the
  controls, so a change to a wiki page reaches both. Their requests go to `/api/wiki/<token>/…` with the
  cookie `PortalSession` keeps, never the team's token. `portalSamples` and `PortalShots` are its samples.
- **`session/`** `LocalApp.current`: `api`, `me`, `can("permission")`, `sees("module")`, `clientBook`,
  `bell`, `prefs`. A `ViewModel` is made with `viewModel(key = id) { MyModel(app, id) }`.

- **`notes/`** Recording, transcripts and uploads outlive any screen: they belong to `app.recordings`
  (`Recordings.kt`), and the rules are in `:core`'s `recorder/`. Read `docs/recordings.md` first.

Each area owns one package and its `…Entries.kt`, which says which page each route draws. On a wide
screen a list and its detail sit side by side through the entry's `ListDetailSceneStrategy` metadata.

## 5. Checking
- Tests: `./gradlew :core:test :mywork:test :app:testDebugUnitTest`.
- Lint, before every release: `./gradlew :app:lintDebug`. The tests run on the newest Android, so only lint
  notices a call that older phones don't have.
- **Look at every screen you make.** Give your area's samples to `samples/Samples.kt`'s `answers` list
  (its own file in `app/src/debug/…/samples/`, using the people and clients in `World.kt`), then
  subclass `ScreenshotTest` as `ShellShots` does: `shot("board", BoardRoute(…), Tab.CLIENTS)` writes
  `app/build/shots/board-light.png`, `-dark` and `-large` (text at 2.0). Open the pictures and fix
  what looks wrong: clipped or crammed text, a row that repeats itself, empty space, low contrast.
- `--no-daemon` or a retry gets round a "jar-snapshot.bin (No such file)" error; it isn't your code.

## 6. What Android lends us
The code is one package each. Every one follows the person's role and is emptied at sign-out.

| Part of Android | Used for | Where |
|---|---|---|
| Push (Firebase Cloud Messaging) | Everything the bell gets. Set up at run time from Foundry, so nothing about the project is in this repo. Without it, or without Play services, `NewsCheck` looks every 15 minutes; with it, `NewsCheck` is a rare safety net | `notifications/Push.kt` |
| Notification buttons | Approve, reply, mark done and so on, done in the background. Approve, decline and done need the phone unlocked | `notifications/` |
| Conversations | Messages show the sender's photo and sit with the phone's other conversations | `notifications/Notices.kt` |
| Share sheet | Words, links, pictures and PDFs into a task, a client request or a to-do. Foundry holds pictures only, so a PDF goes as its first pages and the sheet says so; a request holds one picture; a to-do holds words | `share/` |
| Widgets (Glance) | Needs you, Today, Monitors. Kept off the lock screen because they name clients | `widgets/` |
| Quick Settings tiles | Record a note, New task | `tiles/` |
| App shortcuts | Record, New task, Ask Dispatch, My work, and the clients opened most in the share sheet | `session/SignedInExtras.kt` |
| Live Updates | A recording, and how far a transcript, an upload or the speech download has got | `notes/` |
| AppFunctions | What Gemini may do in Foundry, once Google lets it (below) | `functions/` |
| Text selection | Long text can be selected, which brings the phone's own copy, translate and search | `ui/MarkdownText.kt` |
| Predictive back, themed icon, per-app language | On. English (UK) is the one language | the manifest |
| Backup | Off, so a copy of someone's work never leaves the phone | the manifest |

Not used, and why:
- **App Actions** (Google Assistant's shortcuts): they need a Play listing, and Google is replacing Assistant with Gemini.
- **AppSearch**: whether a phone's own search shows an app's things is up to its maker, and Foundry's own search covers more.
- **Wear OS**: a watch app can only sensibly be installed from Play.
- **On-device Gemini** for anything new: an assistant may use Foundry; Foundry doesn't add another. Atlas's short
  reading of a client was there first and stays.

### To turn on push
1. In the Firebase console, make a project with Analytics off, and add an Android app with this app's package name. Don't download
   or commit `google-services.json`.
2. Under Project settings, copy the app ID, the API key and the sender ID. Limit the key to this app's package and signing certificate.
3. Under Service accounts, create a key that may only send messages.
4. Give the Foundry server `FCM_SERVICE_ACCOUNT_JSON`, `FCM_ANDROID_APP_ID`, `FCM_ANDROID_API_KEY` and `FCM_SENDER_ID`, and restart it.
   Phones pick it up the next time the app opens.

### To let Gemini use it
The app's side is finished and tested. Gemini only calls apps that Google has let in, through its Connected Apps preview:
1. Have a Play developer account, and an app in it with this package name and a default listing (icon and words). It needn't be public.
2. Apply at `connected.google.com/console`, and accept its terms.
3. Add a connected app of the "Android MCP" kind, linked to that Play app, with an icon, a description, example prompts and links to
   the privacy policy and terms.
4. Upload an app bundle to internal testing and submit it for review there.
5. Add testers by their personal Gmail addresses. Each needs the exact build that was submitted, and then says
   "@Foundry add a task for …".

Try a function without Gemini: `adb shell cmd app_function execute-app-function --package <package> --function <id> --parameters '<json>'`.
`cmd app_function list-app-functions` prints the ids. My work is never among them.
