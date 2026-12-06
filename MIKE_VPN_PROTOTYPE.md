# Mike VPN Android prototype (2.3.16)

This is a GPL-3.0 fork/prototype based on the official [v2rayNG 2.3.15](https://github.com/2dust/v2rayNG) source tag (`57907cf354d9769200ed4717b4430d605abe0952`) and its pinned submodules. The upstream license and notices are retained. The app package is `com.mikevpn.prototype`; it does not replace the upstream v2rayNG package.

## What this prototype adds

- An explicit **Download public VLESS nodes** action that fetches the project's schema-v3 JSON index over HTTPS:
  `https://raw.githubusercontent.com/ujujkm337/mike-vpn-vless-index/main/vless_feed/public/nodes.json`
- A bounded parser (5 MiB response, at most 1,000 entries, VLESS URI parser validation, endpoint deduplication, and rejection of `insecure=1`) that stores valid profiles in a separate **Mike VPN — public VLESS index** group. Downloading the list does **not** connect to a node or change the selected server.
- A **Check and select a backup** action. It runs full outbound-delay tests for up to the first 16 other profiles using the Android Xray core on the phone. After a failed real connection test on the active profile, the same bounded backup search is attempted automatically. If a tested candidate succeeds, the lowest-delay candidate is selected; a running tunnel is restarted through the existing service control path. If the user changes the selected profile while tests run, the prototype does not overwrite that choice.

The tests execute on the Android device and its current network. They are not GitHub-runner TCP checks. A passing test is only a point-in-time reachability result; it is not a security certification or a promise of future availability.

## Important trust and privacy warning

The public index contains third-party VLESS endpoints and credentials. The feed maintainer verifies record shape and source discovery, not server ownership, logging, privacy, safety, or uptime. A node operator may observe connection metadata and any traffic that is not protected end-to-end by the destination's own encryption. Do not use public nodes for banking, sensitive accounts, or confidential data unless you independently trust the operator. The app asks for consent before downloading the index, filters obvious malformed entries, and does not claim that remaining nodes are safe.

## Build

Use Android Studio or the included Gradle wrapper with JDK 21, Android SDK platform/build-tools 37, and Android NDK `30.0.16248370`.

1. Build the native HEV tunnel libraries from the repository root with `NDK_HOME` pointing to the installed NDK:
   ```bash
   ./compile-hevtun.sh
   cp -r libs V2rayNG/app/
   ```
2. Fetch the `libv2ray.aar` release matching the pinned `AndroidLibXrayLite` submodule tag into `V2rayNG/app/libs/` (the upstream build workflow does this automatically).
3. From `V2rayNG/`, run:
   ```bash
   ./gradlew :app:testPlaystoreDebugUnitTest :app:assemblePlaystoreDebug
   ```

The unit tests cover schema validation, URI filtering/deduplication, and bounded backup-candidate selection. The Play Store debug APKs were built locally; all 129 JVM unit tests passed (0 failures, 0 errors, 0 skipped), including all 4 `MikeNodeIndexManagerTest` cases. APKs use Android's debug signing key, not a production/release key, and are intended for prototype installation/testing only. Granting Android's `VpnService` permission remains a user-controlled OS prompt. A user-reported end-to-end test on Samsung Galaxy S20 Ultra (Android 13, mobile data) passed: 267 entries shown, 16 backup candidates tested, one selected, VPN restarted, and ordinary traffic worked afterwards. This is a point-in-time result for that device/network, not a security or availability guarantee for public nodes; see [MIKE_VPN_DEVICE_TEST_RESULTS.md](MIKE_VPN_DEVICE_TEST_RESULTS.md) and the [device checklist](MIKE_VPN_DEVICE_TEST_RU.md). GitHub Actions run [47613632223](https://github.com/ujujkm337/mike-vpn-android-prototype/actions/runs/47613632223) succeeded on retry (attempt 2) and uploaded the debug APK artifact `mike-vpn-prototype-2.3.16-debug` with 14-day retention. The initial attempt failed during Kotlin plugin resolution; the retry passed without source changes.

## Scope and limitations

- Version: `2.3.16` (base versionCode `756`; ABI split APKs use the upstream split-code scheme, e.g. `4,000,756`), based on stable upstream `2.3.15` plus this prototype patch.
- Minimum Android API: 24.
- The public index group is refreshed manually; no silent background download is performed.
- Automatic failover is triggered by a failed **manual real connection test** while the app is open, not by a continuous background health monitor. It checks at most 16 candidates to bound data, CPU, and battery use.
- The prototype has no app-update feed configured. Do not install an upstream APK over this fork; it uses a different app ID/signing identity.
