# Document Slider

Image, PDF, and Word document (`.doc`/`.docx`) viewer with custom albums and freehand annotations. Available for Android and Windows:

## Android (5.0+ & 4.0+ Legacy)
Located in `app/` with two build flavors (bilingual **English / Indonesian** UI, defaulting to English):
- **`modern` (Android 5.0+ / minSdk 21, lightweight)**:
  `./gradlew assembleModernRelease` -> `app/build/outputs/apk/modern/release/app-modern-release.apk`
- **`legacy` (Android 4.0+ / minSdk 14, separate release)**:
  `./gradlew assembleLegacyRelease` -> `app/build/outputs/apk/legacy/release/app-legacy-release.apk` (bundles `PdfiumAndroid` for PDF rendering on Android 4.0–4.4 and uses built-in `PdfRenderer` on Android 5.0+).
- **Landscape full-width & scrollable viewer**: rotating to landscape fits images and PDF slides to full width with smooth vertical scrolling/fling, while portrait keeps fit-to-screen framing.
- **Photo Document**: photograph sheet music or printed documents from Home or inside any Album, trim margins or adjust 4 corners with a live magnifier loupe, save to `DCIM/Camera`, and view or add directly to albums.
- Albums, settings (language, PDF mode, filters, pen color & width), and annotations are automatically backed up to `Documents/DocumentSlider/` to survive uninstall & reinstall; **Backup & Restore** also supports manual JSON export/import.

## Windows 10 / 11 (x64)
Located in `windows/DocumentSlider/` (WPF, .NET 8). Builds into a standalone single-file `.exe` (no .NET installation required):

```
cd windows\DocumentSlider
dotnet publish -c Release -r win-x64 --self-contained true -o ..\publish ^
  -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -p:EnableCompressionInSingleFile=true -p:DebugType=none
```

- PDFs use the built-in Windows PDF engine; Word documents render via Microsoft Edge WebView2 Runtime (included in Windows 11 and updated Windows 10).
- Data (albums, settings) is stored in `%APPDATA%\DocumentSlider`.
- Command-line arguments: `DocumentSlider.exe <file or folder>`, `--picker`, `--albums`, `--album=NAME`.
- Supports Windows Explorer integration: right-click a file -> Open with -> `DocumentSlider.exe`.
- **Landscape full-width & scrollable image viewer**: in a wide (landscape) window, images taller than the window fit to full width and scroll vertically (mouse wheel / drag; `Ctrl` + wheel to zoom), while a portrait window keeps fit-to-window framing.
- **Photo Document** (Home card, or the **Foto dokumen** button inside any Album): pick photos of sheet music or printed documents, trim margins or adjust 4 corners / 4 edges with a live magnifier loupe (perspective-corrected), rotate 90°, save to `Pictures\Camera Roll`, then view or add directly to albums. Photos can also be dragged into the screen.

## Shared Features
- Browse any folder as a thumbnail grid (natural name sort) or search across storage with **Image / PDF / Document** filters and folder scope narrowing.
- Full-screen swipe viewer with pinch-to-zoom, double-tap zoom, and custom manually-ordered albums.
- Two PDF display modes toggled via **PDF: Scroll / Slide** (Windows: `P` key; remembered per user): **Scroll** (continuous vertical document) and **Slide** (one slide per page, swiping past the first/last page advances to the previous/next file).
- **Non-destructive freehand pencil annotations** across images, PDFs (Scroll & Slide modes), and Word documents, with preset & custom RGB/Hex colors, 3 stroke widths, Undo, and Clear (Windows shortcuts: `A` to toggle annotation mode, `Ctrl+Z` to Undo).
