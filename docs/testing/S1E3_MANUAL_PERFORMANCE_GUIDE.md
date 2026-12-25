# MUSE NEXUS — S1-E3 Manual Performance & Stability Guide (No PC / No ADB)

**Last updated:** 2026-12-25 (UTC)  
**Target:** `MuseHub-Android-v3.7.0.apk` on a **single Android phone** without `adb`, `dumpsys`, or `Perfetto`.  
**Static context (`S1-E2`):** MuseHub launches each account slot in its **own separate Android process** (`:akun_slot1`–`:akun_slot15`), each hosting its own WebView directory (`app_webview_akun-slotN`). Measuring real RAM impact on your phone directly informs MUSE NEXUS's concurrency budget (Open Decision #1).

---

## 1. Tools Built Into Android (Zero Extra Apps Required)

### A. Enable Developer Options *(optional, recommended for RAM per process)*
1. Open **Settings → About phone → Build number**.
2. Tap **Build number** 7 times until *"You are now a developer!"* appears (enter PIN if asked).
3. *(Xiaomi/POCO/Redmi: tap MIUI/HyperOS version; Oppo/Realme/Vivo: Software info → Build number.)*
4. Open **Settings → System → Developer options → Running services**.
   - Shows live **RAM used by each running app & individual process** (look for `Muse Hub` and `:akun_slot1`, `:akun_slot2`, etc.!).
   - Also shows **System**, **Apps**, and **Free** RAM bars at the top.

### B. Android Memory Summary *(if you prefer not enabling Developer options)*
1. Open **Settings → Device care / Memory** (Samsung) OR **Settings → System → Developer options → Memory → Memory used by apps** (stock Android/Pixel).
2. View **Average / Max RAM** used by `Muse Hub` over the last 3 hours.

### C. Battery Usage
1. Open **Settings → Battery → Battery usage** (note exact battery % **before** and **after** a 15-minute test session, plus screen-on time if shown).
2. Check **Settings → Apps → Muse Hub → Battery** to note optimization mode (`Unrestricted` / `Optimized` / `Restricted`).

### D. Storage Usage
1. Open **Settings → Apps → Muse Hub → Storage & cache**.
2. Record **App size**, **User data**, and **Cache** before and after opening slots / recording a Voice Note / exporting a skill pack.

---

## 2. Step-by-Step Manual Measurement Protocol

### `PRO-028` — Multi-Process RAM Scaling Check
1. **Baseline (Idle):** Close Muse Hub from Recents. Wait 30 s. Open **Running services** (or **Memory**). Record Free RAM & any remaining Muse Hub process. Screenshot.
2. **1 Active Account:** Open Muse Hub, open Slot 1 until loaded. Wait 20 s. Switch to **Running services** and record **every Muse Hub process & MB** shown. Screenshot.
3. **3 Active Accounts:** Open Slots 2 and 3 (keep them awake — don't swipe-kill). Wait 20 s. Record total Muse Hub processes & MB + Free RAM. Screenshot.
4. **5 Active Accounts (Free max):** Open Slots 4 and 5 (if Free allows 5). Record total MB, Free RAM, and whether Android killed an earlier slot (reloading when you tap back!).
5. **Pro 10 / 15 Accounts *(Pro only, optional)*:** Only attempt if phone has plenty of Free RAM; **stop immediately** if phone freezes or overheats.
6. **Note:** Do **not** compare numbers across different phones without noting total device RAM (e.g., 4 GB vs 8 GB).

### `PERF-001` — 15-Minute Battery & Thermal Check
1. Note exact **Battery %**, **Brightness** (keep fixed, e.g., ~50%), **Network** (Wi-Fi or cellular), and **ambient feel** (cool / warm).
2. Use Muse Hub lightly for **15 minutes** (switching 2–3 accounts, sending 1–2 harmless messages, scrolling).
3. Record **Battery % after**, **felt device temperature** (`Cool` / `Slightly warm` / `Warm` / `Hot`), and whether UI frame rate noticeably stuttered or slowed down.

### `PERF-002` — UI Responsiveness, Freeze (ANR), & Crash Check
1. During Waves 1–4, note every instance of:
   - App closing suddenly (crash)
   - Android dialog *"Muse Hub isn't responding"* (ANR)
   - Blank white/black WebView lasting > 10 seconds
   - Touch lag > 1–2 seconds when switching tabs/slots
2. Record exact screen/action that triggered it and whether data stayed intact after reopening.

### `PERF-003` — Sleep / Restart RAM Reclaim Check
1. With 3 accounts open, record total Muse Hub MB in **Running services**.
2. Put unused accounts to **Sleep** inside Muse Hub (if sleep control is available; note exact button label).
3. Wait 30 s, reopen **Running services**, record MB delta.
4. Finally, swipe Muse Hub away from Recents (do **not** Clear Data!), wait 30 s, and record remaining MB.

---

## 3. Copy-Paste Manual Performance Log Template

```text
Device: <Brand/Model> | RAM: <X GB> | Android: <version> | WebView: <version>
Battery optimization mode for Muse Hub: <Unrestricted / Optimized / Restricted>

[PRO-028 RAM Scaling]
- Idle (closed):        Free = ___ MB | MuseHub = ___ MB | Processes = ___
- 1 slot open:          Free = ___ MB | MuseHub = ___ MB | Processes = ___
- 3 slots open:         Free = ___ MB | MuseHub = ___ MB | Processes = ___
- 5 slots open:         Free = ___ MB | MuseHub = ___ MB | Processes = ___
- Any slot killed/reloaded automatically by Android?: <Yes/No — which slot>
- Screenshot(s): <filename>

[PERF-003 Sleep Reclaim]
- Before Sleep: ___ MB (___ processes)
- After Sleep:  ___ MB (___ processes)
- After swipe-close Recents: ___ MB

[PERF-001 15-min Battery & Thermal]
- Battery start / end: ___% → ___% (Δ = ___% in 15 min)
- Network: <Wi-Fi / Cellular> | Brightness: ~___%
- Temperature feel: <Cool / Slightly warm / Warm / Hot>

[PERF-002 Crashes / ANR / Freezes]
- Crashes observed: <count + trigger>
- ANR dialogs: <count + trigger>
- Blank WebView > 10s: <count + trigger>

[Storage Delta]
- Start: App ___ MB | User Data ___ MB | Cache ___ MB
- End:   App ___ MB | User Data ___ MB | Cache ___ MB
```

---

## 4. Honest Limitations of Phone-Only Measurement
- Android's **Running services** reports approximate cached/service RAM, not exact kernel `PSS`/`RSS` from `adb shell dumpsys meminfo`.
- Battery % over 15 minutes is coarse (±1–2% rounding) — treat it as directional (`Low` / `Moderate` / `Heavy`), **not** lab-grade mAh telemetry.
- Frame jank is subjective without `gfxinfo` — report concrete symptoms (e.g., *"scroll visibly stuttered for 2 seconds when switching slot 3→4"*).
- **Never** invent precise `PSS MB` or `fps` numbers you did not directly see on screen.
