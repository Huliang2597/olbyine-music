# Glasmio 0.1.8 for Olbyine

This Android library replaces the published glasmio-glass module. It uses the
published Kotlin and C++ sources of io.github.neoruaa.glasmio:glasmio-glass:0.1.8.
The menu package includes the menu host and row functions from IosMenus.kt,
MenuDragTargets.kt, MenuPanelMotion.kt and two layout declarations from
IosCascadingMenu.kt in glasmio-ui 0.1.8. Other controls still use the original
glasmio-ui dependency. The app supplies its existing icon resolver.

[Upstream](https://github.com/NEORUAA/Glasmio) is licensed under Apache 2.0.
The original notices for the renderer and menu code are included in
[src/main/resources/META-INF/glasmio](src/main/resources/META-INF/glasmio).

## Changes

- An external trigger without a toolbar group or pixel portal presents its preview
  as soon as composition finishes. A real pixel transfer still synchronizes windows.
- For a single analytic outline, both native material passes and the portal call
  the same rounded field directly. Both contour axes, the 0.5 normal mix, the
  seven spectral rays, the blur kernel, and the full displacement are preserved.
  A second lobe or a Gaussian field uses the general renderer.
- Build the plain menu programs off the interaction path when possible. A miss
  immediately follows the normal creation path. Mutable shader builders have
  one owner at a time. Both material passes are keyed by complete source, with
  bounded idle storage, uniform reset, and no extra child shader inputs.
- Limit optical work to the original packing clip. Keep every mip source and
  interpolation guard. The SDR path can reuse the live, unfiltered base layer.
  Capture bounds grow outward in whole-pixel increments during overshoot.
- Request hardware acceleration when creating the popup window. On a hardware
  canvas a plain menu can retain the private draw of its live atlas RenderNode.
  Upload the atlas coordinates and highlight matrix again when their inputs or
  shader owner change. Each draw still snapshots the current shader parameters.
- Skip recording a lens again while its relative transform, size, filters and source
  revision are unchanged. The captures reference the live source node, so HWUI still
  refreshes their pixels. Upstream 0.1.8 has a similar StaticRenderKey; this one also
  covers lenses that move together with the page.
- Keep the finished material as one texture while every source is a single flat color.
  Scrolling then moves that texture. Owners declare this with fillsBoundsUniformly.
- LayerBackdrop publishes its consumer count, so an owner can rasterize a page once
  per frame at full resolution when several lenses read it.
- BackdropMotion lets an owner redraw lenses for motion that has no layout pass,
  without rebuilding their filters.
- GlasmioMenu can draw in the current window (inWindow) for a menu above the page. This
  avoids a popup surface, a second window per animated frame and the window relayouts.
- The compact popup transition advances in the layer and draw phases instead of composing
  the whole menu for each frame.
- HWUI walks a captured page once for every reference to it, and nested lenses multiply
  those walks. The mip chain is now a line: each pass carries the finished levels of the
  pass before it, so the page is referenced once (twice for a large capture, whose first
  level keeps its own target). The optical pass writes its result beside the cropped raw
  capture, so the material pass reads one image. Levels, kernels and resolution are the same.
- The passes of that line are one chained RenderEffect on one layer. Each level is still
  rendered on its own, but it no longer needs a RenderNode surface for its input, which was
  half of the render targets of a lens. A small capture is drawn straight into that layer and
  its optical pass ends the chain. A chained filter only evaluates what its consumer shows, so
  every consumer shows the whole packed image. The results match the separate layers exactly.
- A menu that grows out of a glass button shows the raw capture from the base texture
  instead of drawing the page a second time (SDR, hardware canvas).
- ShaderPrograms compiles the programs of the last run on a worker at startup, each for one
  owner. A miss compiles on the spot as before. The record of an earlier build is still used
  as a hint, so an app update does not start cold.
- RoutedBackdrop lets an owner name the captures that currently hold the pixels behind a
  control, such as the one list below a bottom bar, in place of the whole page.
- The module started from 0.1.7. All changes of 0.1.8 are merged by hand on top of the work
  above: fused control glass, the highlight cache, HDR highlights, static captures, scroll
  edges and progressive blur for headers, fused header groups and the menu transitions.
- NativeGlassDamageLink repaints a whole pass when anything below it changes. HWUI would
  otherwise repaint only the captured area and leave mip or optical texels beside it stale.
- Keep the parameter list of every public function of the original library. glasmio-ui is
  a prebuilt binary. A new parameter, even with a default, changes the compiled name and
  crashes its controls at run time, while the build still passes.
- An open menu that changes height shows its rows at their own size and reveals them with
  the panel. The original stretched the whole list to the panel's spring, which squashed the
  text while a submenu expanded. The panel now takes each step of an animated resize in the
  layout pass that measured it. Opening and closing keep the original stretch.
- Use the nativePaint API from Compose 1.13. Native sources match 0.1.8.

The local unit tests run with `./gradlew :glasmio-glass:testDebugUnitTest`.
They exercise spring reversals, sample bounds, program generation, popup flags,
uniform updates and recording invalidation. They do not measure on-device frame timing.
