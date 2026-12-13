[简体中文](README.md) | English

# New-API Ops

An Android client for [New-API](https://github.com/QuantumNous/new-api). Check usage and logs on your phone and manage channels, tokens and site settings

**Who it's for**: people who run their own New-API instance and its admins, and regular users who want to check their own usage and tokens on the go

## Screenshots

<table>
  <tr>
    <td width="25%"><img src="docs/images/01-home.png" alt="Overview"></td>
    <td width="25%"><img src="docs/images/02-logs.png" alt="Logs"></td>
    <td width="25%"><img src="docs/images/03-log-detail.png" alt="Log detail"></td>
    <td width="25%"><img src="docs/images/04-channels.png" alt="Channels"></td>
  </tr>
</table>

## Features

- **Overview**: spend, requests, tokens, success rate and live RPM/TPM for the last hour, day, 7 days, 30 days or a custom range, with a trend chart and per-model spend
- **Logs**: the search box tells on its own whether you typed a model, token, channel or Request ID; filter by type and time range. The detail view shows model prices, time to first token, whether the request was streamed, and the request ID
- **Channels**: filter by group and status, test one channel or many, enable, disable and change groups in bulk. When editing a channel, you can fetch the upstream model list and pick the models to add
- **Tokens and admin**: manage tokens and copy them in bulk. Admins can also manage users, redemption codes, groups, model pricing and system settings. Check-in, two-factor authentication and device sessions are also available
- **Multiple sites**: add several New-API sites and switch between them, light and dark themes

## Installation

### Download the APK

Get the latest APK from [Releases](https://github.com/dahetaoa/newapi-ops/releases). Requires Android 8.0 or later

### Build from source

Requires JDK 17 and the Android SDK (compileSdk 36)

```bash
git clone https://github.com/dahetaoa/newapi-ops.git
cd newapi-ops
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`

For a signed release build, create `keystore.properties` in the project root, then run `./gradlew assembleRelease`

```properties
storeFile=release.keystore
storePassword=your-password
keyAlias=your-alias
keyPassword=your-password
```

## Usage

- Open the app and enter your site address, for example `https://api.example.com`, then sign in with your New-API username and password. If two-factor authentication is on, the app asks for the code
- Requires New-API v1.0.0-rc.52 or later
- The app's interface is in Chinese
- Admin accounts also see channels, users, redemption codes, groups, model pricing and system settings. Regular users see only their own usage, logs and tokens
- To add or switch sites, go to "我的" (Me)

## Project layout

```
app/src/main/java/com/newapi/ops/
├── data/        network calls, site and sign-in storage, preferences
├── ui/          screens and shared components, one folder per feature
│   ├── home/    overview
│   ├── logs/    logs
│   ├── channels/channels
│   ├── tokens/  tokens
│   ├── admin/   users, redemption codes, groups, model pricing, system settings
│   └── me/      profile, account security, site switching
└── util/        formatting and conversions
app/src/test/    unit tests
docs/            architecture notes, API notes and screenshots
design-demos/    UI prototypes
```

## License

[AGPL-3.0](LICENSE)
