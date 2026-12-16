# Minecraft Live Chat Bridge

Komentar dan event live dari TikTok, YouTube, Twitch, dan donasi tampil di Minecraft (Fabric 1.21.4, singleplayer, sisi client).

```
TikTok / YouTube / Twitch / Donasi / Spotify  ->  Bridge Python  ->  ws://127.0.0.1:8765  ->  Mod Fabric
```

> PENTING: kode Java belum pernah dikompilasi oleh pembuatnya (tanpa akses jaringan). Kemungkinan ada beberapa error kompilasi kecil
> (nama method Yarn). Tempelkan pesan error `gradlew build` kalau muncul, dan akan diperbaiki.

## 1. Bridge (Python 3.12+)

```
cd bridge
pip install -r requirements.txt
python main.py --simulate      # uji tanpa live (komentar, gift, donasi, lagu palsu)
python main.py                 # jalankan sungguhan
```

Semua sumber bisa diatur dari dalam game (tombol **K** atau Mod Menu, kategori *Sources*). Isi di game dikirim ke bridge
saat tersambung dan menimpa `bridge/config.json` (kolom kosong diabaikan). Bridge tidak perlu di-restart.

| Sumber | Yang diisi | Catatan |
|---|---|---|
| TikTok | username | via library TikTokLive (tidak resmi) |
| YouTube | link/ID video live | mode `pytchat` tanpa API key, atau mode `api` dengan API key sendiri (kuota terbatas) |
| Twitch | nama channel / URL | membaca chat lewat IRC anonim; bits jadi gift, sub jadi member. Follow TIDAK tersedia (butuh OAuth) |
| Donation | satu atau banyak link donasi (tombol `+` menambah kolom) | HANYA link Saweria yang bisa dibaca (overlay URL berisi stream key, tidak resmi, format bisa berubah; `LIVECHAT_DEBUG=1` untuk pesan mentah). Situs lain (Trakteer dll.) tampil "unsupported" |
| Spotify | mode `local` (tanpa API, akun Free bisa) atau `api` | lihat bagian Spotify |

### Spotify
**Mode local (default, tanpa API, Free OK):** membaca lagu dari aplikasi desktop Spotify di PC yang sama. Windows: dari judul jendela Spotify (judul + artis saja, tanpa progres, tidak ada data saat dijeda). macOS: AppleScript (dengan progres). Linux: `playerctl`.

**Mode web (tanpa app, tanpa API):** membaca Spotify Web Player (open.spotify.com) yang terbuka di browser. Windows: judul jendela browser, jadi tab Spotify harus menjadi tab AKTIF di jendelanya (tanpa progres). macOS: AppleScript (Chrome/Edge/Brave/Safari). Linux: `playerctl` + MPRIS browser.

**Mode api (Premium/dev app):**
1. Buat app di https://developer.spotify.com/dashboard . Redirect URI: `http://127.0.0.1:8888/callback` (harus alamat loopback `127.0.0.1` dengan port, bukan `localhost`).
2. `python spotify_auth.py --client-id ID_ANDA --save` , login di browser. Refresh token tersimpan di `config.json`.
3. Aktifkan Spotify di pengaturan mod. Panel "sedang diputar" muncul saat ada lagu.

Rahasia (API key YouTube, refresh token Spotify) tersimpan sebagai teks biasa di `config/livechat.json` dan `bridge/config.json`. Jangan dibagikan.

## 2. Mod Fabric (JDK 21)

```
cd minecraft-mod
gradlew build
```
Ambil jar di `build/libs`, taruh di `mods/` bersama Fabric API. Mod Menu opsional.

## 3. Pengaturan (tombol K atau Mod Menu)

Antarmuka bergaya Mod Menu: sidebar kategori di kiri, daftar yang bisa di-scroll di kanan.
Bahasa (English / Bahasa Indonesia / 日本語) diganti lewat tombol di pojok kanan atas. Default: English.

- **General, Sources, Sounds, Particles, Colors, Animation, Connection**: pengaturan umum.
- **WIDGETS** (halaman terpisah): Chat Cards, Banner, Now Playing, Top Gifters, Goals. Tiap halaman punya
  pratinjau layar mini (data contoh, langsung berubah saat kamu mengatur), pemilih anchor 3x3, serta X, Y, Scale
  (tombol -/+ untuk penyesuaian halus). X/Y diukur dari anchor yang dipilih.
- **Sounds**: klik kotak suara untuk membuka pemilih (kotak cari + daftar scroll). Tab "Game sounds" berisi semua suara
  game (klik = dengar, klik dua kali = pilih). Tab "My files" untuk impor file milikmu: tempel path file .wav lalu Import,
  atau seret file ke jendela game. Hanya WAV/AIFF/AU; MP3/OGG harus dikonversi ke WAV dulu. File disalin ke `config/livechat/sounds/`.
- **Particles**: tiap kejadian punya partikel aliran dan ledakan, dipilih lewat pemilih yang sama (klik = pratinjau di dunia).
- Tombol bawah (Comment, Priority, Urgent, Gift, Follow, Likes, Donation, Song) mengirim kejadian contoh.

## 3b. Fitur

- Tag platform berwarna di chat ([TT] [YT] [TW] [SW]) dan lencana di kartu HUD/banner. Logo resmi tidak disertakan: default lencana teks berwarna. Untuk logo asli taruh PNG sendiri di `config/livechat/icons/` bernama `tiktok.png`, `youtube.png`, `twitch.png`, `saweria.png`.
- Suara kustom per kejadian dengan volume masing-masing.
- Top gifter (peringkat animasi, gabungan semua platform).
- Target follow / like / coin / member dengan bar animasi; setelah tercapai target bisa digandakan otomatis.
- Panel lagu Spotify (equalizer, teks berjalan, progres).
- Donasi tampil sebagai banner (nominal + pesan). Web view penuh (browser / MCEF) TIDAK dibuat.
- **Media share:** gambar/GIF atau thumbnail YouTube yang menyertai donasi tampil sebagai panel (widget "Media Share"). Hanya https; alamat lokal/privat ditolak, gambar maks 5 MB. Format payload Saweria untuk media adalah tebakan dan belum diuji.
- **Video donasi:** diputar (gambar + suara) lewat program luar yang harus terpasang di PC: **ffmpeg** (wajib) dan **yt-dlp** (untuk link YouTube/TikTok; link langsung .mp4/.webm cukup ffmpeg). Tanpa keduanya tampil thumbnail saja dan panel menulis alasannya. Video diunduh ke folder sementara (maks 25 MB, durasi dipotong sesuai pengaturan, default 20 dtk), lalu dihapus. ffmpeg hanya menerima file lokal. Resolusi 320 px, 12 fps; sinkron suara perkiraan. Path ffmpeg/yt-dlp bisa diisi manual di halaman Media Share. **Link YouTube:** yt-dlp sejak versi 2025.11.12 butuh JavaScript runtime (disarankan **Deno**, `winget install DenoLand.Deno`) agar unduhan YouTube berfungsi penuh; tanpa itu sering gagal. Media share Saweria bisa datang lewat overlay terpisah: tambahkan URL overlay Media Share-mu sebagai link donasi kedua (tombol `+`). Log bridge menulis "Donasi ... membawa media" atau "tanpa media yang dikenali" untuk tiap donasi. Kalau video gagal, alasannya ditulis di chat (pesan kuning "Video share: ...") dan di log game.
- **Widget web (seperti Browser Source OBS):** 3 slot (Settings > WIDGETS > Web widget 1-3). Isi URL (http/https) overlay apa pun, mis. alert atau goal stream. Bridge membuka halaman di **Chrome/Edge/Brave/Chromium tanpa jendela** (Edge sudah ada di Windows; tidak perlu paket tambahan), mengambil gambarnya 1-15 kali per detik lewat Chrome DevTools, lalu mod menggambarnya sebagai widget yang bisa diposisikan/diskalakan seperti widget lain. Latar halaman dibuat transparan. **Batasan:** hanya gambar (tanpa suara, tanpa klik), frame rate rendah, tiap widget menjalankan satu proses browser (memakai RAM ~100-200 MB). URL (bisa berisi token) disimpan sebagai teks biasa. Hanya http/https. Path browser bisa diisi manual. Tekan "Apply sources to bridge" setelah mengubah.
- **Opacity latar:** tiap widget punya slider "Background opacity" (0-100%) di halamannya, plus pengali global di General. 0 = hanya teks.
- **Tema settings:** gelap kalem, 4 pilihan (Midnight, Violet, Ocean, Ember) di General > Appearance.
- **Total donasi:** widget "Donation Total" (tersimpan antar sesi, opsional bar target, tombol reset).
- **Catatan:** widget "Note" (default MATI), isi bebas, `|` = baris baru.
- **Riwayat chat:** pesan yang sudah hilang dari layar disimpan; jumlahnya diatur (0-1000), yang lebih lama dihapus. Buka dengan tombol H atau `/livechat history`.
- Pesan connecting/disconnect dan error bridge bisa disembunyikan (Settings > General).
- Judul widget (Top Gifters, label target, Donation) bisa diganti; kosong = bawaan.
- Gaya animasi masuk: Slide, Fade, Zoom, Drop (kartu, banner, widget terpisah) di Settings > Animation.
- Logo platform: tombol Import (tempel path atau seret file; PNG/JPG/GIF), Reset kembali ke bawaan.
- **Simulasi:** tombol "Open simulation" di bawah Settings membuka layar penuh transparan dengan tombol kejadian palsu (komentar, priority, urgent, gift, follow, member, like, donasi + media, lagu) dan mode otomatis. Semuanya bohongan: data asli (target, ranking, riwayat, status koneksi, lagu, total donasi) disimpan saat masuk dan dipulihkan saat keluar; tombol Reset juga memulihkan. **Tes stream** menjalankan siaran palsu (Off / Quiet / Normal / Busy / Raid) lengkap dengan komentar, gift, like, follow, donasi (kadang dengan video uji dari ffmpeg), pergantian lagu, dan putus-sambung koneksi. "Connect sequence" menampilkan pesan connecting/connected. Bisa dipakai di menu utama (tanpa dunia). Catatan: pesan asli dari bridge yang masuk selama simulasi ikut dipulihkan/hilang. Tombol uji lama dihapus.

## 4. Perintah
`/livechat settings | history | simulate | status | reconnect | apply | reload | mode <chat|hud|both> | clear`
Uji: `test <normal|priority|urgent>`, `testgift <coin>`, `testdonate <rupiah>`, `testfollow`, `testlike <n>`, `testnow`,
`goal reset`, `topgifter reset`.

## 5. Aturan prioritas
Urgent > Priority > Normal. Kata kunci dicocokkan sebagai kata utuh ("stop" cocok, "stoppers" tidak). Gifter dan member otomatis Priority. Pengaturan di `bridge/config.json`.

## Batasan
- Library tidak resmi (TikTokLive, pytchat, Saweria, IRC Twitch) bisa rusak jika layanan berubah.
- Belum ada uji koneksi nyata ke platform mana pun dan belum ada uji kompilasi Java.

## Bridge sebagai satu file .exe (tanpa Python)
Mod Minecraft tetap dibutuhkan untuk menampilkan hasilnya; yang dibungkus hanya bridge Python-nya.
Windows `.exe` harus dibuat di Windows (PyInstaller tidak bisa membuatnya dari Linux/macOS):
1. **Di PC sendiri:** pasang Python 3.12+ (centang "Add python.exe to PATH"), lalu klik dua kali `bridge\build_exe.bat`. Hasilnya `bridge\dist\LiveChatBridge.exe` dan `config.json` di sebelahnya.
2. **Tanpa pasang Python:** unggah proyek ke repo GitHub, jalankan workflow "Build bridge exe" (tab Actions), lalu unduh artifact `LiveChatBridge-windows`.

Pemakaian: jalankan `LiveChatBridge.exe` (jendela hitam = bridge aktif), biarkan terbuka saat live. `config.json` dibaca dari folder yang sama dengan exe (dibuat otomatis dari bawaan jika belum ada). Opsi: `LiveChatBridge.exe --simulate`, `--print-only`, dan untuk Spotify mode API `LiveChatBridge.exe --spotify-auth --client-id ID --save`. Widget web memakai Chrome/Edge yang terpasang di PC. Antivirus kadang memberi peringatan palsu pada exe PyInstaller; itu hal umum.

## Build mod lewat GitHub Actions (tanpa pasang Java/Gradle)
Unggah proyek ke GitHub, buka tab **Actions > Build mod (1.21.4) > Run workflow**. Jar hasilnya ada di **Artifacts**; kalau gagal, `build.log` ikut terunggah.

## Versi Minecraft
Mod ini untuk **Minecraft 1.21.4** (Fabric). Minecraft 26.x memakai API tampilan yang berbeda (GuiGraphicsExtractor, tanpa obfuscation, Java 25), jadi perlu build terpisah.
