<div align="center">
  <img src="docs/images/icon.webp" alt="FitBit AirV mint-green V with a pulse line" width="88">
  <h1>FitBit AirV</h1>
  <p>Selected Android notifications, felt on your Fitbit Air.</p>
  <p><a href="https://github.com/error0327/FitBit-AirV/releases/latest"><strong>Download the latest APK</strong></a></p>
</div>

FitBit AirV is an independent Android companion for the screenless Fitbit Air. Choose which apps can make your band buzz while Google Health continues to handle pairing, health sync, alarms, and tracker settings.

**[Version 0.4.7](https://github.com/error0327/FitBit-AirV/releases/tag/v0.4.7)** restores the relay notification after a swipe and retries the background service if it stops unexpectedly.

<table align="center">
  <tr>
    <th>Choose Off, 1× or 10×</th>
    <th>Test vibrations</th>
    <th>Review active notifications</th>
  </tr>
  <tr>
    <td><a href="docs/images/allowlist.png"><img src="docs/images/allowlist.png" alt="Personal and Work tabs with Gmail set to 1×, Messaging to 10× and Camera to Off" width="230"></a></td>
    <td><a href="docs/images/background-settings.png"><img src="docs/images/background-settings.png" alt="Settings with High strength vibration tests and notification access granted" width="230"></a></td>
    <td><a href="docs/images/active-now.png"><img src="docs/images/active-now.png" alt="Combined Personal and Work view showing one active Android System notification in Personal" width="230"></a></td>
  </tr>
</table>

These screens show FitBit AirV on an Android emulator. The vibration tests become available when you pair a Fitbit Air.

## Get started

You need Android **12L (API 32) or later**, Bluetooth, and **one Fitbit Air** already paired to that phone in Google Health.

1. Download the signed APK from [GitHub Releases](https://github.com/error0327/FitBit-AirV/releases/latest) and open it on Android.
2. Open FitBit AirV and allow **Nearby devices**.
3. In the setup popup or **Settings**, enable **Notification access**. If Android restricts listener access for a sideloaded app, open FitBit AirV's Android **App info** and check the overflow menu for **Allow restricted settings**.
4. For more reliable screen-off alerts, tap **Allow background use** and review Android’s battery exemption prompt. This may increase battery use. If Settings reports restricted background use, tap **Open App info** and choose **Battery → Unrestricted** where available. **Show relay status notification** is optional.
5. In **Settings**, tap **Test 1 vibration** to check the band. Return to **Personal** or **Work** and tap **Off**, **1×** or **10×** beside each app. Both profiles keep relaying when you switch tabs.

Newly enabled apps move to the top of the list. Switching between **1×** and **10×** keeps an enabled app in place. Apps set to **Off** follow in alphabetical order. Search by name or package.

**Show active notifications** opens a combined list for both profiles. Each row shows the profile and number of current notifications. Change the vibration mode for either copy independently.

## Important apps

- **Off** skips alerts. New apps start here.
- **1× (Normal)** sends one vibration.
- **10× (Important)** requests 10 vibrations with 700 ms gaps. In **Settings**, use **Test 10 vibrations** to try the pattern on a paired Fitbit Air and **Stop preview** to end it.

Both modes and their Settings tests use **High** strength and leave the Fitbit on High. Returning to Low can trigger another pulse. This setting also affects other Fitbit vibrations. If you choose Low in Google Health, the next 1× or 10× alert or test sets it back to High. Incoming calls use the band’s current strength.

Posts that overlap from the same important app and profile share one sequence. Dismiss the last notification to stop the sequence early. Changing the app to Normal or Off also stops it. Calls take priority over important alerts, which take priority over normal alerts. The band may deliver fewer than ten pulses if interrupted or unavailable.

Normal and Important apps can be enabled together. For example, personal Gmail can vibrate once while work Gmail vibrates ten times. While an important alert plays, each Normal app keeps its own pending alert. Multiple notifications from the same app and profile can share one vibration.

AirV runs in your personal profile. Choose each **Work** copy separately, even if the same package is installed in both profiles. Work apps start Off and the Personal tab’s **Allow all** leaves them unchanged. Work notification delivery depends on Android and the organization's [cross-profile notification policy](https://developer.android.com/reference/android/app/admin/DevicePolicyManager#setPermittedCrossProfileNotificationListeners(android.content.ComponentName,%20java.util.List)).

For incoming calls from an allowed app, the band pulses repeatedly while Android reports the call as ringing. The pulses stop when the call notification changes to an ongoing call or is removed. The repeated alert depends on how the phone or calling app reports incoming calls.

The allowlist starts empty. **Allow all · 1 vibration** switches Off apps to Normal in the selected profile. Important apps keep their ten vibrations. When all apps are enabled, the button becomes **Disable all**, which turns off both Normal and Important apps in that profile. Both actions cover the full profile even during a search. To pause alerts without losing your selections, turn off **Relay notifications**.

## Background alerts

With **Relay notifications**, notification access and Nearby devices enabled, AirV runs a Bluetooth foreground service. If you swipe away the status notification, AirV posts it again while the relay is on.

<img src="docs/images/relay-status.png" alt="FitBit AirV status notification showing Listening for selected notifications" width="430">

- To hide the notification and keep alerts running, turn off the **Relay status** channel in Android notification settings.
- To pause alerts, turn off **Relay notifications** in AirV. This stops the service and reconnect attempts. The listener may remain connected for **Show active notifications**.

AirV tries to reconnect if Android disconnects the notification listener. It also retries the background service if the service stops while the listener is still connected. After a restart or app update, AirV tries to resume automatically.

Check **Settings** for **Listener connected** and **Service running**. These indicate Android monitoring status. Use **Test 1 vibration** to check the separate connection to your band. If you force-stop AirV, open it again. Device-specific power restrictions and Bluetooth availability can still interrupt delivery.

## How it works

- FitBit AirV checks the source app, Android profile and basic notification flags. Notification text stays unread. The APK has no internet permission, and your allowlist stays on your phone.
- The app sends 1× and 10× alerts over Bluetooth at High strength. For a single pulse, it reads back the intensity to check the change.
- The tracker shares its connection with Google Health. FitBit AirV waits for a quiet period and can skip an alert if the tracker is busy or unavailable. Notification bursts can be combined, and stale requests expire.

Keep vibration enabled on the tracker. If a test fails while Google Health is syncing, retry once the sync finishes. The first public release was built and tested on an emulator. Phone and tracker combinations beyond the development setup are still unverified.

## Build

Use JDK 17 and Android SDK 36. On Windows:

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug
```

On macOS or Linux:

```sh
./gradlew :app:assembleDebug :app:lintDebug
```

The debug APK is at `app/build/outputs/apk/debug/FitBit AirV.apk`. If you already have a development build, record your app choices before uninstalling it and installing the separately signed public APK.

## Credits

- Android Bluetooth transport and native libraries from [fitbit-air at 05273a3](https://github.com/ThoreKoritzius/fitbit-air/tree/05273a39f5c480a5dc45700f39f80e00cc48c2c5). Android channel shims adapted from [Air Signals at 2ddaa52](https://github.com/yashsharan0805/air-signals/tree/2ddaa5210362cca3e092b6c51e94eba4fa65ef07).
- The Obsidian tracker image comes from the [Google Store](https://store.google.com/us/config/google_fitbit_air?hl=en-US).
- Third-party licenses and notices are [included in the source and APK](app/src/main/assets/licenses).

FitBit AirV is an independent project. Fitbit and Google Health are names of Google products.
