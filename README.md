# Image2Map

Image2Map is a client-side Fabric mod for **Minecraft Java Edition 1.21.11**. It takes an image from your clipboard, converts it to the colours a Minecraft map can actually show, previews it inside a map-style frame, and can apply it as a **local override** to the filled map you are holding.

## Important: what the override can and cannot do

- A map's pixel data belongs to the server. Image2Map changes only your client's copy of a map's colours.
- Other players never see the change. The server's next update to that map replaces it.
- Overrides are re-applied automatically while they are active, and **Remove** / **Reset All Overrides** in the Map Manager restores the colours the client had before the override.
- Apply to Held Map only works when the held map's ID matches the ID in the Map ID field. The mod refuses to write into a different map.

Real, server-visible map changes need a server-side plugin with permission to edit map data. That is outside the scope of a client-only mod.

## Features

- Paste an image with **Ctrl+V** or the **Paste / Replace** button (PNG, JPEG, or any clipboard image).
- **Import File** as a backup (native file picker, PNG and JPEG).
- Conversion to the real map palette, with Fit, Fill (crop), and Stretch modes, image scale, manual positioning, target resolution (32, 64, 128), pixelation, brightness, contrast, saturation, optional Floyd-Steinberg dithering, and palette selection.
- Split, Map, and Original preview modes, with zoom and a checkerboard background.
- Map ID validation, recent IDs, and **Use Held Map ID**.
- Export the converted map as a 128x128 PNG into `.minecraft/image2map-exports/`.
- Settings, the last image, and overrides persist between launches in `config/image2map/`.
- Open the editor with **I** (rebindable under Controls, category "Image2Map").

## Requirements to build

- JDK 21
- Internet access to `maven.fabricmc.net` and Maven Central (GitHub Actions has this)

## Build with GitHub Actions (no local compile needed)

1. Create a new GitHub repository.
2. Upload every file from this ZIP, including the hidden `.github` folder.
3. Open the **Actions** tab, choose **Build Image2Map**, and click **Run workflow**. Pushes also trigger it.
4. When the run finishes, download the **image2map** artifact. It contains `image2map-1.0.0.jar`.

## Build locally

```bash
./gradlew clean build      # Windows: gradlew.bat clean build
```

The jar is written to `build/libs/`.

## Install

1. Install the Fabric Loader 0.18.1 or newer for Minecraft 1.21.11.
2. Install Fabric API 0.140.2+1.21.11 or newer.
3. Put `image2map-1.0.0.jar` in your `mods` folder.

## Versions used

| Component | Version |
|---|---|
| Minecraft | 1.21.11 |
| Yarn mappings | 1.21.11+build.3 |
| Fabric Loader | 0.18.1 |
| Fabric API | 0.140.2+1.21.11 |
| Fabric Loom | 1.14 (`net.fabricmc.fabric-loom-remap`, because 1.21.11 is obfuscated) |
| Gradle | 8.14.9 |
| Java | 21 |

If a version fails to resolve, check the current recommendations at https://fabricmc.net/develop/ and update `gradle.properties` and `build.gradle`.

## Project layout

```
src/main/java/com/image2map/
  Image2MapClient.java            client entrypoint, tick hooks
  config/ConfigManager.java       JSON settings
  clipboard/ClipboardManager.java clipboard and file import
  image/ImageProcessor.java       scaling, positioning, adjustments, pixelation
  image/MapColorConverter.java    map palette quantisation and dithering
  image/ConversionSettings.java   immutable conversion options
  map/MapOverrideManager.java     local overrides on held and loaded maps
  ui/Image2MapScreen.java         editor UI
  ui/PixelRaster.java             fast pixel-art drawing
  ui/KeybindManager.java          keybind
```

## Known limitations

- The screen uses Minecraft's standard button style with a custom dark theme. Button textures are not fully restyled.
- Drag and drop is not supported. Use Ctrl+V, Paste, or Import File.
- The settings rows are not scrollable, so very short windows can clip the lower rows. A larger GUI scale or window fixes it.
- The file picker is a native dialog, so it briefly pauses the game while open.
- Overrides depend on how the client renders map data. If a future Minecraft version stops reading the client's map colour array, the override will stop showing.

## License

MIT. See `LICENSE`.
