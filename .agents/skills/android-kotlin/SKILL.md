---
name: android-kotlin
description: Build Smriti Android app in Kotlin. Use for Gradle, Compose/Views, permissions, WorkManager, Room/SQLite, APK/CI.
---
# Android Kotlin (Smriti)
- Kotlin, minSdk per build.gradle.kts; Views scaffold now, Compose only when planned in docs/DESIGN.md.
- No secrets/api_id in repo; local.properties only, gitignored.
- Verify with CI assembleDebug; report exact commit + CI result, never claim green unverified.
- Low-RAM device target (Oppo A1k): paged lists, thumbnail cache limits, no full-bitmap loads.
