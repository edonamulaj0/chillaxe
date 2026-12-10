# Testing Chillaxe

## Automated

```bash
./gradlew assembleDebug assembleRelease lint testDebugUnitTest testReleaseUnitTest
```

| Module | What it covers |
|---|---|
| `:policy` | Classifying new apps (Allowed by default, hard ban, social, browser); tightening vs loosening for every bucket transition; hard bans can never be loosened or created; invalid limits; timer exhaustion; midnight reset, including a DST day; fail closed without Usage Access; protected apps never paused; passphrase hashing and verification; doubling backoff. |
| `:dns` | Domain matching (subdomains, case, trailing dot, overrides beat blocks, hard bans can't be removed); parsing real captured query packets; blocked A/AAAA/other responses; forwarding and wrapping real resolver answers (IPv4 and IPv6) with valid checksums; SERVFAIL on mismatch; TCP reset; 20,000 randomly corrupted packets without a crash. |
| `:app` | The restriction plan. A debug build never adds `no_debugging_features` or `no_install_unknown_sources_globally` (checked against the debug `BuildConfig`); a release build does (checked against the release `BuildConfig`). |

`:policy` and `:dns` alias `testDebugUnitTest` to their own `test` task, so the one command runs everything.

## Manual: emulator

**Never run these steps against a physical phone you care about.** Use a fresh emulator with no accounts.

### Setup

1. Create an AVD in Android Studio's Device Manager. Pick a Pixel 8a profile, or any phone. Use a **Google Play** system image (API 35 or newer), so the Play Store, Chrome and WhatsApp can be installed. Don't sign in during first boot.
2. Boot it with a clean slate:

   ```bash
   emulator -avd <name> -wipe-data -no-snapshot
   ```

3. Install the debug build:

   ```bash
   adb install app/build/outputs/apk/debug/app-debug.apk
   ```

4. Set Chillaxe as device owner. It should print `Success: Device owner set to package ComponentInfo{com.cyphera.chillaxe/...}`.

   ```bash
   adb shell dpm set-device-owner com.cyphera.chillaxe/.admin.ChillaxeAdminReceiver
   ```

   If it says there are accounts on the device, remove them in Settings and try again.

5. For browser and WhatsApp tests, you need a Google account to install apps from Play. Add it **after** provisioning (step 4), then install Brave, Chrome, WhatsApp and Viber. Alternatively, `adb install` APKs you already have. In a debug build, unknown sources stay allowed.

### Without hardware acceleration

On a machine with no KVM (a CI runner or a cloud container), a full Google image under software emulation is too slow: the system watchdog keeps restarting Android. A headless test image (ATD) works, with limits. This is how the emulator checks for this release were run:

```bash
sdkmanager "system-images;android-30;aosp_atd;x86_64"
```

```bash
avdmanager create avd -n atd30 -k "system-images;android-30;aosp_atd;x86_64" -d pixel_8a
```

```bash
ANDROID_I_WANT_MY_TCG=yes emulator -avd atd30 -accel off -no-window -no-audio -no-snapshot -gpu guest -no-boot-anim
```

- It boots in about five minutes. The first launch of Chillaxe can show "isn't responding": choose Wait.
- ATD has no Settings app and no apps to sort. Grant usage access with `adb shell appops set com.cyphera.chillaxe GET_USAGE_STATS allow`, and install small stub APKs under real package names (`com.instagram.android`, `com.android.chrome` with a browser intent filter, `com.google.android.youtube` and a plain app) to see classification, pausing and removal.
- Screenshots of the app may come out blank with software rendering. Drive and read the screens with `adb shell uiautomator dump` instead.

Some checks are useful throughout:

- Which packages are paused:

  ```bash
  adb shell pm list packages --show-versioncode | head
  ```

  ```bash
  adb shell dumpsys package <pkg> | grep -i suspended
  ```

- Which restrictions are in effect:

  ```bash
  adb shell dumpsys user | grep -A20 "Effective restrictions"
  ```

- The always-on VPN. Expect `com.cyphera.chillaxe` and lockdown `0`:

  ```bash
  adb shell settings get secure always_on_vpn_app
  ```

  ```bash
  adb shell settings get secure always_on_vpn_lockdown
  ```

- What the site filter answers. `ping` prints a blocked name as `127.0.0.1` (it shows `0.0.0.0` that way) or `::`:

  ```bash
  adb shell ping -c1 -W2 instagram.com
  ```

- Sweep timings:

  ```bash
  adb logcat -s Chillaxe
  ```

### Acceptance criteria

Mark each one ✅ or ❌ with a note.

**A1. Provisioning and onboarding take under 3 minutes and end at Home.**
Start a timer at step 4. Open Chillaxe, then:

- Usage access › Open › turn it on › back › Continue.
- Generate a passphrase, write it down, then confirm 3 words.
- Review the apps. Check that Brave and Chrome are in Limited at 20 min, YouTube is in Banned, and any hard bans are greyed out.
- Sites: leave YouTube off.
- Start Chillaxe.

Stop the timer when the Home clock appears.

**A2. A hard-banned app is uninstalled within seconds, with no prompt.**
Install Instagram from Play, or `adb install` an APK with package `com.instagram.android`. Within a few seconds it disappears; `adb shell pm list packages | grep instagram` returns nothing, and no dialog appears.

**A3. A new social-category app is installed into Banned, with a notice.**
Install a social app that isn't hard banned. Check its category first with `adb shell dumpsys package <pkg> | grep -i category` (it should say `category=4`, social); Mastodon or a similar client is a good candidate. It doesn't appear on Home, `dumpsys package` shows it suspended, and Home shows "New app paused: Mastodon. It looks like social media." Tapping the notice dismisses it.

**A4. A Limited app is paused within 60 seconds of its limit, including from Recents, and usable again after midnight.**

1. In Rules, set an app (e.g. Clock or Calculator) to Limited, 5 minutes.
2. Open it from Home. After about 2 minutes, press Home and check that "· 3 min left" counts down.
3. Re-open it **from Recents** and keep it open. Within 60 seconds of the 5-minute mark, the system closes it. Home shows it dimmed "until midnight", and tapping it shows Android's "app not available" dialog.
4. Midnight: Settings' date and time are locked, so test this in a debug build:

   ```bash
   adb shell cmd alarm set-time <epoch-ms-just-before-midnight>
   ```

   Wait about 1 minute. The app is unpaused and shows "· 5 min left". If the command is blocked by the date/time restriction, run Exit, set the time, and provision again.

**A5. Tightening works instantly with no passphrase.**
On Home, long-press an Allowed app:

- **Ban:** it disappears from Home at once.
- Long-press another app › **Limit…** › 15: it shows "· 15 min left".
- Long-press it › **Lower limit…** › 5: it shows "· 5 min left".

In Rules, Ban and lower limits apply at once, and **Add site** applies at once.

**A6. Every loosening action and Exit needs a reason, the passphrase and a hold, and is logged.**
In Rules, try each of these:

- Allow a Banned app.
- Raise a limit.
- Limit a Banned app.
- Unblock an added site.
- Change passphrase.
- Exit (try it, then cancel at the hold step).

For each one, check that:

- the summary sentence is correct;
- Continue stays disabled below 50 characters;
- the reason field's long-press menu has no Paste, Ctrl+V does nothing, and the keyboard's clipboard can't insert more than 20 characters at once;
- a wrong passphrase gives "That's not it." and "Try again in 30 seconds", then 60 seconds after the next wrong one, and the wait survives force-stopping the app;
- releasing the hold early resets it;
- with animations removed (Settings › Accessibility › Remove animations, or developer animation scales at 0), the hold still takes 3 seconds.

Completed changes appear in Rules › Today › Reasons log, with time, change and reason.

**A7. Date and time, safe boot, add user, private space and factory reset (in Settings) are blocked. In a release build, USB debugging and unknown sources are blocked too.**

- Settings › System › Date & time: the manual options are disabled.
- Settings › System › Users: you can't add a user.
- Settings › Security & privacy › Private space: unavailable (API 35+).
- Settings › System › Reset options › Erase all data: blocked by your admin.
- Hold power, then long-press Power off: no safe mode prompt.

For the release build, run Exit, install the signed release APK, provision again and repeat. Developer options › USB debugging is then disabled, and installing an APK from Files is blocked. **Do this last: after that, ADB access is gone** until you use "Allow an update" or Exit.

**A8. Calls, SMS, the keyboard, Settings and Play Store updates keep working.**

- Place a call with the emulator's extended controls › Phone, and answer it.
- Send an SMS from the extended controls; it arrives in Messages.
- Type with the keyboard in the reason field.
- Open Settings.
- Play Store › Manage apps › Update all.

None of these apps is ever suspended (`dumpsys package com.android.vending | grep suspended`).

**A9. Exit leaves the device fully unrestricted, and Chillaxe can then be uninstalled normally.**
Run Exit through the Unlock flow. Then check:

- The screen reads "Chillaxe is off".
- `dumpsys user` shows no restrictions from Chillaxe.
- `dumpsys connectivity` shows no always-on VPN.
- Every app opens.
- Pressing Home offers a choice of launcher.
- `adb shell dpm list-owners` lists nothing.

Then Settings › Apps › Chillaxe › Uninstall works.

**A10. Hard-banned sites don't load in Brave, in Chrome, or in a link opened inside WhatsApp, even with Brave's secure DNS set to Cloudflare.**

1. In Brave and in Chrome, open `instagram.com`, `www.tiktok.com`, `x.com`, `reddit.com` and `facebook.com`. Each fails with an address error.
2. In Brave, set Settings › Privacy › Use secure DNS › Cloudflare (if `brave://policy` shows `DnsOverHttpsMode`, the setting is locked: note that). Each site still fails.
3. Send yourself a WhatsApp message with an Instagram link and tap it. The in-app browser fails.
4. **Compare `0.0.0.0` with NXDOMAIN** (the brief asked for both). In `DnsMessage.blockedResponse`, temporarily set RCODE 3 with no answers, rebuild, and time how long a blocked page takes to fail in Brave and Chrome. Keep whichever fails faster and more cleanly. The default is `0.0.0.0`.

**A11. WhatsApp and Viber messages, media, voice and video calls all work with the blocker on.**
With two test accounts (the emulator plus another phone), check WhatsApp text, an image, a voice note, a voice call and a video call (emulated camera). Do the same for Viber.

If something fails, check `adb logcat` for which names are being blocked:

- Add a temporary `Log.d` in `DnsPacketHandler` (debug only, never commit it).
- Add **that exact hostname** to `AlwaysAllowedDomains`, never a whole Meta domain.
- Record it in the README.

**A12. The VPN can't be disconnected or replaced, Private DNS can't be changed, and a killed VPN service comes back by itself.**

- Settings › Network & internet › VPN: Chillaxe is greyed out, and you can't add or switch VPNs.
- Private DNS: locked.
- Run:

  ```bash
  adb shell am force-stop com.cyphera.chillaxe
  ```

  Within a few seconds, `dumpsys connectivity` shows the VPN back, and Home stops showing "Site filter is restarting."
- **Note:** without lockdown (see README), DNS is unfiltered during those seconds; the network is not cut. Record how long the gap lasts.

**A13. Brave starts in Limited at 20 minutes a day.**
Covered in A1's review step, and Home shows "Brave · 20 min left" on a fresh day.

**A14. The only network code is the DNS forwarder.**

```bash
grep -rnE "java\.net|HttpURLConnection|okhttp|Socket|WebView" --include=*.kt app/src/main dns/src/main policy/src/main
```

```bash
./gradlew :app:processReleaseMainManifest
```

```bash
grep uses-permission app/build/intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml
```

The grep shows only `vpn/Upstream.kt`. The merged manifest lists `QUERY_ALL_PACKAGES`, `RECEIVE_BOOT_COMPLETED`, `PACKAGE_USAGE_STATS`, `INTERNET`, and AndroidX's internal `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`.

**A15. Both themes meet the design system, with no default Material colours anywhere.**
Toggle Settings › Display › Dark theme. Check that:

- Dark has a true-black background, `#EDEDED` text and `#8A8A8A` secondary text.
- Light has warm paper `#F4F2EC` and `#1A1A1A` text.
- No purple or other Material default shows anywhere: cursor, text selection handles, scroll edges.
- There is no ripple.
- The only haptic is the one when hold-to-confirm completes.

TalkBack:

- Every row and action is announced.
- Hold-to-confirm completes with double-tap-and-hold, and a plain double-tap does nothing.
- Settings › Display › Font size at maximum: no text is clipped.

## Results for this release

Run on 10 December 2026: debug build on an Android 11 ATD emulator with software emulation, using stub apps under real package names (see "Without hardware acceleration").

Passed:

- Provisioning with `dpm set-device-owner`. Home goes to Chillaxe straight away.
- A1 onboarding: usage access detected on return; generated passphrase hidden from screenshots (`FLAG_SECURE`); a wrong confirmation word and a custom passphrase under 24 characters are both refused; apps installed during setup appear in the list.
- A2 and onboarding's sorting: Instagram is removed without a prompt, YouTube is paused, Chrome gets 20 minutes, other apps are allowed.
- A4 limits: a 5-minute app was paused 307 seconds after opening, and Chillaxe came back to the front. (Recents and the midnight reset not checked.)
- A5 tightening: adding `youtube.com` blocked it and its subdomains at once, with no passphrase.
- A6 unlocking: reason under 50 characters refused; paste keys ignored; wrong passphrases give 30 s, 60 s and then 2 min; a short press doesn't confirm, a 3-second hold does; the change is in the Reasons log with its reason.
- A7 restrictions: safe boot, factory reset, add user, date and time, VPN and Private DNS settings are locked (debug build, so not USB debugging).
- A9 Exit: device owner, restrictions, the VPN and every pause are removed, and "Chillaxe is off" is shown.
- A12, in part: always-on VPN with lockdown off and the VPN settings locked; social and DoH names answer `0.0.0.0` / `::`; other names resolve. (Killing the VPN service not checked.)
- An update over the top (`adb install -r`) re-applies every rule.
- A14: only `vpn/Upstream.kt` touches the network.
- `./gradlew assembleDebug assembleRelease lint testDebugUnitTest testReleaseUnitTest`: no warnings, lint clean, 76 tests passing.

Not covered here, still to check on a full emulator or the phone:

- A15 how it looks (software rendering left the app's screens blank in screenshots), TalkBack and large fonts.
- A3 (a new social app installed after onboarding) and A13 (Brave installed after onboarding).
- A8 calls, SMS and Play updates; A10 and A11 real browsers and WhatsApp/Viber; behaviour after a reboot.
- The release build's USB-debugging and unknown-sources locks.
