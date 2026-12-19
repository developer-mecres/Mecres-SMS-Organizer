# Mecres SMS Organizer

Android-only default SMS app by Mecres: messages sorted into chips, OTPs with Copy and read-aloud, scam warnings,
bill and travel reminders, and a Finance tab built from bank texts. Everything is parsed on the phone; message text
never leaves it. Ad-free.

Build plan: the architecture and handoff document (Claude Doc). Decisions made while building: [docs/decisions.md](docs/decisions.md).

## Layout

```
app/sms                 Application, activities, manifest, all 35 languages of strings
core/*                  Shared Mecres code (same copy in the Security Advisor repo; see core/VERSION)
sms/*                   SMS Organizer modules (domain logic is plain Kotlin; see docs/decisions.md D-001)
server/worker           Cloudflare Worker (household sync, feedback, signed remote config) for both apps
docs/                   Decisions, manual phone checklist, translation status
```

## Tests first

The test suite was committed before any app code. Run:

```
./gradlew -Pmecres.jvmOnly=true jvmTests      # domain logic, no Android SDK needed
(cd server/worker && npm ci && npm test)       # Worker
./gradlew testDebugUnitTest                    # Robolectric/Compose UI tests and screenshot matrix (needs the Android SDK)
```

Things only a real phone can prove: [docs/manual-device-checklist.md](docs/manual-device-checklist.md).
