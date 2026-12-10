# Chillaxe

Chillaxe turns an Android phone (first target: Pixel 8a) into a calm tool. It allows only the apps you chose, puts daily time limits on a few, and permanently blocks social media: both the apps and the websites, in every browser and in-app browser.

It runs as the phone's **device owner** and **home screen**, so its rules can't be undone with a settings toggle. Making rules stricter is instant. Making them looser needs a written reason, your passphrase and a 3-second hold, and every loosening is written to a Reasons log.

It is a private app, installed as an APK, not distributed on Google Play. There is no account, no analytics and no backend. All data stays on the phone. The only network use is forwarding allowed DNS queries to 1.1.1.1 (or 8.8.8.8 as a fallback) for the site filter. Browsing history is never logged. Only a daily count of blocked requests is kept.

## What it does

| Bucket | Behaviour | Into it | Out of it |
|---|---|---|---|
| Allowed | Always usable, listed on Home | passphrase | instant |
| Limited | Usable until its daily limit runs out, then paused until local midnight | from Allowed instant; from Banned passphrase | to Banned instant; to Allowed or a higher limit passphrase |
| Banned | Paused (suspended) | instant | passphrase |
| Hard banned | Uninstalled at once | source code only | impossible in the app |

- **Hard-banned apps** (Instagram, Threads, TikTok, Facebook, Snapchat, X, Reddit, Pinterest, Tumblr, BeReal, Bluesky, plus regional variants) are listed in [`policy/.../HardBans.kt`](policy/src/main/kotlin/com/cyphera/chillaxe/policy/HardBans.kt).
- **Hard-banned sites** are listed in [`dns/.../HardBanDomains.kt`](dns/src/main/kotlin/com/cyphera/chillaxe/dns/HardBanDomains.kt). The list includes each service's CDN and short-link domains.
- **New apps** are Allowed, with three exceptions. Hard bans are removed. Apps in Android's *social* category are paused, with a quiet notice. New browsers are Limited to 20 minutes (see Deviations).
- **Browsers** found during setup start Limited at 20 minutes a day. That includes Brave and Chrome.
- **Daily limits** are 5, 10, 15, 20, 30, 45, 60 or 90 minutes, and they reset at local midnight.
- **Protected apps** are never paused or removed: Chillaxe itself, the phone and SMS apps, every enabled keyboard, Settings, the Play Store and Play services, and the emergency apps.
- **Device restrictions:** safe boot, factory reset in Settings, adding users, work profiles or a private space, and changing the date and time are all blocked. So are changing the VPN and Private DNS. Release builds also block USB debugging and installs from unknown sources.

## Build

You need JDK 17 or newer, and the Android SDK with platform 37.2 and build tools 37.0.0. Put `sdk.dir=...` in `local.properties`, or set `ANDROID_HOME`.

```bash
./gradlew assembleDebug
```

The output is `app/build/outputs/apk/debug/app-debug.apk`. Debug builds never block USB debugging or unknown-source installs, so you can keep developing over ADB.

The full check:

```bash
./gradlew assembleDebug assembleRelease lint testDebugUnitTest
```

### Signed release

1. Create a keystore once, and keep it and its passwords safe. Updates must be signed with the same key.

   ```bash
   keytool -genkeypair -v -keystore chillaxe-release.jks -alias chillaxe -keyalg RSA -keysize 4096 -validity 10000
   ```

2. Create `keystore.properties` in the project root. It is ignored by git.

   ```properties
   storeFile=chillaxe-release.jks
   storePassword=...
   keyAlias=chillaxe
   keyPassword=...
   ```

3. Build:

   ```bash
   ./gradlew assembleRelease
   ```

The signed APK is `app/build/outputs/apk/release/app-release.apk`. Without `keystore.properties`, you get `app-release-unsigned.apk`.

## Provision a phone

**Before you start: back up the phone and have your passwords ready.** Provisioning needs a phone with no accounts.

1. **Remove every account**: Settings › Passwords, passkeys & accounts › remove each one. Also remove any other users, private space and cloned apps. Android only accepts a device owner when none of these exist. The simplest route is a fresh factory reset, then skipping account sign-in during setup.
2. Turn on USB debugging: Settings › About phone › tap *Build number* seven times, then System › Developer options › USB debugging.
3. Install the APK and set Chillaxe as device owner:

   ```bash
   adb install app-release.apk
   ```

   ```bash
   adb shell dpm set-device-owner com.cyphera.chillaxe/.admin.ChillaxeAdminReceiver
   ```

4. Open Chillaxe and go through setup: Usage Access, passphrase, buckets, sites, then **Start Chillaxe**.
5. Add your accounts back afterwards, from Settings.

Until Chillaxe is the device owner, it shows this command and a copy button. Nothing is enforced until setup is finished.

## The passphrase

- Setup offers an 8-word passphrase drawn from the bundled [EFF long wordlist](https://www.eff.org/dice) (CC BY 3.0 US, see `app/src/main/assets/NOTICE-eff-wordlist.txt`). You can also enter your own of at least 24 characters.
- It is shown once, with screenshots blocked. Write it on paper and keep it somewhere you don't carry.
- Only a salted PBKDF2-HMAC-SHA256 hash is stored: 210,000 iterations and a random 16-byte salt, compared in constant time.
- After a wrong entry you wait 30 seconds, and each further mistake doubles the wait, up to a 24-hour cap. The wait survives restarts.

## Exit

Exit is in Rules, at the bottom. Like every loosening, it needs a reason, the passphrase and a 3-second hold. It then:

1. stops enforcement and cancels the alarms;
2. clears every user restriction Chillaxe added;
3. removes the always-on VPN and stops the site filter;
4. unpauses every app and removes the browser policies;
5. clears the persistent home screen, the uninstall block and the support message;
6. deletes all of Chillaxe's data;
7. calls `clearDeviceOwnerApp`.

The phone is then fully unrestricted, and Chillaxe can be uninstalled like any app (Settings › Apps › Chillaxe). Choose another home app there too.

## Updating Chillaxe

A release build blocks USB debugging and unknown-source installs, so a new APK can't simply be installed. Use **Rules › Allow an update for 15 minutes**, which needs the passphrase. During that window, turn USB debugging on and run:

```bash
adb install -r app-release.apk
```

The update must be signed with the same key. The restrictions come back when the window closes.

## How it works

- **`:policy`** is pure Kotlin, with no Android imports. It holds the buckets, hard bans, new-app classification, tightening vs loosening for every transition, foreground-time maths, the midnight reset, passphrase hashing and the backoff. Given installed apps, rules and usage, `PolicyEngine` returns what to pause, unpause and uninstall, plus notices.
- **`:dns`** is pure Kotlin too. It parses and builds IPv4/IPv6 + UDP/TCP packets, parses and answers DNS, and matches domains.
- **`:app`** contains:
  - `DevicePolicy`, a thin, fully guarded adapter over `DevicePolicyManager`;
  - `Enforcer`, which runs the engine and applies its output;
  - Room for rules and logs, and DataStore for settings;
  - the Compose UI;
  - `DnsVpnService`.

**When the rules are re-checked:** a sweep re-reads everything and re-applies every policy. It runs:

- when a package is added or replaced (receiver registered in `Application.onCreate`);
- when the launcher resumes;
- on boot and when Chillaxe is updated;
- on an inexact 15-minute alarm and just after midnight.

Sweeps are idempotent, run one at a time off the main thread, and log how long they take.

### Daily timers and battery

Android has no callback for "an app came to the foreground", so something has to look. Chillaxe does the least work that still meets the 60-second target:

- **While the screen is on**, every 30 seconds it runs a light check. This reads today's usage events, keeps only the Limited apps, and pauses any that are out of time. It doesn't re-read the app list or re-apply device policies. With the screen off, nothing runs, and apps can't be in use anyway.
- **When a Limited app is in the foreground** with less than 30 seconds left, one extra check is scheduled for the moment it runs out.
- This covers apps opened from Recents or notifications, because it looks at actual foreground time, not at how the app was opened.
- **No extra foreground service, wake lock or exact alarm is needed.** The always-on VPN keeps Chillaxe's process alive, and the 15-minute alarm is the backstop.

**Fail closed:** if Usage Access is revoked, every Limited app counts as out of time and Home says so.

### Site filter

`DnsVpnService` is a VPN that only captures DNS:

- **What enters the tunnel:** the tunnel's DNS server is `10.111.222.1`. Only that address and a list of public DNS resolver IPs (Cloudflare, Google, Quad9, OpenDNS, AdGuard; IPv4 and IPv6) are routed into the tunnel. Everything else goes out normally.
- **Blocked names** get `0.0.0.0` / `::`. I chose this over NXDOMAIN because Chromium treats `0.0.0.0` as an invalid address and fails at once (`ERR_ADDRESS_INVALID`), with no fallback resolver attempts. I couldn't compare the two in Brave and Chrome here (there was no emulator), so `TESTING.md` includes that comparison. Other record types, such as HTTPS/SVCB, get an empty NOERROR answer.
- **Allowed queries** are forwarded to 1.1.1.1, then 8.8.8.8, over `protect()`ed sockets. If an answer comes back truncated, it is fetched again over TCP.
- **Browser secure DNS (DoH):** known DoH hostnames resolve to `0.0.0.0`, so browsers fall back to system DNS. TCP connections to the resolver IPs (443, 853) get an immediate reset, and QUIC to them is dropped. Brave or Chrome with secure DNS forced to Cloudflare therefore can't reach Cloudflare at all, and sites stop loading until secure DNS is set back to automatic or off.
- **Private DNS** is set to automatic, then locked. Other VPNs are blocked by `DISALLOW_CONFIG_VPN`.
- **Messaging stays allowed:** `whatsapp.com`, `whatsapp.net`, `wa.me`, `whatsapp.biz`, `viber.com` and `viber.io` beat every block. The filter checks only the name an app asks for, never where its answer points on to, so a WhatsApp hostname that points on to a Meta CDN host still resolves. No Meta domain needed an exception. If testing shows one is needed, add that exact hostname, never a whole domain, to `AlwaysAllowedDomains` and note it here.
- **Browser policies:** Chillaxe also pushes `DnsOverHttpsMode=off` and `IncognitoModeAvailability=1` as managed configuration to Chrome and Brave. Chrome on Android honours Chromium policies. **Brave is unverified:** its docs say it supports Chromium's policies but that mobile support is limited, and I couldn't confirm these two on Android. Check `brave://policy` on the device. The DNS-level blocking above doesn't depend on it.

#### Site filter and lockdown (deviation)

The brief asked for always-on VPN **with lockdown**. Android's lockdown mode adds a routing rule that **rejects every packet not routed through the VPN**. In netd, `RULE_PRIORITY_PROHIBIT_NON_VPN` sits directly after the secure-VPN rule. A VPN that routes only DNS would therefore cut off all other traffic. Lockdown only works with a VPN that carries all traffic, which would need a userspace TCP/IP stack: a large dependency or a lot of risky code, plus a real cost in speed and battery.

So Chillaxe uses always-on **without** lockdown, with `DISALLOW_CONFIG_VPN`:

- The filter can't be switched off, disconnected or replaced in Settings.
- Android restarts the always-on VPN by itself within seconds if it dies, and at boot. Chillaxe's own sweeps nudge it too.
- If it is down for more than a few seconds, Home shows "Site filter is restarting."

**The trade-off:** during that restart gap, DNS goes to the underlying network's resolver unfiltered. The network is not paused.

## Known limits

- **Recovery-mode factory reset** always works. Android can block a reset from Settings, not from the bootloader or recovery.
- **The DNS filter has gaps:** a site reached by raw IP address, through a DoH server not on the list, through a proxy, or through an app with its own built-in resolver can slip past. The filter also blocks unfiltered DNS by routing the common public resolvers; it can't route every resolver on the internet.
- **During the always-on VPN's restart window** (seconds), DNS isn't filtered. See above.
- **Paste blocking in the reason field** removes Paste from the text toolbar and ignores the paste keys (Ctrl+V and the like), and also rejects any single edit that adds more than 20 characters at once. Android gives text fields no reliable "this was a paste" signal, and keyboards paste from their own clipboard strip, so a determined person could paste a reason in pieces of up to 20 characters. Swipe typing and suggestions keep working.
- **The "Paused by Chillaxe." text** is set as the device's short support message. Android shows its own "app not available / blocked by your admin" dialog when a paused app is opened; only system apps can customise that dialog.
- **Another device** (a laptop, a second phone) is out of scope.

## Deviations from the brief

1. **VPN lockdown:** always-on without lockdown, for the reason above.
2. **New browsers after setup** go to Limited at 20 minutes, not Allowed, so installing a second browser can't sidestep the browser limit. This is tightening only.
3. **Muted red:** `#B4544C` is about 4.3:1 on both backgrounds, just under WCAG AA. Exit and destructive text use `#C25D55` on black and `#A84E46` on paper (both about 5:1).
4. **Site-filter notice:** it reads "Site filter is restarting.", without "internet is paused", because without lockdown the internet isn't paused.
5. **"Allow an update for 15 minutes"** (release builds only) is an extra Unlock-flow action. Without it, a release build could never be updated short of Exit.
6. **Extra hardening, all tightening:** Chillaxe blocks its own uninstall, keeps automatic time and time zone on, and blocks screenshots while the passphrase is shown.
7. **Banned apps** that reappear are paused, not uninstalled. Only hard bans are uninstalled.

## Roadmap (v2)

- **Laptop key:** loosening authorised by a QR code from a laptop. It would be signed, single-use, and optionally time-delayed. `Change` and `Direction` don't assume the passphrase is the only way to authorise a loosening.
- **Calm reader:** a few chosen sources a day, nothing more.

## Licences

The EFF Long Wordlist is © Electronic Frontier Foundation, CC BY 3.0 US. It is bundled unmodified.
