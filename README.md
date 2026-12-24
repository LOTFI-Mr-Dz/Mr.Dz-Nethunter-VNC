# MR. DZ VNC

An Android VNC client built with Jetpack Compose for low-latency remote desktop access, responsive touch and pointer controls, optional WireGuard VPN support, and a compact translucent floating toolkit.

---

## About

**MR. DZ VNC** is an Android remote desktop client designed for engineers, sysadmins, Linux/Kali users, and power users who need smooth VNC sessions on phones and tablets in both portrait and landscape orientations.

Rather than crowding the remote desktop with permanent toolbars or opaque menus, the viewer prioritizes:

* **Full-bleed canvas rendering** with edge-to-edge system bar hiding during active sessions.
* **Context-aware floating controls** that stay small and semi-transparent while idle.
* **Flexible input mapping** supporting simulated touchpad, single-handed reach, and direct swipe/hold pan modes.
* **Session resilience** with automatic reconnect logic, clipboard synchronization, and optional WireGuard `.conf` tunneling.

---

## Key Features

### Remote Desktop & Display

* **Multiple scaling modes:** `Zoomable`, `Fit to Screen`, `Fill Screen`, and `One to One`.
* **Resolution / quality presets:** `Auto`, `1080p`, `2K (1440p)`, and `4K UHD` viewport sizing.
* **Desktop scale toggle:** `1× (Normal)` and `2× (Larger)` for high-DPI readability.
* **Orientation control:** `Portrait`, `Landscape`, or `Auto` sensor-driven rotation.
* **Keep screen awake:** Prevents display sleep while connected to a VNC session.

### Input, Gestures & Pointer

* **Four input modes:** `Simulated Touchpad`, `Single Handed`, `Direct, Swipe Pan`, and `Direct, Hold Pan`.
* **Hardware & touch support:** Pinch-to-zoom, two-finger pan/scroll, optional two-finger tap right-click, long-press drag/right-click, and external mouse/trackpad generic motion events.
* **Volume-key scrolling:** Use hardware Volume Up / Volume Down to send remote scroll steps while connected.
* **Configurable cursor:** Toggle visibility, tune cursor speed (`mouseSensitivity`), and adjust arrow scale (`cursorScale`).

### Profiles, Clipboard & Connectivity

* **Saved connection profiles:** Store host, port, and optional password profiles with Android Keystore AES/GCM encryption when available.
* **Endpoint parsing:** Supports standard host + port inputs as well as `host:port` and display-number shorthand (`0–99` mapped to `590 + n`).
* **Clipboard sync & paste:** Syncs clipboard text and supports one-tap clipboard paste into the remote session.
* **Auto-reconnect:** Optional background retry loop after unexpected disconnects, plus manual `requestUpdate(incremental = false)` on resume.
* **Optional WireGuard integration:** Import `.conf` files and manage VPN tunnels directly from the app.

---

## What's New

* **Optional, non-intrusive typing preview:** Removed the always-on typing review bar by default. The quick-key strip (`Esc`, `Tab`, `Ctrl`, `←`, `↑`, `↓`, `→`, `⏎`) stays docked above the IME with a compact toggle icon to show or hide a **cursor-following text bubble** displaying surrounding text before and after the cursor.
* **Floating-only Auto Keyboard toggle:** Moved automatic keyboard detection into the floating `⋮` menu so it does not duplicate Settings controls.
* **Configurable edge scroll rails:** Added a floating `Scroll Bars` selector (`Off`, `Up & Down`, `Left & Right`, `Both`) with a right-edge vertical rail and a bottom-right horizontal rail.
* **Clickable/link hand cursor detection:** Added lightweight hover/stop patch analysis so pausing over clickable icons, buttons, or links can transition the pointer toward a pointing-hand cursor (returning to arrow or slim I-beam during movement/typing).
* **Floating accent colors:** Added `Normal`, `Green`, and `Red` icon/tool tint choices inside the floating `⋮` menu.
* **Smaller, more translucent floating UI:** Lowered idle capsule/popup opacity and tightened dimensions to keep more of the remote desktop visible.
* **Stability & smoothness hardening:** Added bitmap recycle/dimension guards during `onDraw`, throttled scroll dispatch, and cleaned up pending callbacks on detach/session switches.

---

## How to Use

### 1. First-Time Setup & Connection

1. Open **MR. DZ VNC** to the **Home** tab.
2. Enter your **VNC host / IP**, **Port** (default `5900`), and optional **Password**.
3. Tap **CONNECT TO VNC**. Once connected, the app switches automatically to the full-screen **Viewer**.

### 2. Saved Profiles & Keystore Security

1. Fill in your connection details on **Home**.
2. Tap **Save connection profile** (or **Save** in landscape) and enter a profile name.
3. Tap a saved card to load it, **USE** to connect immediately, or the delete icon to remove it.
* Passwords are encrypted via Android Keystore (`AES/GCM/NoPadding`) when supported; if unavailable, the profile is saved without storing the password.



### 3. Touch, Gestures, and Pointer Behavior

* **Tap:** Left-click at the current cursor (or tapped location in direct modes).
* **Double-tap:** Quick double click.
* **Long-press + drag:** Drag-and-drop / selection drag.
* **Two-finger tap:** Right-click (when enabled in **Settings**).
* **Pinch / two-finger drag:** Zoom and pan the viewport (or scroll when already fitted).
* **Volume buttons:** Scroll up or down in the active VNC session.

### 4. Floating Controls & Scroll Rails

* **Move the capsule:** Drag either half of the floating `⋮` / keyboard pill to reposition it along the screen edges.
* **Open floating menu:** Tap `⋮` to access:
* **Input Mode**
* **Scaling**
* **Scroll Bars** (`Off`, `Up & Down`, `Left & Right`, `Both`)
* **Icon Color** (`Normal`, `Green`, `Red`)
* **Auto Keyboard** (toggle)
* **Paste Clipboard**, **Reset View**, **Home**, and **Disconnect**



### 5. Keyboard, Quick Keys, and Cursor Text Bubble

1. Tap the **Keyboard** icon on the floating capsule (or let **Auto Keyboard** trigger when tapping a text field).
2. Use the docked strip above the keyboard for `Esc`, `Tab`, `Ctrl` (armed for the next key/text), arrow keys, and `⏎`.
3. Tap the **eye** icon on the left of the key strip to toggle the optional cursor-following text bubble.

### 6. Optional WireGuard VPN

1. Go to **Settings** → **WireGuard VPN**.
2. Tap **IMPORT WIREGUARD .CONF** and select your tunnel configuration.
3. Grant Android VPN permission if prompted, then tap **CONNECT VPN** before connecting to a private/LAN VNC host.

---

## Troubleshooting & Known Build Notes

* **Duplicate declarations (`Redeclaration` / `Conflicting overloads`):** Keep `VncScaleMode`, `VncInputMode`, `VncQualityMode`, `VncScrollBarMode`, `FloatingAccentColor`, `VncSurfaceController`, `VncSurface`, and `VncCanvasView` defined solely in `ui/VncSurface.kt`, and import them in `MainActivity.kt` rather than duplicating them.
* **Missing `Color` import or `compareTo` errors in `MainActivity.kt`:** Ensure `androidx.compose.ui.graphics.Color` is imported (disambiguating `android.graphics.Color` where needed) and verify no stray `compareTo` declarations lack `operator` or sit outside their intended scope.
* **Launcher icon format:** Prefer square PNG/WebP assets in `app/src/main/res/mipmap-*` (or adaptive icon layers) referenced by `AndroidManifest.xml` rather than raw `.jpg` files in icon slots.

---

## Developer & Links

* **Developer:** LOTFI Mr. Dz
* **Version:** 1.5
* **Email:** `lotfidz0400@gmail.com` 
* **GitHub:** `https://github.com/LOTFI-Mr-Dz`
