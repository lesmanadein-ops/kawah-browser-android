# Kawah Browser (Android · Rust Core + Kotlin WebView)

Proyek starter browser Android ringan yang terinspirasi dari fitur khas **Madify** (Kawah Hidup, Tab Bara, Meter Api, Batas Memori, dan Adblock), dibangun dengan arsitektur hybrid:

- **Rust Core (`rust-core/src/lib.rs`) → `libkawah_core.so`**
  - Pemblokir iklan & pelacak berbasis pencocokan domain/subdomain cepat
  - Manajemen state tab, **Meter Api**, dan batas memori otomatis
  - Pelacakan timer **Tab Bara** (5–60 menit) dan pembersihan sesi saat kedaluwarsa
  - Normalisasi URL & pencarian (DuckDuckGo)
- **Thin Kotlin Host (`app/src/main/java/com/kawah/browser/`)**
  - Host multi-tab `Android WebView` dengan `shouldInterceptRequest` ke Rust adblocker
  - Beranda **Kawah Hidup** (`assets/home.html`) yang langitnya mengikuti jam dan lavanya mengikuti pemakaian RAM
  - Satu klik badge **🔥** untuk menidurkan seluruh tab latar belakang

## Cara Build APK via GitHub Actions

1. Ekstrak folder `kawah-browser-android` ini lalu push ke repositori GitHub baru:
   ```bash
   git init
   git add .
   git commit -m "Initial Kawah Browser Rust + Kotlin starter"
   git branch -M main
   git remote add origin https://github.com/<username>/kawah-browser-android.git
   git push -u origin main
   ```
2. Buka tab **Actions** di repositori GitHub kamu → workflow **Build Kawah Browser APK** akan berjalan otomatis (bisa juga dipicu manual lewat *Run workflow*).
3. Setelah hijau, unduh artefak **`kawah-browser-debug-apk`** dan pasang di HP Android (arm64-v8a, Android 8.0+).

## Catatan Pengembangan Lanjutan

- Menambahkan **Persistent Keystore** di GitHub Secrets supaya update APK bisa dipasang langsung (*in-place*) tanpa uninstall.
- Memuat daftar filter EasyList / host tambahan dari file lokal atau URL ke `ADBLOCK_DOMAINS` di Rust.
- Menambahkan penyimpanan bookmark & riwayat berbasis JSON/SQLite di Rust core.
- Menambahkan fitur download manager, tema warna tambahan, dan DNS terenkripsi (DoH).
