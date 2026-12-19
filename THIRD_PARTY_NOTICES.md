# Open source notices

## AMLL lyric renderer and TTML parser

- Upstream: https://github.com/amll-dev/applemusic-like-lyrics (author: Steve-xmh and contributors)
- Release tag: `core-bundle@0.6.0` (commit `28e2ba92c57ca5671ee3b5f53c6c289584951578`)
- Packages bundled in the APK: `@applemusic-like-lyrics/core` 0.6.0, `@applemusic-like-lyrics/lyric` 1.1.0, `@applemusic-like-lyrics/ttml` 1.0.1
- License: AGPL-3.0-only; see `LICENSE` and `third_party/applemusic-like-lyrics/LICENSE`
- Upstream source for these packages is under `third_party/applemusic-like-lyrics/packages/`. The Android entry point and styles are under `lyrics-engine/` (exact versions in `lyrics-engine/pnpm-lock.yaml`). The generated bundle in `app/src/native/assets/amll/` carries small edits (reduced motion, double-tap seek, sub-line scale) mirrored in `lyrics-engine/src/main.js`.

## AMLL-DroidMate

- Upstream: https://github.com/Zeehan2005/AMLL-DroidMate (commit `4f525252c70f0e0e0cb3c4c96c6ab4c0459f4a20`)
- License: AGPL-3.0; see `licenses/AMLL-DroidMate-LICENSE.md` and `licenses/AMLL-DroidMate-NOTICE.md`
- `ui/AmllLyricsView.kt` adapts its WebView host; `data/OnlineLyricsRepository.kt` adapts its catalog search and mirror retrieval.

## UniLyric

- Upstream: https://github.com/apoint123/Unilyric — MIT; see `licenses/UniLyric-MIT.txt`
- Lyric provider logic (QQ Music, NetEase, Kugou, AMLL-TTML-DB) re-implemented in Kotlin.

## LDDC

- Upstream: https://github.com/chenmozhijin/LDDC — GPL-3.0
- QQ Music QRC decryption (`data/QrcDecrypter.kt`) ports its Triple-DES variant.

## ALAC audio decoder

- Media3 renderer and adapter from Gramophone (https://github.com/FoedusProgramme/Gramophone, module `misc/alacdecoder`), GPL-3.0-or-later; see `licenses/GPL-3.0.txt`.
- Bitstream decoder from Java-Apple-Lossless-decoder (https://github.com/soiaf/Java-Apple-Lossless-decoder, Peter McQuillan), BSD-3-Clause. Original notices are kept in `alac-decoder/`.

## APE / DST decoders (FFmpeg)

`playback/ApeDecoder.kt` is a Kotlin port of FFmpeg's `libavcodec/apedec.c` and `libavformat/ape.c` (Monkey's Audio), and the `DstDecoder` class in `playback/DsdSupport.kt` is a port of `libavcodec/dstdec.c` (SACD Direct Stream Transfer). FFmpeg is licensed under the GNU Lesser General Public License, version 2.1 or later; the original copyright notices belong to their authors (Kostya Shishkov, Peter Ross and the FFmpeg developers). Source: https://ffmpeg.org/. SACD ISO layout follows the public Scarlet Book structures documented by sacd-ripper.

## FFmpeg libraries

`libavformat.so`, `libavcodec.so`, `libswresample.so` and `libavutil.so` are FFmpeg 6.1.2 (https://ffmpeg.org/), built as an LGPL-only configuration (no `--enable-gpl`, no non-free parts) with audio demuxers / decoders only, and dynamically linked by `libolbyineff.so` to play TTA, TAK, WavPack, Musepack, WMA, RealAudio, AC-3 / E-AC-3, DTS, MPEG-1/2 audio, Matroska audio and similar formats. FFmpeg is licensed under the GNU Lesser General Public License, version 2.1 or later (see `licenses/FFmpeg-LGPL-2.1.txt`). The exact build configuration is in `tools/build_ffmpeg.sh`; the unmodified source is available from https://ffmpeg.org/releases/ffmpeg-6.1.2.tar.xz. The shared libraries can be replaced with a compatible build of your own.

## Liquid glass

- Kyant0/AndroidLiquidGlass (https://github.com/Kyant0/AndroidLiquidGlass), Apache-2.0 — lens, refraction and highlight shaders ported.

## Lyricify

- WXRIW/Lyricify-Lyrics-Helper (Apache-2.0) — lyric matching and Apple Music lyric flow.
- WXRIW/Lyricify-Backgrounds (Apache-2.0) — animated background.

## Icons

- Framework7 Icons (https://github.com/framework7io/framework7-icons), MIT — iOS style.
- Lucide (https://github.com/lucide-icons/lucide), ISC — ColorOS style; also the icon outlines redrawn as path strings for the 雾笺 nebbia lyric style (`ui/lyricfx/NebbiaIcons.kt`) and the 商籁 sonnet fallback Flower icon (`ui/lyricfx/SonnetPost.kt`).
- MingCute (https://github.com/mingcute-design/mingcute-icons), Apache-2.0 — HyperOS style.
- Material Icons (Google), Apache-2.0 — stock Android style.

## Interface references

- React Bits (https://github.com/DavidHDev/react-bits), MIT + Commons Clause — interaction effects ported to Compose.
- shadcn/ui (https://github.com/shadcn-ui/ui), MIT — design reference.
- folia-android (https://github.com/whycfawa/folia-android, © chthollyphile), AGPL-3.0 — the "Hanabi" lyric-PV engine is ported to Kotlin in `app/src/main/kotlin/com/olbyine/music/ui/hanabi/` (MV lyrics). Folia (https://github.com/chthollyphile/folia-major) is the upstream project.
- Folia (https://github.com/chthollyphile/folia-major), AGPL-3.0 — the lyric-visualizer "控制" (control) menu, the 2D lyric styles (流光 classic, 倾诉 tilt, 心象 cadenza, 云阶 partita, 浮名 fume, 回环 claddagh, 群唱 cappella, 莫奈 monet, 时计 pendolo — including its dial tilt / hub view perspective, layer parallax and beat shockwave effects) and the backgrounds (通用 common, 莫奈 monet, 隐现 latent) are ported to Kotlin / Android Canvas in `app/src/main/kotlin/com/olbyine/music/ui/lyricfx/` and `app/src/main/kotlin/com/olbyine/music/ui/LyricFxPanel.kt`. The 群唱 cappella built-in sticker and avatar images (folia-chan, AI-generated; Folia's author states they are not covered by the AGPL-3.0 code license and may be freely used, modified and redistributed) are bundled, downscaled, in `app/src/native/assets/cappella/`. The 隐现 shaders are original AGSL written to match Folia's parameters; no code from @paper-design/shaders is included. The 隐喻 metaphor style (program, camera, layout, shapes, figures and its GLSL shaders) is ported to Kotlin / OpenGL ES 3 in the same folder (`FxMetaphor.kt`, `MetaphorPlan.kt`, `MetaphorFigures.kt`, `FxGl.kt`), with an experimental Vulkan backend that runs the same shaders as SPIR-V (`FxVk.kt`, `app/src/main/cpp/fx/`); three.js itself is not included. The 空 sora and 漫游 nomand backgrounds are ported as `FxSora.kt` / `FxNomand.kt`; the five 漫游 image effects are original Kotlin written to match Folia's parameters, with no code from @paper-design/shaders. The 雾笺 nebbia style (rainy night street, dream-sea aquarium and shared-background views; rain-window, dew and thawing-snow glass: handwriting skeletons, layout, ink, drops, rain hits, breath, building cache, fireflies, snow and its GLSL shaders) is ported to Kotlin / OpenGL ES 3 as `FxNebbia.kt` and `Nebbia*.kt`; its raindrop sprite is generated in code rather than copying Folia's bundled MIT-licensed `nebbiaRaindrop.png` (© 2021 SardineFish), the AnimCJK stroke data is not included, and its beat-driven effects follow the player's live beat instead of Folia's offline beat / drum / vocal-stem analysis. The 镜台 diorama style (winding camera path, camera rig, per-unit text rasters, dust motes, point-cloud formations / corridor and their GLSL shaders) is ported to Kotlin / OpenGL ES 3 as `FxDiorama.kt` and `Diorama*.kt`; the beat ripples and per-character beat hops follow the player's live beat instead of beat_this, and the song-change transition is not included. The 町景 machi style (three scenes — konbini street corner, roadside gas station with the ad truck, taxis and motel sign, and the walled-city alley with its bar, hanging signs and hologram — each with its geometry and sign painting; palette, environment and weather, director, lyric screen, LED strip, wet ground with reflections, shadow mapping, snow, rain, passing cars, nobori flags, light cones, steam, bloom and light streaks, depth of field and tilt-shift, ink outline, drag camera, neon pulse, drum ripples and screen flashes, and their GLSL shaders) is ported to Kotlin / OpenGL ES 3 as `FxMachi.kt` and `Machi*.kt`; the beat effects follow the player's live beat and onsets instead of Folia's offline beat and drum analysis, the kowloon sign atlas is split into one texture per sign, and the lucide icons are replaced by three hand-drawn icons. The 雾笺, 镜台, 町景 and 绘光 styles also run on Vulkan through an original GL-to-Vulkan translation layer (`Gx.kt`, `GxShader.kt`, `GxVk.kt`, `app/src/main/cpp/fx/gx_vk.cpp`) that rewrites the same ported GLSL shaders for Vulkan and compiles them at run time; OpenGL ES 3 stays as the fallback. The 静止 still style (three static centered lines with translations over a radial vignette) is ported as `FxStill.kt`. The 绘光 lumiere style (light rigs and their profiles, seamless shot program, cameras, light field / fog / glare / caustic GLSL, word-aware glyph layout and slots, glyph window with tracks and halos, motes, starfall, line art, keyword bursts, overlay frame and the two-pass bloom) is ported to Kotlin / OpenGL ES 3 as `FxLumiere.kt` and `Lumiere*.kt`; PixiJS and pretext are not included, and the theme icons are not included. The 凝彩 tempera style (paragraph / shot program, 121 shot profiles and block compositions, palette, hatch and curve geometry, glyph layout and motion, camera, transitions, block-wipe overlay and the text inversion) is ported to Kotlin / Android Canvas as `FxTempera.kt` and `Tempera*.kt`; PixiJS, pretext, jieba and BudouX are not included, and the user image layers are not included, and the drum-hit ink flash follows the player's live beat instead of Folia's offline drum analysis. The 商籁 sonnet style (paragraph / shot program, typography roles and the seven shot layouts, animated stroke graphics, all 100 shot geometries, background HUD frames, fixed geometry, scattered shapes, guides, word frames, word markers, the La Folia staff, outer frame, camera tracking and breath, glyph motion with chromatic and ghost copies, the fast-blur / mono-glitch / camera-pull transitions, credits card and outro blur, beat zoom / tear, lens distortion / dispersion, RGB shift and halftone) is ported to Kotlin / Android Canvas (AGSL on Android 13+) as `FxSonnet.kt` and `Sonnet*.kt`; PixiJS and pretext are not included, and the beat effects follow the player's live beat instead of Folia's offline beat grid.

## Service APIs (reference only)

- NeteaseCloudMusicApi (https://github.com/Binaryify/NeteaseCloudMusicApi) and api-enhanced (https://github.com/NeteaseCloudMusicApiEnhanced/api-enhanced), MIT.
- soundcloud.py (https://github.com/7x11x13/soundcloud.py), MIT.
- Music Party (https://github.com/tabidachinokaze/music-party, © tabidachinokaze), AGPL-3.0 — reference for the NetEase official Listen Together integration and the ported notification codec; see `licenses/music-party.md`.
- Navidrome / OpenSubsonic (https://github.com/navidrome/navidrome), GPL-3.0.

## Libraries

- AndroidX Media3, Jetpack Compose, AndroidX (Apache-2.0), OkHttp (Apache-2.0), ZXing (Apache-2.0), Guava (Apache-2.0), Kotlin coroutines (Apache-2.0).
- glslang 11.11.0 (https://github.com/KhronosGroup/glslang), from the Android NDK sources, compiled into `libolbyinefx.so` to compile the lyric styles' shaders to SPIR-V at run time: BSD-3-Clause (3Dlabs, LunarG, Google, ARM, Khronos, NVIDIA, AMD), the SPIR-V headers under the Khronos MIT-style license, and the Bison-generated parser under GPL-3.0 with the Bison special exception. Full text in `licenses/glslang-LICENSE.txt` (also bundled as `assets/licenses/glslang-LICENSE.txt`).
- Arm Accuracy Super Resolution (https://github.com/arm/accuracy-super-resolution-generic-library), MIT, © 2023 Advanced Micro Devices, Inc. and © 2024-2025 Arm Limited; itself derived from AMD FidelityFX Super Resolution 2.2.2 (MIT). Its temporal upscaling algorithm (balanced preset: reconstruct & dilate, depth clip, lock, Lanczos upsampling, history rectification and accumulation, RCAS sharpening) is ported to GLSL ES 3.00 fragment passes for the 町景 machi style in `ui/lyricfx/MachiAsr.kt`. Full text in `licenses/arm-asr-LICENSE.txt` (also bundled as `assets/licenses/arm-asr-LICENSE.txt`).

## 主题配色

内置主题「Catppuccin Mocha / Latte」「Rosé Pine / Dawn」「Tokyo Night」「Kanagawa」「Nord」「Dracula」「Everforest」的配色取自以下开源项目（均为 MIT 许可），仅使用其调色板数值：
catppuccin/catppuccin、rose-pine/rose-pine-theme、folke/tokyonight.nvim、rebelot/kanagawa.nvim、nordtheme/nord、dracula/dracula-theme、sainnhe/everforest。
