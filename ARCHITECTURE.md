# Short Visit architecture

One Android app module, one launcher activity, and one WebView per activity instance. Android owns usage policy. Injected JavaScript adapts the live sites and applies scroll decisions.

## Boundaries and allowed calls

| Component | Owns and may call |
| --- | --- |
| `SocialFocusActivity` | Coordinates lifecycle, service switching, settings, and lock transitions. Wires the components below and calls the capture hook implemented by `MainActivity`. |
| `SettingsPanel` | Edits options through `SocialPreferences` and limits through `UsageManager`. Reports filter changes and screen actions to the activity. |
| `UsageManager` | Coordinates foreground accounting in `DailyUsage`, scroll windows in `ScrollBudget`, and saved state in `UsageStore`. Applies protected limit changes and reports lock decisions to the activity. |
| `SocialBrowser` | Owns WebView integration. Uses `ExternalLinks` for link policy and injects scripts with filter settings from `SocialPreferences`. The activity wires `FocusBridge` scroll reports to `UsageManager` and page events to the UI. |
| `page-filters.js` and `page-scroll.js` | Filters hide content and control playback. The scroll script tracks gestures and applies Android's scroll decisions through `FocusBridge`. |
| `UsageDisplay` and `CollapsingHeader` | The display renders counters, notices, and the time-lock page from activity inputs. The header reads usage locks, sends page insets through `SocialBrowser`, and delegates bar fades to `SystemBars`. |
| `MainActivity` and `SnapshotCapture` | The activity owns snapshot permission and UI feedback. Capture runs `capture-page.js` and writes sanitized JSON to Downloads. |
| `ReleaseUpdates` | Checks GitHub, presents the result, and hands the download URL to Android. |

Keep cross-feature calls in the activity or its wired callbacks. Route usage persistence and emulator resets through `UsageStore`.

## State

- `social_focus` stores the selected service, language, color scheme, and snapshot menu setting. `SocialPreferences` owns these preferences.
- `social_focus_<site.id>` stores filters through `SocialPreferences` and limits, pending changes, and counters through `UsageStore`. Site IDs are persistent keys.
- `release_updates` stores the last check and last notified tag. WebView cookies and DOM storage hold website sessions and data.
- The active timer, locks, and UI state live in memory. The activity saves settings visibility and eligible browser history for recreation. Injected styles, listeners, and the page's copy of the scroll lock live in the current document.

## Main flows

- **Launch and switch.** The activity opens the saved profile and restores browser history or loads the service home. Switching flushes old usage and loads the new profile. Supported sites stay in WebView. Eligible external links go to Android.
- **Browse and enforce.** Only foreground browsing charges time. At exhaustion the activity shows a local lock page. Time resets at local midnight. Page JavaScript reports downward scrolling through `FocusBridge` and applies the allowance returned by `UsageManager`. Each service's scroll window renews on its own interval.
- **Change settings.** Filter edits reinject page rules. Protected limit edits wait until local midnight. Language and color scheme changes recreate the activity.
- **Update and capture.** Resume or a manual request can trigger an update check. The snapshot menu and test runner share the same capture method.

## Single responsibility

The activity coordinates features. Usage policy, storage, and rendering have separate owners, as do link routing and WebView integration. `ReleaseUpdates` still combines release checks with prompt presentation.
