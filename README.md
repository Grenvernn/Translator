# GameTrans

GameTrans menerjemahkan teks game Android ke Bahasa Indonesia tanpa perlu root. Saat dialog atau menu muncul, ketuk gelembung melayang untuk membaca dan menerjemahkan teks yang ada di layar.

**Bahasa sumber** · Jepang, Inggris, Mandarin, dan Korea

## Unduh dan pasang

GameTrans mendukung **Android 8.0 ke atas**. Pilih APK sesuai arsitektur perangkat.

| Perangkat | GameTrans v1.0.9 |
| --- | --- |
| HP Android ARM 64-bit | [Unduh APK arm64-v8a](https://github.com/Grenvernn/Translator/releases/download/v1.0.9/GameTrans-arm64-v8a.apk) |
| HP Android ARM 32-bit | [Unduh APK armeabi-v7a](https://github.com/Grenvernn/Translator/releases/download/v1.0.9/GameTrans-armeabi-v7a.apk) |
| Emulator Android x86-64 | [Unduh APK x86_64](https://github.com/Grenvernn/Translator/releases/download/v1.0.9/GameTrans-x86_64.apk) |

Buka file APK di perangkat untuk memasangnya. Jika Android meminta izin, aktifkan **Izinkan dari sumber ini** untuk aplikasi yang membuka file tersebut.

**Catatan pembaruan.** APK di GitHub Releases adalah build debug. Pembaruan langsung memerlukan APK yang ditandatangani dengan keystore yang sama agar data aplikasi tetap tersimpan. [Lihat semua rilis](https://github.com/Grenvernn/Translator/releases)

## Cara pakai

1. Buka **GameTrans**. Ketuk **Beri izin overlay**, lalu izinkan GameTrans tampil di atas aplikasi lain.
2. Pilih **Bahasa game** dan mode tampilan yang diinginkan.
3. Ketuk **Mulai gelembung** dan setujui izin tangkapan layar Android.
4. Buka game, lalu ketuk gelembung saat dialog atau menu yang ingin diterjemahkan muncul. Geser gelembung jika menutupi kontrol game.
5. Untuk mengakhiri sesi, buka GameTrans dan ketuk **Hentikan gelembung**.

| Mode | Hasil di layar |
| --- | --- |
| **Di atas teks** | Terjemahan muncul di posisi teks yang terbaca. Sesuaikan latarnya lewat **Opasitas latar**. Jika hasil tidak muat atau akan bertabrakan, GameTrans menampilkannya di panel subtitle. |
| **Subtitle** | Mode awal GameTrans. Hasil muncul di panel bawah yang bisa digeser dan digulir. Ketuk **Lihat teks asli** jika ingin membandingkan dengan sumber. |

## Cara kerja terjemahan

- Android `MediaProjection` mengambil gambar layar saat gelembung diketuk. Google ML Kit membaca teks dari gambar di perangkat.
- GameTrans mencoba terjemahan online terlebih dahulu dengan mengirim teks yang terbaca ke layanan Google Translate. Saat layanan online gagal, GameTrans mencoba model terjemahan ML Kit di perangkat. Pengunduhan model pertama kali memerlukan internet.
- Hasil yang berhasil diterjemahkan disimpan di cache lokal agar teks yang sama bisa ditampilkan kembali tanpa permintaan terjemahan baru.

## Build dari source

Gunakan **JDK 17** dan **Android SDK 34**. Buka folder `Translator` di Android Studio dan jalankan Gradle Sync, atau build dari terminal.

```bash
git clone https://github.com/Grenvernn/Translator.git
cd Translator
bash ./gradlew assembleDebug
```

APK hasil build tersedia di `app/build/outputs/apk/debug/`.

| ABI | File hasil build |
| --- | --- |
| `arm64-v8a` | `app-arm64-v8a-debug.apk` |
| `armeabi-v7a` | `app-armeabi-v7a-debug.apk` |
| `x86_64` | `app-x86_64-debug.apk` |

Sebagai alternatif, [GitHub Actions](https://github.com/Grenvernn/Translator/actions/workflows/build-apk.yml) menyediakan ketiganya dalam artifact **GameTrans-Debug-APKs**.

## Struktur kode

| Bagian | Tanggung jawab |
| --- | --- |
| [`MainActivity.kt`](app/src/main/java/com/gametrans/app/MainActivity.kt) | Layar pengaturan Jetpack Compose dan izin tangkapan layar |
| [`service/`](app/src/main/java/com/gametrans/app/service) | Gelembung, overlay, dan sesi tangkapan layar |
| [`ocr/`](app/src/main/java/com/gametrans/app/ocr) | Pengenalan dan pengelompokan teks game |
| [`translation/`](app/src/main/java/com/gametrans/app/translation) | Terjemahan online, cadangan offline, dan cache |
| [`res/layout/`](app/src/main/res/layout) | Layout Android untuk gelembung dan overlay |
