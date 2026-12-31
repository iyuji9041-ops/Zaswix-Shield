# Zaswix Shield

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
![Platform](https://img.shields.io/badge/Platform-Android_7.0+_(API_24+)-3DDC84)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4.21-7F52FF)
![Compose](https://img.shields.io/badge/Jetpack_Compose-Material_3-4285F4)

**Zaswix Shield** (`com.zaswix.shield`) is a system-level **mobile & Wi-Fi data usage monitor** with a **rootless local `VpnService` firewall** and automatic daily quota cutoff — built with Kotlin and Jetpack Compose.

## Features
- **Rootless Local Firewall**: Uses Android's `VpnService` (`LocalFirewallVpnService`) to block or allow per-app internet access without root.
- **Mobile & Wi-Fi Usage Monitoring**: Tracks live cellular generation (e.g. 4G/5G), network labels, session usage, and per-app traffic statistics.
- **Automatic Daily Quota Cutoff**: Background `QuotaCheckWorker` monitors usage limits and notifies/enforces cutoffs automatically.
- **Boot & Network Receivers**: Restores monitoring on reboot (`BootCompletedReceiver`) and adapts to connectivity changes (`NetworkChangeReceiver`).
- **Theme Studio**: Built-in customizable theme sheet (`ThemeStudioSheet`) with curated fonts (`Inter`, `Space Grotesk`, `JetBrains Mono`).
- **Unit & Robolectric Tests**: Includes `NetworkUsageTrackerTest` and `ShieldThemesTest`.

## Project Structure
```text
Zaswix-Shield/
├── .github/workflows/
│   └── build.yml                         # CI build workflow
├── app/
│   ├── build.gradle.kts                  # applicationId com.zaswix.shield, minSdk 24, targetSdk 36, v1.1.0
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml       # VPN, usage stats, network, boot & notification permissions
│       │   ├── java/com/zaswix/shield/
│       │   │   ├── MainActivity.kt       # App entry point
│       │   │   ├── data/
│       │   │   │   ├── firewall/         # FirewallStateStore.kt
│       │   │   │   ├── network/          # CellularGenerationMonitor, NetworkUsageTracker, NetworkSessionStore, LabelResolver
│       │   │   │   └── stats/            # NetworkStatsRepository, AppIconCache, UsageModels
│       │   │   ├── receiver/             # BootCompletedReceiver, NetworkChangeReceiver
│       │   │   ├── service/              # LocalFirewallVpnService, FirewallNotificationHelper
│       │   │   ├── worker/               # QuotaCheckWorker (periodic quota enforcement)
│       │   │   └── ui/
│       │   │       ├── NetGuardApp.kt    # Navigation & root UI
│       │   │       ├── NetGuardViewModel.kt
│       │   │       ├── components/       # AppDetailCard, AppIconImage, ThemeStudioSheet
│       │   │       ├── screens/          # DashboardScreen, AppsControlScreen, PermissionsOnboardingSheet
│       │   │       └── theme/            # Color, Theme, Type
│       │   └── res/                      # Fonts, icons, drawables & network_security_config.xml
│       └── test/java/com/zaswix/shield/  # Unit & Robolectric tests
├── gradle/libs.versions.toml             # AGP 9.1.1, Kotlin 2.4.21, Compose BOM
├── build.gradle.kts
└── settings.gradle.kts
```

## Permissions Used
- `BIND_VPN_SERVICE` — enables the local, on-device firewall (no external VPN server).
- `PACKAGE_USAGE_STATS` — reads per-app data usage statistics.
- `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `READ_PHONE_STATE` — detects active Wi-Fi/cellular network type.
- `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION` — required by Android to read Wi-Fi network labels/SSID.
- `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED` — persistent monitoring & boot recovery.

## Build & Run
**Prerequisites:** Android Studio, JDK 11+, Android SDK 36

```bash
git clone https://github.com/iyuji9041-ops/Zaswix-Shield.git
cd Zaswix-Shield
./gradlew testDebugUnitTest assembleDebug
```
On first launch, follow the built-in **Permissions Onboarding Sheet** to grant Usage Access, Notifications, and VPN permission.

## Forking & Contributing
1. **Fork** the repo.
2. Create a branch: `git checkout -b feature/my-feature`
3. Key modules to explore:
   - Firewall engine → `service/LocalFirewallVpnService.kt`
   - Usage tracking → `data/network/` & `data/stats/`
   - Quota worker → `worker/QuotaCheckWorker.kt`
   - Screens & themes → `ui/screens/` & `ui/components/ThemeStudioSheet.kt`
4. Run `./gradlew testDebugUnitTest` before opening a PR.

## License & Credit
Licensed under the [GNU General Public License v3.0](LICENSE) — © 2026 **Zaswix (iyuji9041-ops)**.  
Any modified or forked distribution must remain open-source under GPL-3.0 and preserve attribution.
