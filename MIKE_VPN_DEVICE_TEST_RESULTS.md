# On-device test report — Mike VPN prototype

Status: end-to-end device test reported by the user on 2026-12-05. The build environment cannot independently observe the phone; results are recorded as user-reported.

## Environment and outcome

- Device: Samsung Galaxy S20 Ultra
- Android: 13
- Network: mobile data
- Build: the universal debug APK distributed in this conversation (`2.3.16`, inferred from the test context)
- The app showed 267 VLESS entries/profiles.
- The backup check tested 16 candidates; one passed.
- The app selected the working candidate and restarted the VPN, as confirmed by the user.
- The user confirmed ordinary internet traffic worked through the VPN after switching.

This is a successful point-in-time tunnel and failover validation on this device/network combination. It does not establish that other public nodes are safe, private, stable, or available later. Do not record or share any VLESS URI, UUID, IP address, or other node credential in this report.
