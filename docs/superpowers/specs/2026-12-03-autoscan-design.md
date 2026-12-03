# autoscan — design (approved 2026-12-03)

**Why:** Take a photo on the phone, it shows up in a list on the PC with no manual step.

**Approach (chosen):** Android app watches MediaStore for new photos and HTTP-POSTs them to a PC server on the same Wi-Fi. Alternatives dropped: in-app camera (doesn't catch the stock camera), Tailscale/WAN (user said Wi-Fi only is fine for v1).

**Parts**
- `server/server.py` — stdlib Python. `POST /upload` (header `X-Token`, body = raw JPEG, `X-Filename`) saves to `photos/`. `GET /` lists newest-first with thumbnails (browser-scaled). `GET /photos/<name>` serves a file.
- `android/` — Kotlin app. Settings: server URL + token. A content-trigger `JobScheduler` job (instead of the foreground service first proposed: no notification, no Android 15 `dataSync` timeout) fires on `MediaStore.Images` changes, uploads `DCIM/` rows newer than the saved id, re-arms itself. `BootReceiver` re-arms after reboot (content-trigger jobs can't be persisted). Baseline = newest existing photo at first Save, so the backlog is not uploaded.
- Private GitHub repo `Gitkarn/autoscan`.

**Non-goals:** WAN access, dedupe, video, login UI, HTTPS.
**Known limits:** Android app can't be built on this PC (no SDK) — unverified compile. Token is plain HTTP on LAN.
