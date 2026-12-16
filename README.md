# Document Slider

Viewer gambar, PDF, dan dokumen Word (.doc/.docx) dengan album buatan sendiri. Ada dua versi:

## Android (5.0+ & 4.0+ Legacy)
Folder `app/` memakai dua *build flavor*:
- **`modern` (Android 5.0+ / minSdk 21, ringan)**: `gradlew assembleModernRelease` -> `app/build/outputs/apk/modern/release/app-modern-release.apk`
- **`legacy` (Android 4.0+ / minSdk 14, release terpisah)**: `gradlew assembleLegacyRelease` -> `app/build/outputs/apk/legacy/release/app-legacy-release.apk` (membundel `PdfiumAndroid` untuk render PDF di Android 4.0–4.4 dan memakai `PdfRenderer` bawaan di Android 5.0+).
- Album, pengaturan, dan anotasi otomatis dicadangkan ke `Documents/DocumentSlider/` agar tetap ada saat uninstall & install ulang; tersedia juga menu **Cadangan & Pulihkan** (ekspor/impor satu file `.json`).

## Windows 10 / 11 (x64)
Folder `windows/DocumentSlider/` (WPF, .NET 8). Build jadi satu file `.exe` mandiri (tidak perlu memasang .NET):

```
cd windows\DocumentSlider
dotnet publish -c Release -r win-x64 --self-contained true -o ..\publish ^
  -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -p:EnableCompressionInSingleFile=true -p:DebugType=none
```

- PDF memakai mesin PDF bawaan Windows; dokumen Word ditampilkan lewat Microsoft Edge WebView2 Runtime (sudah ada di Windows 11 dan Windows 10 yang ter-update).
- Data (album, pengaturan) disimpan di `%APPDATA%\DocumentSlider`.
- Argumen baris perintah: `DocumentSlider.exe <file atau folder>`, `--picker`, `--albums`, `--album=NAMA`.
- Bisa dipakai lewat Explorer: klik kanan file -> Buka dengan -> DocumentSlider.exe.

PDF punya dua mode tampilan, diganti dengan tombol **PDF: Scroll / Slide** di viewer (Windows: tombol P; pilihan diingat): **Scroll** = satu dokumen yang di-scroll, **Slide** = satu slide per halaman, geser kiri-kanan pindah halaman lalu lanjut ke file berikutnya.

Fitur yang sama di kedua versi: buka folder sebagai thumbnail (urut nama), viewer layar penuh dengan geser kiri-kanan,
filter Gambar/PDF/Dokumen, pilih folder untuk mempersempit pencarian, album dengan urutan manual, serta **anotasi pensil free-form**
(tersedia di gambar, PDF mode Scroll/Slide, dan dokumen Word; pilihan warna preset & kustom, ketebalan garis, Undo, Hapus, tersimpan otomatis per file tanpa mengubah file asli; di Windows tekan `A` untuk anotasi dan `Ctrl+Z` untuk Undo).

