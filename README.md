# Channels Saver

Free, open-source Android app that saves the WeChat Channels (视频号) video you just watched
to your Gallery with one tap. No root, no PC, no bot.

## How it works
WeChat keeps a copy of Channels videos you watch in its cache folder
(`Android/data/com.tencent.mm/…/finder/…`). Android 11+ locks that folder, so the app uses
**Shizuku** (free, open source, no root) to read it, then copies the newest video to
`Movies/WeChatChannels`.

If WeChat has encrypted the cached file, the app saves the raw file to
`Download/WeChatChannels` instead and tells you, so decryption support can be added.

## Setup (one time)
1. Install the APK from the latest Release.
2. Install **Shizuku** from https://shizuku.rikka.app/download/ and start it using
   *Wireless debugging* (Shizuku's in-app guide walks you through it; repeat after each reboot).
3. Open Channels Saver → **1. Connect Shizuku** → Allow.
4. Pull down the notification shade → edit tiles → add **Save WeChat video**.

## Use
Play a Channels video in WeChat to the end → tap the **Save WeChat video** tile.
