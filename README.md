# OpenCode Mobile

An unofficial Android client for the OpenCode V2 service. The APK requires Android 6.0 or newer, uses your phone's installed Android System WebView, and contains no native libraries (works on both 32-bit and 64-bit Android). It is debug-signed for local installation, not distributed through Google Play.

## USB cable (no Wi-Fi or internet tunnel needed between the devices)

Unlock the phone, connect the data cable, enable USB debugging, approve the laptop, and double-click **Install on connected phone.cmd**. Some MIUI versions also require approving the install or enabling **Install via USB**. USB connection mode needs Android 7.0 or newer.

For cable-only debugging, keep OpenCode running on the laptop and double-click **Connect over USB.cmd**. To pair the first time, tap the empty pairing field in the app, type `PAIR` in the laptop window, verify the link appeared in the app, and tap **Connect**. After that, run the USB helper again if you reconnect the cable, then use **Open OpenCode**. Keep USB debugging on while using the cable connection. Use **Disconnect USB.cmd**, unplug the cable, or turn off USB debugging to disconnect. The Windows panel only controls internet connections.

## Send a screenshot into a session

Take a screenshot using the Redmi's **Power + Volume Down** buttons. Open the destination session, tap **Attach image**, pick the screenshot (usually under **Images → Screenshots**), then tap **Send**. Choose a model that accepts images. The app sends one PNG, JPEG, WebP, or GIF up to 4 MB at a time and never captures or sends screenshots automatically.

## Install over Wi-Fi

On Android 11+ **if your Redmi exposes Wireless debugging**: join the same Wi-Fi network as your laptop, then go to **Settings → Additional settings → Developer options → Wireless debugging → Pair device with pairing code**. To unlock Developer options, tap **MIUI version** several times in **About phone**. The exact menu names vary by MIUI version.

In PowerShell on the laptop:

```powershell
adb pair PHONE_IP:PAIRING_PORT
adb connect PHONE_IP:DEBUGGING_PORT
adb devices -l
```

Type the six-digit code when prompted. The **debugging port** comes from the main Wireless debugging screen and usually differs from the **pairing port** in the pairing dialog. Once the phone shows as `device`, double-click **Install on connected phone.cmd** (only one ADB device can be connected for this launcher). If Wireless debugging is missing, use USB debugging and a data cable instead. Some MIUI versions also require confirming installation on the phone or enabling **Install via USB**. Turn debugging off again when the install is done; OpenCode doesn't use ADB to connect.

## Connect to OpenCode

1. **Enroll once, wirelessly:** install OpenCode Mobile 1.14 or newer. On Windows, set one **owner password** and keep it for future phones. Click **Enroll phone** and scan the enrollment QR in the app. Tap **Show my code**. On Windows click **Confirm phone**, enter the code displayed on your phone, then enter your owner password. Never enter the owner password on the phone; only the temporary code goes from the phone to the laptop. The enrollment window closes after one approval or five minutes, and the phone keeps its private key in Android Keystore. A previously enrolled phone doesn't need to enroll again.
2. In the Windows OpenCode Control Panel, leave the old tunnel off and click **Start metered stream**. If you already have a saved sign-in, try **Open OpenCode** on the phone first. Otherwise, click **Pair phone** when the stream comes online.
3. Tap **Scan QR code**, allow camera access, and point the rear camera at the laptop's code. The app doesn't upload camera frames. As a fallback, use **Copy link** on the laptop, paste it into the phone app, and tap **Connect**. A copied QR or link won't work on an unenrolled device. Don't share the code or link.
4. Next time, start the same metered stream if needed and tap **Open OpenCode**. No USB or QR scan is needed while your enrollment and sign-in are valid.

The private code and its matching link work once and expire after **5 minutes**. OpenCode V2.3.2 issues a saved sign-in for **30 days** from pairing, unless the server password changes or you clear the sign-in. The metered route stays available while the laptop is awake and online and the stream is running. **Stop stream** or closing the Windows panel disconnects the route without signing the phone out. **Forget server** removes the saved address and signs out on the phone without stopping the route. The phone can connect over Wi-Fi or mobile data; no USB is needed for normal use.

If you lose the phone, **Stop stream** and then choose **Revoke phone** on the laptop. If you uninstall the app or clear its data and the phone key is gone, revoke the old enrollment and enroll again.

The app uses only the lightweight workspace. It loads a page of messages at a time, batches live text updates, and expands tool details and images on demand. The live connection runs only while a chat is open and the app is foregrounded.

Lite view reuses recent project lists, session lists, and chat pages for a short time in memory. Tap **Refresh** to skip that cache. Pending approvals and questions are never served from that cache.

- **Sessions** lists and searches the shared chats. Open one to read, send messages, and follow live updates. Tap **Choose model** (or the current model name) to load enabled models for that chat's folder. **Use model** changes the shared chat's model for future turns.
- **Projects** lists laptop projects. Pick one to view its sessions or start a **New chat**. **Add project** browses existing folders on the laptop and remembers your selection on the phone. It does not create folders or initialize repositories.
- **Requests** checks the current laptop folder for pending permissions and questions. Opening a chat shows that chat's requests directly. Permissions offer **Allow once** or **Deny**.

The bottom bar shows this app's received and sent bytes as reported by Android (Wi-Fi and cellular combined, since the app process started or the counter was reset). It is not a carrier billing meter. No pairing links or usage history are saved by the app. OpenCode's login cookie and the server address are stored locally to reconnect.

If OpenCode doesn't render correctly, update **Android System WebView** (or Chrome, if it provides WebView on your device).

## Rebuild

Use Windows, JDK 21, Android SDK Platform 34, and Android Build-Tools 35.0.0:

```powershell
powershell.exe -NoProfile -File .\Build.ps1
```

The build downloads and verifies the pinned ZXing decoder dependency if it isn't cached. Pass `-TestPanelQr` to also test decoding a QR generated by the adjacent Windows panel (requires its Node dependencies).
