# Freefify

Music player Android lokal dengan lirik melayang. Putar musik dari folder HP kamu, lengkap dengan lirik sinkron, transliterasi berbagai bahasa, dan kontrol media di notification bar.

[![Latest Release](https://img.shields.io/github/v/release/SpexID/Freefify)](https://github.com/SpexID/Freefify/releases/latest)
![Android](https://img.shields.io/badge/Android-10%2B-green)

---

## 📥 Download

[**⬇️ Download APK terbaru**][(../../releases/latest)](https://github.com/SpexID/Freefify/releases/download/release/Freefify.apk)

Atau langsung ke [halaman Releases](../../releases) untuk melihat semua versi.

> ⚠️ APK ini untuk **Android 10 (API 29) ke atas**. Butuh izin "Install from unknown sources".

---

## ✨ Fitur

- Putar musik dari folder lokal
- Lirik melayang — tampil di atas aplikasi lain
- Queue management
- Pencarian lirik lagu & artis otomatis
- Manajemen lirik— cari, edit, hapus, paste manual
- Dukungan lirik sinkron (SYNC) & plain (PLAIN)
- Transliterasi lirik berbagai bahasa** — via Kuromoji
- Mini player dengan kontrol lengkap
- Kontrol media di notification bar

---

## 📱 Kompatibilitas

| Detail | Aplikasi |
|---|---|
| **Min Android** | Android 10 (API 29) |
| **Target SDK** | Android 14 (API 34) |
| **APK size** | ~29+ MB (tergantung isi folder musik) |

---

## 🔐 Izin yang Dibutuhkan

| Izin | Untuk apa |
|---|---|
| **Baca file musik** | Scan folder musik di HP |
| **Tampil di atas aplikasi lain** | Fitur lirik melayang |
| **Notifikasi** | Kontrol media di notification bar |

---

## 🐛 Catatan

- Mohon gunakan lagu yang lisensinya Anda miliki dan gunakan aplikasi ini dengan bijak.
- Lirik diunduh dari LRCLIB — butuh koneksi internet.

---

## 📦 Cara Install

1. Download APK dari halaman [Releases](../../releases/latest)
2. Buka file APK di HP
3. Izinkan **"Install from unknown sources"** kalau diminta
4. Install
5. Buka app → pilih folder musik → mulai putar

---

## 🛠️ Build Sendiri

```bash
git clone https://github.com/SpexID/Freefify.git
cd Freefify
./gradlew assembleRelease
