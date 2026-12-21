# Freefify

Music player Android lokal dengan lirik melayang. Putar musik dari folder HP kamu, lengkap dengan lirik sinkron, transliterasi berbagai bahasa, dan kontrol media di notification bar.

[![Latest Release](https://img.shields.io/github/v/release/SpexID/Freefify)]([https://github.com/SpexID/Freefify/releases/latest](https://release-assets.githubusercontent.com/github-production-release-asset/1466610177/c55fc5ab-73de-41ee-89e5-9520a02dbbc3?sp=r&sv=2018-11-09&sr=b&spr=https&se=2026-12-21T11%3A00%3A08Z&rscd=attachment%3B+filename%3DFreefify.apk&rsct=application%2Fvnd.android.package-archive&skoid=96c2d410-5711-43a1-aedd-ab1947aa7ab0&sktid=398a6654-997b-47e9-b12b-9515b896b4de&skt=2026-12-21T09%3A59%3A59Z&ske=2026-12-21T11%3A00%3A08Z&sks=b&skv=2018-11-09&sig=9hU71M0LA6AmokgrT96DMEBQJ0ctlnms3YglzqqF774%3D&jwt=eyJ0eXAiOiJKV1QiLCJhbGciOiJIUzI1NiJ9.eyJpc3MiOiJnaXRodWIuY29tIiwiYXVkIjoicmVsZWFzZS1hc3NldHMuZ2l0aHVidXNlcmNvbnRlbnQuY29tIiwia2V5Ijoia2V5MSIsImV4cCI6MTc5Nzg1MDM5NiwibmJmIjoxNzk3ODQ4NTk2LCJwYXRoIjoicmVsZWFzZWFzc2V0cHJvZHVjdGlvbi5ibG9iLmNvcmUud2luZG93cy5uZXQifQ.yxd0ivGsUKjWlsfPmTPEfdVeAHJ66VmJeq_7lRv8xzw&response-content-disposition=attachment%3B%20filename%3DFreefify.apk&response-content-type=application%2Fvnd.android.package-archive))
![Android](https://img.shields.io/badge/Android-10%2B-green)

---

## 📥 Download

[**⬇️ Download APK terbaru**](../../releases/download/release/Freefify.apk)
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
