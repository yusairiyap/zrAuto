<p align="center">
  <img src="docs/banner.webp" alt="zrAuto: the media player your dashboard has been missing. Free, without ads. Three screens: a phone with Home half finished and half being arranged, a tablet playing a video in fullscreen, and a wide car display">
</p>

zrAuto plays YouTube, with your own music and videos right next to it. Use it on your phone, your tablet or the car screen through Android Auto, and decide what each of them looks like.

It's free, has no ads, and won't ask you for money.

**[Get zrAuto](#get-it)** · [What it does](#what-it-does) · [Build it yourself](#build-it-yourself)

## Make it yours

Home is a page of widgets: what's playing, the queue, lyrics, playlists, radio, your most played songs, a sleep timer, fuel, battery and more. Tap the pencil and move them around. Drag one onto another to stack them, pull a corner to resize, throw out what you don't use.

The car, the tablet and the phone each keep their own layout, so a tidy dashboard doesn't mean a tidy phone. You can also pick the theme and how much glass you want, let the album cover set the colours, and choose which tabs and floating buttons you see.

## What it does

**Plays YouTube without the hassle.** Watch the video or keep just the sound; switching doesn't stop the song. Start a radio from any track, or pick a mood or genre and get a station built from what you actually play. See what's new from artists you play, or bring over a Spotify playlist.

**Keeps going when the signal doesn't.** Download songs, videos or whole playlists. If a stream stalls and you have a copy, zrAuto can carry on with that.

**Works from the steering wheel.** With car mode on, Previous and Next move an outline around the screen. Hold Next to open something, hold Previous to go back.

**Sings along.** Lyrics follow the song over the cover, from YouTube's captions or the open [LRCLIB](https://lrclib.net) library. Tap a line to jump to it.

**Sets a mood.** Rain, a fireplace, a train ride and other sounds can play quietly under your music.

**Watches the boring stuff.** Mobile data with a limit you set, battery draw, and a fuel log for the car.

There's more in there: an equalizer, comments beside the video, sharing songs with a phone nearby, private mode, backups, folders, bookmarks and live TV. The search in Settings is the quickest way to find something.

## Get it

You need Android 9 or newer.

1. Download the APK from [Releases](https://github.com/yusairiyap/zrAuto/releases). If there isn't one yet, open the newest green run under [Actions](https://github.com/yusairiyap/zrAuto/actions/workflows/build-apk.yml) and take it from Artifacts (you need to be signed in to GitHub).
2. Install it and open it once. A short welcome walks you through the setup.
3. For the car: in Android Auto's settings, tap the version number until developer mode turns on, then allow **Unknown sources** in the developer settings. Android Auto hides apps from outside the Play Store until you do.

Please set things up while parked.

## Build it yourself

With the Android SDK and NDK installed:

```bash
export ANDROID_SDK_ROOT=<path to your Android SDK>
git clone https://github.com/yusairiyap/zrAuto.git
cd zrAuto
./build.sh
```

The APK lands in `dist/`.

The banner above is made of the app's real screens with made-up songs. `tools/pictures/banner.sh` draws it again.

## Thanks

zrAuto is built on [Fermata](https://github.com/AndreyPavlenko/Fermata) by Andrey Pavlenko, who did the hard part. If zrAuto makes your drive better, consider supporting him: [PayPal](https://www.paypal.com/donate/?hosted_button_id=NP5Q3YDSCJ98N) · [CloudTips](https://pay.cloudtips.ru/p/a03a73da) · [Yandex Money](https://money.yandex.ru/to/410014661137336)

Licensed under the [GPL v3](LICENSE).
