# Using MackDex for work and travel

A phone or tablet with a keyboard, a mouse and a screen is a capable workstation for anything that runs in a browser: mail,
documents, chat, tickets, dashboards and video meetings. This page is a setup guide for travellers.

## What you need

- An Android phone or tablet with MackDex installed and switched on ([install guide](INSTALL.md)).
- A Bluetooth or USB keyboard and mouse, and optionally a monitor or TV over a cable.
- A browser: Chrome, Brave or Edge.

## Join a meeting

1. Open **Work Mode Meetings**: from the Launchpad or app list, or right-click the desktop (or press and hold) and choose it.
   Links sent from other apps (Gmail, WhatsApp, ...) to Work Mode show a sheet, "Open in Work Mode (Browser)".
2. Paste a link under **Join with a link**, or start Google Meet, Teams, Zoom or Discord on the web. Meeting links for Zoho Meeting,
   Webex, Jitsi, GoTo, Whereby, BlueJeans and Slack huddles are offered to Work Mode too. Everything opens in your **default
   browser**, never in an installed meeting app. Plain web links are never taken.
3. Under **Get ready**, tap **Allow** once for camera and microphone (it needs the MackDex helper, Settings, Advanced; without it,
   allow Camera and Microphone in the browser's App info instead).
4. Tap **Check Desktop site**. MackDex asks the browser how it presents itself and tells you the answer. Android does not let another
   app switch the browser's Desktop site setting, so if it says off, tick it yourself once in the browser menu.

In testing, Brave, Chrome and Edge opened a Meet link from Work Mode straight in the browser, with no "Open in app" prompt.
The meeting site sees your real browser as it is. MackDex does not change or hide what device you are on.

## Share your screen

Tested live on the Redmi Pad Pro 5G with Google Meet in Desktop site mode:

| Browser | Desktop request | Camera / microphone | Present button |
|---|---|---|---|
| Brave | Yes | Allowed; muted when looked at | Blocked |
| Chrome | Yes | Live and unmuted | Blocked |
| Edge | Yes (its very first page, during first-run setup, was a phone request) | Allowed; microphone muted by choice | Blocked |

In all three, Meet answers: "Your browser can't share your screen. Download the Meet app to share your screen if you're using a
phone or tablet." Android's browsers do not offer the screen-capture function the web page needs (a web search found no sign that
Chrome for Android supports it and no flag that turns it on; the result is old, so this was confirmed on the tablet only). MackDex
does not work around it. What does work:

- Present from the service's own Android app for that call, while the browser tab carries on (split screen if you like).
- Put the file or link in the meeting chat instead.
- Cast or mirror the tablet to a TV or monitor in the room, if you are presenting to people in the room.
- **Work Mode Browser** (built into MackDex, on Android's System WebView; it is also where meeting links open now) can share the screen when you agree: the MackDex helper streams the screen into the page. It asks every time and shows a red banner with Stop while it runs. No sound is shared. Tested on a local page and Jitsi; not yet on Google Meet.
- Not tested here: a Linux desktop browser inside a Termux X11 session, which may or may not be able to capture the screen.

## Troubleshooting

| Problem | Try |
|---|---|
| Nobody sees my video or hears me | Lock icon in the address bar, Permissions, allow Camera and Microphone. Then the browser's App info, Permissions. |
| Echo | Use headphones, or lower the speaker volume. |
| The screen turns off | Settings, Display, Screen timeout. |
| The page shows a phone layout | Run **Check Desktop site** in Work Mode; if it says off, tick **Desktop site** in the browser menu. |
| Video is choppy | Close other windows, move closer to the router, turn your own video off. |

## If your employer restricts which devices can join

Some companies only let managed computers join meetings, for security, recording or data-protection reasons. If yours does, ask
IT instead of working around it. A short message you can adapt:

> Hello. When I travel I would like to use an Android device as my workstation: a tablet or phone with an external keyboard,
> mouse and screen, running the open-source MackDex desktop (https://github.com/mayank-sarathe/MackDex). I would only use
> browser-based tools and our approved applications. Could the device be enrolled in our device management, or approved as an
> alternative to a laptop for meetings and web work? I am happy to follow any security requirements, such as a screen lock,
> encryption and a work profile.

Many companies will approve a device that is enrolled and meets their security requirements.


## Work Mode Browser

One tabbed browser on Android's own WebView, and the home of Work Mode Meetings (the Meetings home is its New Tab page). Meeting links from other apps open in it directly. Under the three dots: new tab, Meetings home, bookmark, find, zoom, Desktop site, ad and tracker blocker, sidebar, clear browsing data and "Open in external browser" (for sign-ins or DRM video it cannot handle).

- **Extensions:** Chrome `.crx` extensions cannot run: System WebView has no `chrome.*` extension engine. Kiwi Browser, which had one, was archived in January 2025. GeckoView would bring Firefox extensions but adds tens of MB. So there is a small blocker (`shouldInterceptRequest`, off by default) and userscripts instead.
- **Not included:** file upload pickers, full-screen video, passkeys, tab restore after MackDex is killed.
- **Screen sharing:** see above; sharing into Jitsi works (the page sees a normal screen track and Stop removes it). About 8 fps at 1280x800.

## Standalone MackDex Browser

Work Mode is moving to a separate app, MackDex Browser (`io.github.mackdex.browser`, its own repository). MackDex only routes to it: when it is installed and signed with MackDex's certificate, Work Mode and meeting links open there; otherwise a card explains how to get it, and the built-in Work Mode Browser above remains as the fallback until the standalone app is verified. Screen sharing for the standalone browser goes through a signature-gated service; see [BROWSER_IPC.md](BROWSER_IPC.md).
