# Third-party notices

LyricKt as a whole is distributed under GNU Affero General Public License version 3 only (`AGPL-3.0-only`). See [LICENSE](LICENSE).

## Apple Music-like Lyrics (AMLL)

This version of LyricKt (2026-11-30) contains modifications to AMLL Core. It adapts the AMLL source vendored by MusicPlus (`vendor/amll`) from TypeScript and browser animation APIs to Kotlin and Android. The adaptations include per-word lift and emphasis, interlude dots, lyric entry and highlighting rules, and text layout behavior. The Android implementation uses the host playback clock and Android views and drawing APIs.

AMLL Core is distributed under `AGPL-3.0-only`. See the [AMLL upstream project](https://github.com/amll-dev/applemusic-like-lyrics) and the [full license](LICENSE).

## bezier-easing

`AmllWordMotion.kt` adapts the cubic Bézier inverse solver from [bezier-easing](https://github.com/gre/bezier-easing), version 3.2.0, under the MIT License.

```text
Copyright (c) 2014 Gaëtan Renaudeau

Permission is hereby granted, free of charge, to any person
obtaining a copy of this software and associated documentation
files (the "Software"), to deal in the Software without
restriction, including without limitation the rights to use,
copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the
Software is furnished to do so, subject to the following
conditions:

The above copyright notice and this permission notice shall be
included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES
OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT
HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY,
WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR
OTHER DEALINGS IN THE SOFTWARE.
```

## Apache-2.0

The Gradle Wrapper scripts and JAR are distributed under [Apache License 2.0](licenses/Apache-2.0.txt). The earlier Fantastic-Android code released under Apache-2.0 remains available under that license in its original distribution.
