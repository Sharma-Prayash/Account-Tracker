# Account Tracker

Personal, offline, encrypted money manager for Android (Java). Modelled on Trackwallet, but it splits
every account into **Monthly / Savings / Invest reserve** funds and tracks spending per **salary cycle**.

* **User manual:** [docs/USER_MANUAL.md](docs/USER_MANUAL.md)
* **Design, requirements, threat model:** [docs/DESIGN.md](docs/DESIGN.md)

## Build

Requirements: Android Studio (JBR 21+), Android SDK platform 37, Gradle 9.8.1 (wrapper), AGP 9.4.1.

```bash
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease      # unsigned, R8-shrunk; sign it in Android Studio for daily use
./gradlew lintDebug
```

`local.properties` (not committed) must point `sdk.dir` at your SDK.

## Layout

```
app/src/main/java/com/kshitij/accounttracker/
├── domain/     pure Java money logic: Money, AppClock, Ledger, CycleCalculator, CycleStats,
│               BudgetProgress, Recurrence, InterestCalculator, TxnValidator (every write's rules),
│               RolloverPlanner (end-of-cycle moves), HoldingValue (investment value timeline)
├── data/       Room entities + DAO, SQLCipher database, Migrations (hand-written 2→3→4→5),
│               DataUpgrade (one-time data steps), Snapshot (in-memory view), TxnQuery (paged list),
│               Repository (all writes), MaintenanceRunner (schedules + rollover),
│               BackupManager (JSON, format 4) + AutoBackup, CsvExporter, Seeder
├── reminder/   generic reminders (AlarmManager), boot re-arm
├── security/   KeystoreCipher, DbKeyManager, SecurePrefs, PinManager, BackupCrypto, BackupKeyStore, AppLock
└── ui/         Activities, tab Fragments, Form/Cards builders, chart views (ui/widget)
```

## Tests

```bash
./gradlew testDebugUnitTest            # JVM: domain rules, upgrades, review regressions
./gradlew connectedDebugAndroidTest    # on an EMULATOR only: repository, backups, migrations
```

Nothing has been compiled or run yet; the first build is the first compile.

## Database schema

The database is at **schema 5**. Every upgrade step only adds (see `data/AppDatabase.java` and
`docs/DESIGN.md` §8). Room exports schema snapshots to `app/schemas/`: `1.json` and `2.json` are
committed, and the first build generates `5.json`. Commit it. There is no `3.json` or `4.json`:
2→3, 3→4 and 4→5 are hand-written migrations. Never use a destructive migration fallback.
