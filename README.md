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
├── domain/     pure Java money logic: Money, Ledger, CycleCalculator, CycleStats,
│               BudgetProgress, Recurrence, InterestCalculator
├── data/       Room entities + DAO, SQLCipher database, Snapshot (in-memory view),
│               Repository (all writes), MaintenanceRunner (schedules + rollover),
│               BackupManager (JSON), CsvExporter, Seeder (default categories)
├── security/   KeystoreCipher, DbKeyManager, SecurePrefs, PinManager, BackupCrypto, AppLock
└── ui/         Activities, tab Fragments, Form/Cards builders, chart views (ui/widget)
```

Room schema snapshots are exported to `app/schemas/` (needed for future migrations).
