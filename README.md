# 📱 GameTrans Android - Aplikasi Android Penerjemah Teks Game Real-time

**GameTrans Android** adalah aplikasi Android native (Kotlin + Jetpack Compose) yang dirancang khusus untuk para gamer di Android. Aplikasi ini dapat menerjemahkan teks dialog game yang tidak memiliki bahasa Indonesia (seperti game JRPG, Visual Novel, Gacha Jepang/Inggris/Mandarin/Korea, atau game emulator PPSSPP/AetherSX2/Switch) secara langsung saat game sedang dimainkan!

Aplikasi ini menggunakan sistem **Floating Bubble (Gelembung Melayang)** yang berada di sisi layar HP. Tanpa perlu keluar dari game, Anda cukup mengetuk gelembung melayang tersebut untuk membaca teks layar dan memunculkan terjemahan Bahasa Indonesia secara instan!

---

## ✨ Fitur Unggulan

- **Tanpa Butuh Akses Root (No Root Required)**:
  Menggunakan API resmi Android `MediaProjection` untuk menangkap layar game dan `SYSTEM_ALERT_WINDOW` untuk overlay jendela melayang.
- **Gelembung Melayang Fleksibel (Draggable Floating Bubble)**:
  Bisa digeser ke sisi mana pun pada layar HP Anda agar tidak menutupi tombol kontrol game.
- **On-Device OCR Cepat (Google ML Kit Text Recognition)**:
  Mengenali teks:
  - **Jepang (Kanji, Hiragana, Katakana)**
  - **Inggris & Bahasa Latin**
  - **Mandarin (Aksara Hanzi)**
  - **Korea (Hangul)**
- **Floating HUD Subtitle (Subtitle Melayang Bergaya Game)**:
  Menampilkan hasil terjemahan dalam kotak subtitle hitam transparan yang elegan dengan teks warna kuning kontras tinggi, sangat mudah dibaca saat bermain game.
- **Audio Text-to-Speech (TTS)**:
  Tombol speaker untuk mendengarkan pengucapan dialog.
- **Tombol Salin Cepat (Copy to Clipboard)**:
  Untuk menyalin teks terjemahan jika dibutuhkan.
- **Sistem Cache Dialog Otomatis**:
  Percakapan atau menu yang sering muncul berulang (seperti *Attack, Item, Quest, Yes, No*) akan langsung tampil seketika (0ms) tanpa memakan kuota internet.

---

## 🛠️ Arsitektur & Struktur Proyek

```text
game-translator-android/
├── app/
│   ├── build.gradle.kts                         # Dependensi Compose, ML Kit OCR, Material 3
│   └── src/main/
│       ├── AndroidManifest.xml                  # Izin Overlay, Foreground Service, MediaProjection
│       ├── java/com/gametrans/app/
│       │   ├── MainActivity.kt                  # UI Jetpack Compose untuk konfigurasi & aktivasi
│       │   ├── service/
│       │   │   ├── FloatingBubbleService.kt     # Foreground Service untuk tombol gelembung melayang
│       │   │   └── ScreenCaptureManager.kt      # MediaProjection screen capture engine
│       │   ├── ocr/
│       │   │   └── GameOcrManager.kt            # Google ML Kit Text Recognition (JP, EN, ZH, KO)
│       │   ├── translation/
│       │   │   ├── TranslationManager.kt        # Multi-engine translation (Online + Offline ML Kit)
│       │   │   └── TranslationCache.kt          # Penyimpanan cache dialog lokal
│       │   └── ui/theme/                        # Cyberpunk Dark Gaming Theme
│       └── res/
│           ├── layout/                          # Layout XML untuk gelembung dan dialog HUD
│           │   ├── layout_floating_bubble.xml
│           │   ├── layout_translation_dialog.xml
│           │   └── layout_crop_overlay.xml
│           ├── drawable/                        # Vektor ikon game, gelembung, speaker, salin
│           └── values/                          # Strings, colors, dan themes
├── build.gradle.kts                             # Top-level build script
├── settings.gradle.kts                          # Module and repository settings
├── gradle.properties
└── README.md                                    # Petunjuk lengkap
```

---

## 🚀 Cara Membuka & Membuat APK (Build APK)

### Build dari source

Buka folder hasil clone di Android Studio, lalu tunggu Gradle Sync. Untuk build lewat terminal, gunakan JDK 17 dan Android SDK 34.

```bash
git clone https://github.com/Grenvernn/Translator.git
cd Translator
./gradlew assembleDebug
```

### Pilih APK sesuai perangkat

Hasil build ada di `app/build/outputs/apk/debug/`. Build GitHub Actions juga menyediakan ketiga file lewat artifact **GameTrans-Debug-APKs**.

| Perangkat | APK hasil build lokal |
| --- | --- |
| HP Android ARM 64-bit | `app-arm64-v8a-debug.apk` |
| HP Android ARM 32-bit | `app-armeabi-v7a-debug.apk` |
| Emulator Android x86-64 | `app-x86_64-debug.apk` |

APK juga tersedia di [GitHub Releases](https://github.com/Grenvernn/Translator/releases). Buka APK di perangkat untuk memasangnya atau gunakan `adb install <nama-file.apk>`.

---

## 🎮 Panduan Menggunakan Saat Bermain Game

1. **Buka Aplikasi GameTrans**:
   - Di tampilan awal, jika muncul kartu merah peringatan izin, klik **"Beri izin overlay"** untuk mengaktifkan izin *"Display over other apps"* (Tampilkan di atas aplikasi lain).
2. **Pilih Bahasa Game**:
   - Pilih bahasa asal game Anda: **Jepang (JA)**, **Inggris (EN)**, **Mandarin (ZH)**, atau **Korea (KO)**.
   - Bahasa tujuan sudah disetel otomatis ke **Bahasa Indonesia**.
3. **Klik Tombol "Mulai Layanan Gelembung Melayang"**:
   - Sistem Android akan memunculkan konfirmasi izin perekaman layar (*Start recording/casting*). Klik **"Start now"** / **"Mulai sekarang"**.
   - Ikon gelembung melayang akan langsung muncul di tepi layar HP Anda.
4. **Buka Game Anda**:
   - Jalankan game apa saja yang ingin Anda mainkan.
   - Anda bebas menyeret (*drag*) gelembung melayang ke posisi manapun yang nyaman dan tidak menutupi kontrol game.
5. **Terjemahkan Dialog Game**:
   - Saat muncul dialog percakapan atau menu yang ingin diterjemahkan, cukup **ketuk sekali ikon gelembung tersebut**.
   - GameTrans akan memotret layar, membaca tulisan game dengan AI OCR, dan memunculkan kotak subtitle terjemahan Bahasa Indonesia di bagian bawah layar!
   - Tekan tombol speaker untuk mendengarkan suara, atau tombol salin untuk menyalin teks.
