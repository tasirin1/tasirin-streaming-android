package id.tasirin.streaming

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class LogicTest {
    @Test fun challenge163KodeAcakWsDanCap() {
        // S4: kode acak 8 char dari alfabet tanpa huruf mirip,
        // indeks sumber acak dilipat aman.
        var i = 0
        val code = Logic.randomRoomCode { bound ->
            assertEquals(32, bound)
            i++
        }
        assertEquals(8, code.length)
        assertTrue(code.all { it in Logic.ROOM_CODE_ALPHABET })
        assertEquals(
            "AAAAAAAA",
            Logic.randomRoomCode { -1 + 1 }
        )
        // S3: aksi sync allowlist + jeda per aksi.
        assertTrue(Logic.isSyncSendAction("anchor"))
        assertFalse(Logic.isSyncSendAction("promoted"))
        assertTrue(Logic.isSyncRecvAction("promoted"))
        assertFalse(Logic.isSyncRecvAction("ledak"))
        assertFalse(Logic.syncSendAllowed("ledak", 0, 99999))
        assertFalse(Logic.syncSendAllowed("anchor", 1000, 2500))
        assertTrue(Logic.syncSendAllowed("anchor", 1000, 3000))
        assertFalse(Logic.syncSendAllowed("play", 1000, 1100))
        assertTrue(Logic.syncSendAllowed("pause", 1000, 1200))
        assertFalse(Logic.isWsFrameAllowed(Logic.MAX_WS_FRAME_CHARS + 1))
        assertTrue(Logic.isWsFrameAllowed(Logic.MAX_WS_FRAME_CHARS))
        // S4: bentuk token rotasi.
        assertTrue(Logic.isRoomTokenShape("a".repeat(24)))
        assertFalse(Logic.isRoomTokenShape("pendek"))
        assertFalse(Logic.isRoomTokenShape("a".repeat(12) + " " + "a".repeat(11)))
        assertFalse(Logic.isRoomTokenShape("a".repeat(65)))
        // R4: cap body terdeklarasi/terbukti.
        assertTrue(Logic.isBodyTooLarge(4000001, 0, 4000000))
        assertTrue(Logic.isBodyTooLarge(-1, 4000001, 4000000))
        assertFalse(Logic.isBodyTooLarge(4000000, 4000000, 4000000))
        // R3: negatif dilipat, double-encode path ditolak.
        assertEquals(1, Logic.clampPage(-3))
        assertEquals(50, Logic.clampPage(999))
        assertEquals(0, Logic.clampSeEp(-1))
        assertFalse(
            Logic.isAllowedServerMediaUrl("/api/stream/%252e%252e/x")
        )
        assertTrue(Logic.isAllowedServerMediaUrl("/api/stream/abc123"))
    }

    @Test fun gateRoom401DanSambungUlang() {
        assertTrue(Logic.isRoomGateError(401))
        assertFalse(Logic.isRoomGateError(200))
        assertFalse(Logic.isRoomGateError(502))
        // Sudah di room + koneksi putus: sambung ulang, jangan
        // minta pengguna gabung lagi.
        assertTrue(Logic.shouldAutoRejoin(manualLeave = false, inRoom = true))
        assertFalse(Logic.shouldAutoRejoin(manualLeave = true, inRoom = true))
        assertFalse(Logic.shouldAutoRejoin(manualLeave = false, inRoom = false))
        assertEquals(1000L, Logic.rejoinDelayMs(0))
        assertEquals(8000L, Logic.rejoinDelayMs(3))
        assertEquals(15000L, Logic.rejoinDelayMs(9))
    }

    @Test fun asyncDibuangSesudahKeluarAplikasi() {
        // Crash STB 2026-12-30: keluar aplikasi lalu dialog
        // "telah berhenti" — hasil async/callback sesudah
        // onDestroy tidak boleh menyentuh UI lagi.
        assertTrue(Logic.shouldRunAsync(destroyed = false))
        assertFalse(Logic.shouldRunAsync(destroyed = true))
    }

    @Test fun sesiRoomDipulihkanSesudahPindahAplikasi() {
        // Bug 0.1.2: pindah aplikasi lalu kembali, aplikasi
        // melempar ke layar gabung room padahal belum keluar.
        assertTrue(Logic.shouldRestoreSession(true, "tasirin", "AMW9VL"))
        // Keluar manual menghapus penanda: tidak dipulihkan.
        assertFalse(Logic.shouldRestoreSession(false, "tasirin", "AMW9VL"))
        assertFalse(Logic.shouldRestoreSession(true, "", "AMW9VL"))
        assertFalse(Logic.shouldRestoreSession(true, "tasirin", "ABC"))
    }

    @Test fun orientasiPlayerLandscapeKatalogPortrait() {
        assertEquals("sensorLandscape", Logic.orientationMode("player", isTv = false))
        assertEquals("portrait", Logic.orientationMode("catalog", isTv = false))
        assertEquals("portrait", Logic.orientationMode("detail", isTv = false))
        assertEquals("portrait", Logic.orientationMode("join", isTv = false))
        assertEquals("landscape", Logic.orientationMode("catalog", isTv = true))
        assertEquals("landscape", Logic.orientationMode("player", isTv = true))
        assertEquals("Layar penuh", Logic.fullscreenLabel(false))
        assertEquals("Keluar penuh", Logic.fullscreenLabel(true))
    }

    @Test fun autoMuatHalamanBerikutDanBerhentiSaatHabis() {
        // Dekat bawah + tidak memuat + belum habis: muat lagi.
        assertTrue(Logic.shouldLoadMore(14, 16, loading = false, ended = false))
        assertFalse(Logic.shouldLoadMore(5, 16, loading = false, ended = false))
        assertFalse(Logic.shouldLoadMore(15, 16, loading = true, ended = false))
        assertFalse(Logic.shouldLoadMore(15, 16, loading = false, ended = true))
        assertFalse(Logic.shouldLoadMore(0, 0, loading = false, ended = false))
        // Halaman duplikat semua = habis, katalog tampil utuh.
        fun item(t: String) = CatalogItem("1", t, "movie", "", "2024", "", "", t, Logic.FILM_PROVIDER)
        val before = listOf(item("A"), item("B"))
        val dup = Logic.appendCatalog(before, listOf(listOf(item("A"), item("B"))))
        assertEquals(2, dup.size)
        assertTrue(Logic.pageEnded(before.size, dup.size))
        val more = Logic.appendCatalog(before, listOf(listOf(item("B"), item("C"))))
        assertEquals(listOf("A", "B", "C"), more.map { it.title })
        assertFalse(Logic.pageEnded(before.size, more.size))
    }

    @Test fun riwayatTerbaruDiAtasTanpaDuplikat() {
        fun item(t: String) = CatalogItem(t, t, "movie", "p$t", "2024", "", "", "d$t", Logic.FILM_PROVIDER)
        var h = Logic.pushHistory(emptyList(), item("A"))
        h = Logic.pushHistory(h, item("B"))
        h = Logic.pushHistory(h, item("A"))
        assertEquals(listOf("A", "B"), h.map { it.title })
        val round = Logic.decodeHistory(Logic.encodeHistory(h))
        assertEquals(listOf("A", "B"), round.map { it.title })
        assertEquals("dA", round[0].detailPath)
        assertTrue(Logic.decodeHistory("").isEmpty())
        assertTrue(Logic.decodeHistory("rusak").isEmpty())
    }

    @Test fun riwayatLangsungPutarEpisodeTerakhir() {
        // Saran pemilik 2026-12-30: klik Riwayat langsung putar
        // lanjut episode terakhir, bukan detail pilih manual.
        val episodes = listOf(
            Episode(1, 1, "E1"),
            Episode(1, 2, "E2"),
            Episode(2, 5, "E5")
        )
        assertEquals(
            Episode(2, 5, "E5"),
            Logic.historyEpisode(episodes, Episode(2, 5, ""))
        )
        // Episode riwayat sudah tidak ada / film tanpa episode:
        // episode pertama / Film, tidak kosong/crash.
        assertEquals(
            Episode(1, 1, "E1"),
            Logic.historyEpisode(episodes, Episode(9, 9, ""))
        )
        assertEquals(
            Episode(1, 1, "E1"),
            Logic.historyEpisode(episodes, null)
        )
        assertEquals(
            Episode(0, 0, "Film"),
            Logic.historyEpisode(emptyList(), Episode(2, 5, ""))
        )
        fun src(url: String, label: String) = PlaySource(url, label, 720, "", "mpd", "browser")
        val dub = src("https://x/dub.mpd", "Indonesian Dub")
        val sub = src("https://x/sub.mpd", "Sub Indonesia")
        val original = src("https://x/ori.mpd", "Original Audio")
        // Sudah Dub Indonesia dari provider sendiri: langsung
        // putar, tidak menunggu provider lain.
        assertFalse(Logic.shouldCollectOtherProviders(listOf(dub, sub), adultProvider = false))
        // Baru Sub/Original/kosong: kumpulkan provider lain,
        // Dub Indonesia di sana harus menang urutan otomatis.
        assertTrue(
            Logic.shouldCollectOtherProviders(listOf(sub, original), adultProvider = false)
        )
        assertTrue(Logic.shouldCollectOtherProviders(listOf(original), adultProvider = false))
        assertTrue(Logic.shouldCollectOtherProviders(emptyList(), adultProvider = false))
        // Provider dewasa: sumber sendiri cukup (dub tidak ada),
        // kosong baru cari provider lain.
        assertFalse(Logic.shouldCollectOtherProviders(listOf(original), adultProvider = true))
        assertTrue(Logic.shouldCollectOtherProviders(emptyList(), adultProvider = true))
    }

    @Test fun sumberOtomatisBerikutDibatasiEmpat() {
        // Gagal otomatis sumber berikut, dibatasi 4 URL berbeda;
        // habis jatah = pilihan manual cadangan.
        fun src(url: String, label: String) = PlaySource(url, label, 720, "", "mpd", "browser")
        val dub = src("https://x/dub.mpd", "Indonesian Dub")
        val sub = src("https://x/sub.mpd", "Sub Indonesia")
        val banyak = (1..6).map { src("https://x/$it.mpd", "Original") }
        assertEquals(4, Logic.autoSourceAttemptLimit(banyak))
        assertEquals(
            2,
            Logic.autoSourceAttemptLimit(listOf(dub, dub.copy(quality = 480), sub))
        )
        assertEquals(0, Logic.autoSourceAttemptLimit(emptyList()))
        assertTrue(Logic.shouldTryNextAutoSource(1, banyak, 1))
        assertTrue(Logic.shouldTryNextAutoSource(3, banyak, 3))
        assertFalse(Logic.shouldTryNextAutoSource(4, banyak, 4))
        assertFalse(Logic.shouldTryNextAutoSource(1, banyak, -1))
        assertFalse(Logic.shouldTryNextAutoSource(1, emptyList(), 0))
    }

    @Test fun teksChipTerpilihGelapDiAtasPutih() {
        // Bug 0.1.1: chip "Semua" aktif putih, teks ikut putih.
        assertEquals(Logic.CHIP_TEXT_SELECTED, Logic.chipTextColor(true, false))
        assertEquals(Logic.CHIP_TEXT_NORMAL, Logic.chipTextColor(false, false))
        // Fokus D-pad latar merah: teks tetap terang walau terpilih.
        assertEquals(Logic.CHIP_TEXT_NORMAL, Logic.chipTextColor(true, true))
        assertEquals(Logic.CHIP_TEXT_NORMAL, Logic.chipTextColor(false, true))
    }

    @Test fun urutanSumberDubSubOriginalLaluLain() {
        assertEquals(0, Logic.dubRank("Indonesian Dub"))
        assertEquals(1, Logic.dubRank("Sub Indonesia"))
        assertEquals(2, Logic.dubRank("Original Audio"))
        assertEquals(2, Logic.dubRank("Original"))
        assertEquals(2, Logic.dubRank(""))
        assertEquals(3, Logic.dubRank("English Dub"))
        assertEquals(3, Logic.dubRank("Hindi Sub"))
    }

    @Test fun autoplayPilihTeratasSemuaKombinasi() {
        fun src(label: String) =
            PlaySource("https://x/$label.mpd", label, 720, "", "mpd", "browser")
        val dubIndo = src("Indonesian Dub")
        val subIndo = src("Sub Indonesia")
        val original = src("Original Audio")
        val english = src("English Dub")
        // Ada Dub Indonesia: paling atas.
        val adaDub = listOf(english, original, subIndo, dubIndo)
        assertEquals(dubIndo, Logic.sortSources(adaDub).first())
        // Hanya Sub Indonesia (tanpa dub): di atas Original.
        val hanyaSub = listOf(english, original, subIndo)
        assertEquals(subIndo, Logic.sortSources(hanyaSub).first())
        // Tidak ada dub/sub Indonesia: Original di atas bahasa lain.
        val tanpaIndo = listOf(english, original)
        assertEquals(original, Logic.sortSources(tanpaIndo).first())
        // Tidak ada Original juga: bahasa lain tetap terpilih.
        assertEquals(english, Logic.sortSources(listOf(english)).first())
    }

    @Test fun peringatanPutusHanyaSesudahAmbang() {
        // Reconnect singkat: diam, pulih juga diam.
        assertFalse(Logic.shouldWarnDisconnect(0, 1))
        assertFalse(Logic.shouldWarnDisconnect(11_999, 2))
        assertFalse(Logic.shouldToastReconnected(warned = false))
        // Putus lama atau gagal beruntun: peringatkan sekali.
        assertTrue(Logic.shouldWarnDisconnect(12_000, 1))
        assertTrue(Logic.shouldWarnDisconnect(3_000, 3))
        assertFalse(
            Logic.shouldWarnDisconnect(60_000, 9, alreadyWarned = true),
        )
        assertTrue(Logic.shouldToastReconnected(warned = true))
    }

    @Test fun perangkatTanpaHevcPilihH264Dulu() {
        val hevc = PlaySource(
            "https://x/a.mpd", "Dub Indonesia", 1080, "hevc", "mpd", "browser",
        )
        val h264 = PlaySource(
            "https://x/b.mpd", "Dub Indonesia", 720, "h264", "mpd", "browser",
        )
        val mp4 = PlaySource(
            "https://x/c.mp4", "Dub Indonesia", 1080, "", "mp4", "browser",
        )
        // Perangkat mampu HEVC: urutan terbukti tidak berubah.
        assertEquals(hevc, Logic.sortSources(listOf(h264, hevc)).first())
        // Tanpa decoder HEVC perangkat keras: H.264 teratas walau
        // resolusi lebih rendah, mp4 tidak disembunyikan HEVC.
        val hasil = Logic.sortSources(
            listOf(hevc, mp4, h264), hevcSupported = false,
        )
        assertEquals(listOf(h264, mp4, hevc), hasil)
        assertTrue(Logic.isHevcCodec("HEVC"))
        assertTrue(Logic.isHevcCodec("hvc1.1.6"))
        assertTrue(Logic.isH264Codec("avc1"))
        assertFalse(Logic.isHevcCodec("h264"))
    }

    @Test fun fallbackDecoderLompatKeNonHevcDubSama() {
        fun src(url: String, label: String, q: Int, codec: String, ext: String) =
            PlaySource(url, label, q, codec, ext, "browser")
        val sources = listOf(
            src("https://x/a.mpd", "Dub Indonesia", 1080, "hevc", "mpd"),
            src("https://x/b.mpd", "Dub Indonesia", 720, "hevc", "mpd"),
            src("https://x/c.mpd", "English Dub", 1080, "h264", "mpd"),
            src("https://x/d.mp4", "Dub Indonesia", 720, "", "mp4"),
            src("https://x/e.mpd", "Dub Indonesia", 480, "h264", "mpd"),
        )
        // Error biasa: sumber berikut seperti dulu.
        assertEquals(1, Logic.nextFallbackIndex(sources, 0))
        // Error decoder: non-HEVC dub sama, H.264 DASH didahulukan
        // atas mp4 codec tak dikenal dan dub bahasa lain.
        assertEquals(
            4,
            Logic.nextFallbackIndex(sources, 0, decoderError = true),
        )
        assertTrue(Logic.isDecoderErrorCode(4001))
        assertTrue(Logic.isDecoderErrorCode(4002))
        assertFalse(Logic.isDecoderErrorCode(2001))
        assertFalse(Logic.isDecoderErrorCode(3001))
    }

    @Test fun labelHanyaDubDanResolusi() {
        val s = PlaySource("https://x/y.mpd", "Indonesian Dub", 720, "hevc", "mpd", "browser")
        assertEquals("Dub Indonesia · 720p", Logic.sourceLabel(s))
    }

    @Test fun urutSumberDubLaluDashLaluResolusi() {
        val mp4 = PlaySource("https://x/a.mp4", "Indonesian Dub", 1080, "", "mp4", "browser")
        val dash720 = PlaySource("https://x/b.mpd", "Indonesian Dub", 720, "", "mpd", "browser")
        val dash480 = PlaySource("https://x/c.mpd", "Indonesian Dub", 480, "", "mpd", "browser")
        val original = PlaySource("https://x/d.mpd", "Original Audio", 1080, "", "mpd", "browser")
        assertEquals(
            listOf(dash720, dash480, mp4, original),
            Logic.sortSources(listOf(original, mp4, dash480, dash720)),
        )
    }

    @Test fun mp4PerangkatDisembunyikanBilaAdaDashSama() {
        // Tukang Ojek Pengkolan S1E1 (pemilik 2026-12-30):
        // website 7 sumber, aplikasi 2 mp4 yang ditolak 428.
        val mp4 = PlaySource("https://x/a.mp4", "Original", 480, "", "mp4", "browser")
        val dash = PlaySource("https://x/b.mpd", "Original", 480, "hevc", "mpd", "browser")
        val sendiri = PlaySource("https://x/c.mp4", "Original", 360, "", "mp4", "browser")
        val hasil = Logic.sortSources(listOf(mp4, dash, sendiri))
        assertEquals(listOf(dash, sendiri), hasil)
    }

    @Test fun sumberParsialTampilBertahapUrutanAkhirTetap() {
        // Pemilik 2026-12-30 15:52: spinner "Mencari sumber"
        // lama lalu semua muncul sekaligus; sumber harus tampil
        // satu-satu begitu tiap jalur selesai, urutan akhir
        // tetap Dub Indonesia -> Sub Indonesia -> Original ->
        // bahasa lain walau yang cepat selesai Original duluan.
        fun src(url: String, label: String, q: Int = 720, ext: String = "mpd") =
            PlaySource(url, label, q, "", ext, "browser")
        val original = src("https://x/orig.mpd", "Original Audio")
        val english = src("https://x/en.mpd", "English Dub")
        val sub = src("https://x/sub.mpd", "Sub Indonesia")
        val dub = src("https://x/dub.mpd", "Indonesian Dub")
        // Jalur cepat: Original + Inggris tampil dulu, tidak
        // menunggu Dub Indonesia yang lambat.
        var tampil = Logic.mergePartialSources(emptyList(), listOf(original, english))
        assertEquals(listOf(original, english), tampil)
        // Sub Indonesia menyusul langsung naik di atas Original.
        tampil = Logic.mergePartialSources(tampil, listOf(sub))
        assertEquals(listOf(sub, original, english), tampil)
        // Dub Indonesia terakhir tiba tetap paling atas.
        tampil = Logic.mergePartialSources(tampil, listOf(dub))
        assertEquals(listOf(dub, sub, original, english), tampil)
        // Delta dobel (jalur server + perangkat sama) tidak
        // menggandakan tombol.
        tampil = Logic.mergePartialSources(tampil, listOf(dub, sub))
        assertEquals(listOf(dub, sub, original, english), tampil)
        // mp4 parsial yang kemudian punya varian DASH dub+
        // resolusi sama disembunyikan seperti urutan akhir.
        val mp4 = src("https://x/a.mp4", "Original Audio", 480, "mp4")
        val dash = src("https://x/b.mpd", "Original Audio", 480)
        var parsial = Logic.mergePartialSources(emptyList(), listOf(mp4))
        assertEquals(listOf(mp4), parsial)
        parsial = Logic.mergePartialSources(parsial, listOf(dash))
        assertEquals(listOf(dash), parsial)
        // Dub yang di-resolve perangkat diurutkan Dub/Sub
        // Indonesia dulu supaya parsial cepatnya yang utama.
        val dubs = Logic.selectDubs(
            listOf(
                Dub("en", "English Dub", ""),
                Dub("orig", "Original Audio", ""),
                Dub("sub", "Sub Indonesia", ""),
                Dub("dub", "Indonesian Dub", "")
            )
        )
        assertEquals(listOf("dub", "sub", "orig", "en"), dubs.map { it.id })
    }

    @Test fun detailKosongDilengkapiPerangkatDubIndonesia() {
        // Attack on Titan 2026-12-31: detail server episode
        // kosong, sumber se0/ep0 kosong, Dub Indonesia hilang.
        assertTrue(
            Logic.needsDeviceDetail("movie", emptyList(), emptyList())
        )
        assertTrue(
            Logic.needsDeviceDetail(
                "series",
                emptyList(),
                listOf(Dub("orig", "Original Audio", "")),
            )
        )
        assertTrue(
            Logic.needsDeviceDetail(
                "movie",
                emptyList(),
                listOf(Dub("orig", "Original Audio", "")),
            )
        )
        // Film sehat Dub Indonesia ada: tidak panggil perangkat.
        assertFalse(
            Logic.needsDeviceDetail(
                "movie",
                emptyList(),
                listOf(Dub("dub", "Indonesian Dub", "")),
            )
        )
        // Series sehat episode+dub ada: tidak panggil perangkat.
        assertFalse(
            Logic.needsDeviceDetail(
                "series",
                listOf(Episode(1, 1, "S1 E1")),
                listOf(Dub("orig", "Original Audio", "")),
            )
        )
        val merged = Logic.mergeDubs(
            listOf(Dub("orig", "Original Audio", "")),
            listOf(
                Dub("dub", "Indonesian Dub", ""),
                Dub("orig", "Original Audio", ""),
            ),
        )
        assertEquals(listOf("orig", "dub"), merged.map { it.id })
        assertEquals(
            "dub",
            Logic.selectDubs(merged).first().id,
        )
    }

    @Test fun fokusParsialTidakBergeserSaatSumberBaruMasuk() {
        fun src(url: String, label: String, q: Int = 720, ext: String = "mpd") =
            PlaySource(url, label, q, "", ext, "browser")
        val original = src("https://x/orig.mpd", "Original Audio")
        val english = src("https://x/en.mpd", "English Dub")
        val dub = src("https://x/dub.mpd", "Indonesian Dub")
        val sebelum = listOf(original, english)
        // Fokus di Original: Dub baru masuk di atas, fokus tetap
        // di Original (indeks ikut sumbernya, bukan posisi lama).
        val sesudah = Logic.mergePartialSources(sebelum, listOf(dub))
        assertEquals(
            1,
            Logic.partialFocusIndex(sebelum, Logic.sourceKey(original), sesudah)
        )
        // Fokus di sumber yang disembunyikan varian DASH-nya:
        // fokus pindah ke varian pengganti dub+resolusi sama.
        val mp4 = src("https://x/a.mp4", "Original Audio", 480, "mp4")
        val dash = src("https://x/b.mpd", "Original Audio", 480)
        val tampilMp4 = listOf(mp4, english)
        val tampilDash = Logic.mergePartialSources(tampilMp4, listOf(dash))
        assertEquals(
            tampilDash.indexOf(dash),
            Logic.partialFocusIndex(tampilMp4, Logic.sourceKey(mp4), tampilDash)
        )
        // Tanpa fokus sebelumnya / daftar kosong: tidak merebut.
        assertEquals(-1, Logic.partialFocusIndex(sebelum, null, sesudah))
        assertEquals(
            -1,
            Logic.partialFocusIndex(sebelum, Logic.sourceKey(original), emptyList())
        )
    }

    @Test fun playerHanyaStreamProksiOpaque() {
        assertTrue(Logic.isProxyStreamPath("/api/stream/abc-123_X"))
        assertFalse(Logic.isProxyStreamPath("https://cdn.example/a.mp4"))
        assertFalse(Logic.isProxyStreamPath(""))
        assertTrue(Logic.episodeMatches("S01E01", 1, 1))
        assertFalse(Logic.episodeMatches("S01E02", 1, 1))
        assertTrue(Logic.episodeMatches("101", 1, 1))
        assertTrue(Logic.episodeMatches(null, 1, 1))
    }

    @Test fun mp4LangsungHanyaTanpaVarianTerbukti() {
        // E17 pemilik: hanya mp4 perangkat, proksi ditolak 428.
        // Langsung dari perangkat yang resolve; sync tetap proksi.
        val mp4 = PlaySource(
            "https://bcdn4.cdn-example-1.com/a.mp4?sign=x",
            "Original Audio",
            480,
            "h264",
            "mp4",
            "browser"
        )
        val mp4360 = mp4.copy(
            url = "https://bcdn4.cdn-example-1.com/b.mp4",
            quality = 360
        )
        assertEquals(mp4.url, Logic.directMp4Url(mp4, listOf(mp4, mp4360)))
        val dash = PlaySource(
            "https://sbcdn7.cdn-example-1.com/a.mpd",
            "Original Audio",
            720,
            "hevc",
            "mpd",
            "browser"
        )
        assertEquals("", Logic.directMp4Url(mp4, listOf(mp4, dash)))
        assertEquals(
            "",
            Logic.directMp4Url(
                mp4.copy(signCookie = "CloudFront-Policy=x"),
                listOf(mp4)
            )
        )
        assertEquals(
            "",
            Logic.directMp4Url(mp4.copy(origin = "server"), listOf(mp4))
        )
        assertEquals(
            "",
            Logic.directMp4Url(mp4.copy(provider = "xvideos"), listOf(mp4))
        )
        assertEquals(
            "",
            Logic.directMp4Url(
                mp4.copy(url = "http://bcdn4.cdn-example-1.com/a.mp4"),
                listOf(mp4)
            )
        )
        assertEquals(
            "",
            Logic.directMp4Url(
                mp4.copy(url = "https://127.0.0.1/a.mp4"),
                listOf(mp4)
            )
        )
        // Kandidat penonton: resolve sendiri, tetap mp4 saja.
        assertEquals(mp4.url, Logic.directMp4Candidate(mp4))
        assertEquals("", Logic.directMp4Candidate(dash))
    }

    @Test fun gabunganJudulSamaSatuKartu() {
        fun item(title: String, provider: String) = CatalogItem(
            "1", title, "movie", "", "2024", "", "", "slug", provider,
        )
        val merged = Logic.mergeCatalog(
            listOf(
                listOf(item("Squid Game", Logic.FILM_PROVIDER)),
                listOf(item("Squid Game", Logic.FILM_PROVIDER), item("Lain", Logic.FILM_PROVIDER))
            )
        )
        assertEquals(listOf("Squid Game", "Lain"), merged.map { it.title })
    }

    @Test fun pencarianAttackOnTitanSeriesUtamaTeratas() {
        // Screenshot pemilik 2026-12-31 08:36: cari "attack on
        // titan" 21 hasil, film 2015 rating 5.0 dan film 2023
        // rating 2.6 serta final 2024/2023 di baris atas,
        // series utama tidak terlihat teratas. Bukti susulan:
        // varian "Attack on Titan [Indonesian]" tampil
        // tersendiri di aplikasi lain; keputusan pemilik
        // 08:43 tetap menyatu satu kartu bertanda Dub
        // Indonesia dan diangkat teratas. Urutan di bawah
        // meniru urutan mentah upstream itu.
        fun item(title: String, type: String, year: String, rating: String) = CatalogItem(
            title + year,
            title,
            type,
            "",
            year,
            "",
            rating,
            "d$title$year",
            Logic.FILM_PROVIDER
        )
        val upstream = listOf(
            item("Attack on Titan", "movie", "2015", "5.0"),
            item("Attack on Titan", "movie", "2023", "2.6"),
            item("Attack on Titan: The Last Attack", "movie", "2024", "8.0"),
            item("Attack on Titan: The Final Season", "series", "2023", "8.8"),
            item("Attack on Titan: Junior High", "series", "2015", "7.0"),
            item(
                "Attack on Titan: Crimson Bow and Arrow",
                "movie",
                "2014",
                "7.5"
            ),
            item("Attack on Titan S1-S4", "series", "2013", "9.0"),
            item("Attack on Titan [Indonesian]", "series", "2013", "9.0"),
            item("Attack on Titan", "series", "2013", "9.0"),
            item("Shingeki: Attack on Titan", "series", "2013", "8.0"),
            item("Titan Attack", "movie", "2020", "6.0"),
            item("Demon Slayer", "series", "2019", "9.5")
        )
        // Gabungan dulu (dedupe), baru ranking, sama alur
        // pencarian aplikasi: varian [Indonesian], judul
        // polos, dan subject rentang season S1-S4 adalah
        // satu kartu; wakilnya subject rentang season
        // terlengkap bertanda Dub Indonesia, bukan varian
        // [Indonesian] dan bukan kartu terpisah.
        val merged = Logic.mergeCatalog(listOf(upstream))
        assertEquals(upstream.size - 2, merged.size)
        assertEquals(
            1,
            merged.count {
                it.type == "series" &&
                    Logic.variantTitleKey(it.title) == "attack on titan"
            }
        )
        val ranked = Logic.rankSearchResults(merged, "attack on titan")
        assertEquals("Attack on Titan S1-S4", ranked.first().title)
        assertTrue(Logic.hasIndonesianDub(ranked.first()))
        assertEquals(
            listOf(
                // Satu kartu series utama wakil rentang season.
                "Attack on Titan S1-S4|series|2013",
                // Film berjudul sama sesudah series; rating
                // hanya tie-break di tingkat+tipe sama.
                "Attack on Titan|movie|2015",
                "Attack on Titan|movie|2023",
                // Awalan: spin-off/final series sebelum film.
                "Attack on Titan: The Final Season|series|2023",
                "Attack on Titan: Junior High|series|2015",
                "Attack on Titan: The Last Attack|movie|2024",
                "Attack on Titan: Crimson Bow and Arrow|movie|2014",
                // Mengandung, sebagian kata, tidak cocok.
                "Shingeki: Attack on Titan|series|2013",
                "Titan Attack|movie|2020",
                "Demon Slayer|series|2019"
            ),
            ranked.map { "${Logic.cardTitle(it)}|${it.type}|${it.year}" }
        )
    }

    @Test fun wakilS16MengalahkanVarian66DariPerangkat() {
        // Screenshot pemilik 2026-12-31 11:00 sesudah
        // v0.1.36: kartu Dub Indonesia 6.6 tetap teratas,
        // subject S1-S6 9.1 tidak masuk gabungan. Bila hasil
        // perangkat memuatnya, wakil kartu wajib subject itu
        // walau datang terakhir, dan diagnostik log server
        // menandai rentang season-nya.
        fun item(title: String, type: String, year: String, rating: String) = CatalogItem(
            title + year, title, type, "", year, "", rating,
            "d$title$year", Logic.FILM_PROVIDER
        )
        val server = listOf(
            item("Attack on Titan [Indonesian]", "series", "2013", "6.6"),
            item("Attack on Titan", "movie", "2015", "5.0")
        )
        val device = listOf(
            item("Attack on Titan S1-S6", "series", "2013", "9.1")
        )
        assertEquals(
            "app-device,range-1,dub-0,series-1",
            Logic.deviceSearchDiag(device)
        )
        val merged = Logic.mergeCatalog(listOf(server, device))
        val ranked = Logic.rankSearchResults(merged, "attack on titan")
        assertEquals("Attack on Titan S1-S6", ranked.first().title)
        assertEquals("9.1", ranked.first().rating)
        assertTrue(Logic.hasIndonesianDub(ranked.first()))
    }

    @Test fun varianIndonesianMenyatuSatuKartu() {
        fun item(title: String, type: String, year: String, rating: String) = CatalogItem(
            title + year,
            title,
            type,
            "",
            year,
            "",
            rating,
            "d$title$year",
            Logic.FILM_PROVIDER
        )
        val merged = Logic.mergeCatalog(
            listOf(
                listOf(
                    item("Attack on Titan", "movie", "2015", "5.0"),
                    item("Attack on Titan [Indonesian]", "series", "2013", "9.0"),
                    item("Attack on Titan", "series", "2013", "9.0")
                )
            )
        )
        val ranked = Logic.rankSearchResults(merged, "attack on titan")
        // Kartu teratas bertanda Dub Indonesia jelas, judul
        // tampil menyatu tanpa tag [Indonesian].
        assertTrue(Logic.hasIndonesianDub(ranked.first()))
        assertEquals("Dub Indonesia", Logic.cardDubLabel(ranked.first()))
        assertEquals("Attack on Titan", Logic.cardTitle(ranked.first()))
        assertEquals("", Logic.cardDubLabel(ranked[1]))
        // Katalog: kartu bertanda Dub Indonesia diangkat ke
        // depan, urutan lain stabil.
        val catalog = Logic.orderCatalog(merged, adultMode = false)
        assertTrue(Logic.hasIndonesianDub(catalog.first()))
        // Detail mengumpulkan varian: judul sama dikenali
        // walau satu sisi bertag [Indonesian].
        assertTrue(
            Logic.sameTitle(
                "Attack on Titan",
                "2013",
                "Attack on Titan [Indonesian]",
                "2013",
                "series",
                "series"
            )
        )
        assertTrue(
            Logic.canCrossMatch(
                item("Attack on Titan", "series", "2013", "9.0"),
                item("Attack on Titan [Indonesian]", "series", "2013", "9.0")
            )
        )
        // Bukan varian: tag bahasa lain dan kata Indonesia
        // sebagai judul biasa.
        assertFalse(Logic.isIndonesianVariant("Attack on Titan [Hindi]"))
        assertFalse(Logic.isIndonesianVariant("The Indonesian"))
    }

    @Test fun tingkatRelevansiPencarian() {
        // Tingkat relevansi: persis > persis+season > awalan
        // > mengandung > sebagian kata. Tag [Indonesian]
        // tidak menurunkan tingkat judul persis.
        assertEquals(0, Logic.searchRelevance("Attack on Titan", "attack on titan"))
        assertEquals(
            0,
            Logic.searchRelevance(
                "Attack on Titan [Indonesian]",
                "attack on titan"
            )
        )
        assertEquals(
            0,
            Logic.searchRelevance(
                "Attack on Titan [Indonesian]",
                "attack on titan indonesian"
            )
        )
        assertEquals(
            1,
            Logic.searchRelevance("Attack on Titan Season 1-4", "attack on titan")
        )
        assertEquals(
            1,
            Logic.searchRelevance("Attack on Titan S4", "attack on titan")
        )
        assertEquals(
            2,
            Logic.searchRelevance(
                "Attack on Titan: Junior High",
                "attack on titan"
            )
        )
        assertEquals(
            3,
            Logic.searchRelevance("Shingeki: Attack on Titan", "attack on titan")
        )
        assertTrue(
            Logic.searchRelevance("Titan Attack", "attack on titan") > 3
        )
        // Tanpa kata cari urutan tidak disentuh ranking.
        val items = listOf(
            CatalogItem(
                "1",
                "Demon Slayer",
                "series",
                "",
                "2019",
                "",
                "9.5",
                "d1",
                Logic.FILM_PROVIDER
            )
        )
        assertEquals(items, Logic.rankSearchResults(items, ""))
    }

    @Test fun waralabaUrutanCeritaDanKartuMenyatu() {
        // Chip waralaba ada, mode dewasa tidak memakainya.
        assertTrue(Logic.FRANCHISE_CHIPS.any { it.second == "Marvel" })
        assertTrue(Logic.FRANCHISE_CHIPS.any { it.second == "DC" })
        assertEquals(
            "franchise:marvel",
            Logic.sectionForMode("franchise:marvel", adultMode = false)
        )
        assertEquals(
            "adult:9",
            Logic.sectionForMode("franchise:marvel", adultMode = true)
        )
        // Marvel urutan cerita, bukan rilis: First Avenger
        // dan Captain Marvel sebelum Iron Man, Infinity War
        // sebelum Endgame, Tokyo Drift sesudah Fast 6.
        val marvel = Logic.franchiseTitles("franchise:marvel").map { it.first }
        assertTrue(
            marvel.indexOf("Captain America: The First Avenger") <
                marvel.indexOf("Iron Man")
        )
        assertTrue(marvel.indexOf("Captain Marvel") < marvel.indexOf("Iron Man"))
        assertTrue(
            marvel.indexOf("Avengers: Infinity War") <
                marvel.indexOf("Avengers: Endgame")
        )
        val dc = Logic.franchiseTitles("franchise:dc").map { it.first }
        assertTrue(dc.indexOf("Wonder Woman") < dc.indexOf("Man of Steel"))
        assertTrue(dc.indexOf("Man of Steel") < dc.indexOf("Justice League"))
        val fast = Logic.franchiseTitles("franchise:fast-furious").map { it.first }
        assertTrue(
            fast.indexOf("Fast & Furious 6") <
                fast.indexOf("The Fast and the Furious: Tokyo Drift")
        )
        assertTrue(
            fast.indexOf("The Fast and the Furious: Tokyo Drift") <
                fast.indexOf("Furious 7")
        )
        // Kartu dari hasil cari acak: varian [Indonesian]
        // menyatu satu kartu bertanda Dub Indonesia, judul
        // sama tahun beda dan spin-off tidak nyasar.
        fun item(title: String, type: String, year: String) = CatalogItem(
            title + year,
            title,
            type,
            "",
            year,
            "",
            "8.0",
            "d$title$year",
            Logic.FILM_PROVIDER
        )
        val card = Logic.franchiseCard(
            listOf(
                item("Iron Man 2", "movie", "2010"),
                item("Iron Man", "movie", "2020"),
                item("Iron Man [Indonesian]", "movie", "2008"),
                item("Iron Man", "movie", "2008")
            ),
            "Iron Man",
            "2008"
        )
        assertEquals("Iron Man", card?.let { Logic.cardTitle(it) })
        assertEquals("Dub Indonesia", card?.let { Logic.cardDubLabel(it) })
        // Judul tak ditemukan: null, bukan kartu mati.
        assertEquals(
            null,
            Logic.franchiseCard(
                listOf(item("Thor", "movie", "2011")),
                "Iron Man",
                "2008"
            )
        )
        assertEquals(
            "3 judul · urutan cerita",
            Logic.catalogStatusLabel(3, false, "franchise:marvel")
        )
    }

    @Test fun alamatServerTunggalAsalKoyeb() {
        assertEquals(
            "https://minor-dennie-tasirin1-8ccfdbfe.cloud.mistral.run",
            Logic.SERVER_BASE,
        )
        assertEquals(
            "wss://minor-dennie-tasirin1-8ccfdbfe.cloud.mistral.run/ws",
            Logic.wsUrl(),
        )
        assertEquals(
            Logic.SERVER_BASE + "/api/stream/abc",
            Logic.absoluteUrl("/api/stream/abc"),
        )
        // URL absolut pihak lain tidak disentuh.
        assertEquals(
            "https://cdn.contoh.com/x.mpd",
            Logic.absoluteUrl("https://cdn.contoh.com/x.mpd"),
        )
    }

    @Test fun kegagalanJaringanDanGatewayDikenali() {
        assertTrue(Logic.isNetworkFailure(SocketTimeoutException("timeout")))
        assertTrue(Logic.isNetworkFailure(ConnectException("refused")))
        assertTrue(Logic.isNetworkFailure(UnknownHostException("host")))
        assertFalse(Logic.isNetworkFailure(IllegalStateException("token tidak valid")))
        assertTrue(Logic.isGatewayError(502))
        assertTrue(Logic.isGatewayError(503))
        assertTrue(Logic.isGatewayError(504))
        assertFalse(Logic.isGatewayError(401))
        assertFalse(Logic.isGatewayError(404))
    }

    @Test fun pesanErrorRamahTanpaDetailTeknis() {
        val mentah = ConnectException(
            "failed to connect to server.contoh/16.78.17.99 " +
                "(port 443) from /10.147.148.165 (port 50178) after 15000ms",
        )
        val ramah = Logic.friendlyError(mentah)
        assertEquals(
            "Tidak bisa terhubung ke server. Cek koneksi internet lalu coba lagi.",
            ramah,
        )
        assertFalse(ramah.contains("16.78"))
        assertFalse(ramah.contains("port"))
        // Pesan server yang aman tetap ditampilkan apa adanya.
        assertEquals(
            "Kode room tidak valid",
            Logic.friendlyError(IllegalStateException("Kode room tidak valid")),
        )
        // Pesan mentah lain disamarkan jadi pesan umum.
        assertEquals(
            "Terjadi gangguan. Coba lagi sebentar lagi.",
            Logic.friendlyMessage("java.lang.NullPointerException at Api.kt:42"),
        )
    }

    @Test fun danmakuLaneBebasDanDurasiTerbaca() {
        val lanes = longArrayOf(0, 0, 0, 0, 0, 0)
        assertEquals(0, Logic.danmakuLane(lanes, 1000))
        lanes[0] = 5000; lanes[1] = 5000
        assertEquals(2, Logic.danmakuLane(lanes, 1000))
        // Semua sibuk: lane paling cepat kosong dipilih.
        val busy = longArrayOf(9000, 3000, 8000, 7000, 6000, 5000)
        assertEquals(-1, Logic.danmakuLane(busy, 1000))
        assertEquals(7000L, Logic.danmakuFlyMs(1))
        assertTrue(Logic.danmakuFlyMs(140) > Logic.danmakuFlyMs(14))
        assertEquals(30000L, Logic.danmakuFlyMs(10000))
        // Lane hanya paruh atas, tidak menutupi tengah berlebihan.
        assertEquals(6, Logic.danmakuLaneTopPercent(0))
        assertEquals(76, Logic.danmakuLaneTopPercent(5))
        assertTrue(Logic.danmakuShouldFly(true, true, false, 0))
        assertFalse(Logic.danmakuShouldFly(false, true, false, 0))
        assertFalse(Logic.danmakuShouldFly(true, false, false, 0))
        assertFalse(Logic.danmakuShouldFly(true, true, true, 0))
        assertFalse(Logic.danmakuShouldFly(true, true, false, 12))
    }

    @Test fun errorLamaBersihBegituSukses() {
        // Bug screenshot 0.1.3: katalog 20 poster tampil tapi
        // banner gagal tertinggal + toast tersambung lagi.
        assertEquals("20 judul", Logic.statusAfterSuccess("20 judul"))
        assertEquals(
            "20 judul",
            Logic.statusAfterRejoin(Logic.NETWORK_ERROR, 20),
        )
        assertEquals("", Logic.statusAfterRejoin(Logic.NETWORK_ERROR, 0))
        assertEquals(
            "Memuat katalog…",
            Logic.statusAfterRejoin("Memuat katalog…", 20),
        )
        // Error baru saat konten tampil tidak menimpa status.
        assertEquals(null, Logic.statusOnError(20, Logic.NETWORK_ERROR))
        assertEquals(Logic.NETWORK_ERROR, Logic.statusOnError(0, Logic.NETWORK_ERROR))
    }

    @Test fun modeDewasaGateDanRiwayatTidakBocor() {
        // Efektif hanya sesudah konfirmasi umur sesi ini.
        assertFalse(Logic.adultEffective(saved = true, sessionConfirmed = false))
        assertTrue(Logic.adultEffective(saved = true, sessionConfirmed = true))
        assertFalse(Logic.adultEffective(saved = false, sessionConfirmed = true))
        // Provider dewasa khusus thumbnail; upstream bukan.
        assertTrue(Logic.isAdultProvider("xvideos"))
        assertTrue(Logic.isAdultProvider("rule34video"))
        assertFalse(Logic.isAdultProvider(Logic.FILM_PROVIDER))
        assertFalse(Logic.isAdultProvider(Logic.FILM_PROVIDER_OLD))
        fun item(t: String, provider: String, adult: Boolean = false) =
            CatalogItem(t, t, "movie", "", "2024", "", "", "d$t", provider, adult)
        val hist = listOf(
            item("Film", Logic.FILM_PROVIDER),
            item("Dewasa", "xvideos"),
            item("Midnight", Logic.FILM_PROVIDER, adult = true),
        )
        // Mode biasa: riwayat dewasa disaring keluar.
        assertEquals(
            listOf("Film"),
            Logic.historyForMode(hist, adultMode = false).map { it.title },
        )
        assertEquals(3, Logic.historyForMode(hist, adultMode = true).size)
        // Flag dewasa ikut tersimpan di riwayat lokal.
        val round = Logic.decodeHistory(Logic.encodeHistory(hist))
        assertTrue(round[1].adult)
        assertTrue(round[2].adult)
        assertFalse(round[0].adult)
        // Kategori dewasa dibersihkan saat mode dimatikan.
        assertEquals("", Logic.sectionAfterAdultOff("adult:9"))
        assertEquals("trending", Logic.sectionAfterAdultOff("trending"))
    }

    @Test fun hentaiEcchiTidakLolosModeBiasa() {
        // Laporan pemilik 2026-12-31: anime hentai upstream
        // upstream masuk mode biasa tanpa flag dewasa.
        // Genre Ecchi/Hentai judul polos terdeteksi.
        assertTrue(Logic.isAdultSubject("Judul Polos", "Animation, Ecchi"))
        assertTrue(Logic.isAdultSubject("Judul Polos", "Hentai"))
        // Judul mengandung kata dewasa terdeteksi.
        assertTrue(
            Logic.isAdultSubject("Anime Hentai Sub Indo", "Animation")
        )
        assertTrue(Logic.isAdultSubject("Judul", "Adult"))
        assertTrue(Logic.isAdultSubject("Judul 18+", "Animation"))
        assertTrue(
            Logic.isAdultSubject("Judul", "Animation", flagged = true)
        )
        // False positive dijaga: Sex Education dan anime
        // normal lolos, kata adult di judul saja lolos,
        // deskripsi menyebut porn bukan konten dewasa.
        assertFalse(Logic.isAdultSubject("Sex Education", "Comedy, Drama"))
        assertFalse(
            Logic.isAdultSubject("Attack on Titan", "Animation, Action")
        )
        assertFalse(Logic.isAdultSubject("Adult Beginners", "Comedy"))
        assertFalse(
            Logic.isAdultSubject(
                "Boogie Nights",
                "Drama",
                description = "Industri porn era 70-an."
            )
        )
    }

    @Test fun chuhaiLipsTidakLolosModeBiasa() {
        // Judul persis laporan pemilik 2026-12-31 21:45 WIB:
        // judul polos, penentunya genre Ecchi (metadata
        // realistis sama fixture server web 0.20.261;
        // metadata upstream persis tidak teramati dari VM).
        val chuhai = "Chuhai Lips: Canned Flavor of Married Women"
        assertTrue(
            Logic.isAdultSubject(
                chuhai,
                "Animation,Comedy,Ecchi,Romance",
                description = "An immoral anthology series mixed " +
                    "with married women and strong canned chuhai!"
            )
        )
        // Varian metadata judul sama tetap tertangkap:
        // deskripsi erotica, rating umur R18 di field
        // terstruktur, flag isPornographic, kategori Ecchi.
        assertTrue(
            Logic.isAdultSubject(
                chuhai,
                "Animation,Comedy,Romance",
                description = "An erotica anthology series."
            )
        )
        assertTrue(
            Logic.isAdultSubject(
                chuhai,
                "Animation,Comedy,Romance",
                tags = "R18"
            )
        )
        assertTrue(
            Logic.isAdultSubject(
                chuhai,
                "Animation,Comedy,Romance",
                flagged = true
            )
        )
        assertTrue(
            Logic.isAdultSubject(
                chuhai,
                "Animation,Comedy,Romance",
                tags = "Ecchi"
            )
        )
        // Batas bukti: metadata benar-benar polos di semua
        // field tidak bisa dibedakan dari anime normal.
        assertFalse(
            Logic.isAdultSubject(
                chuhai,
                "Animation,Comedy,Romance",
                description = "Anthology series."
            )
        )
    }

    @Test fun chuhaiLipsLapisKatalogRiwayat() {
        // Lapis katalog/riwayat: mode biasa membuang, mode
        // dewasa tetap tampil dan ditandai adult.
        val chuhai = "Chuhai Lips: Canned Flavor of Married Women"
        fun item(t: String, genre: String) = CatalogItem(
            t,
            t,
            "series",
            "",
            "2024",
            genre,
            "",
            "d$t",
            Logic.FILM_PROVIDER
        )
        val items = listOf(
            item("Attack on Titan", "Animation, Action"),
            item(chuhai, "Animation,Comedy,Ecchi,Romance")
        )
        assertEquals(
            listOf("Attack on Titan"),
            Logic.visibleItems(items, adultMode = false).map { it.title }
        )
        val dewasa = Logic.visibleItems(items, adultMode = true)
        assertEquals(2, dewasa.size)
        assertTrue(dewasa[1].adult)
        assertFalse(dewasa[0].adult)
        assertTrue(Logic.isAdultItem(items[1]))
        assertEquals(
            listOf("Attack on Titan"),
            Logic.historyForMode(items, adultMode = false).map { it.title }
        )
        // Kategori Mode Dewasa tetap mencocokkan item ecchi.
        assertTrue(Logic.matchesAdultCategory(items[1], "hentai"))
    }

    @Test fun katalogDewasaTampilDanChipPerMode() {
        fun item(t: String, provider: String) =
            CatalogItem(t, t, "movie", "", "2024", "", "", "d$t", provider)
        val posters = (1..20).map { item("Film$it", Logic.FILM_PROVIDER) }
        val wide = listOf(item("Dewasa1", "xvideos"), item("Dewasa2", "xnxx"))
        val ordered = Logic.orderCatalog(posters + wide, adultMode = true)
        // Thumbnail dewasa sesudah 3 baris poster, bukan terkubur
        // di posisi 21+; sisa poster menyusul.
        assertEquals("Dewasa1", ordered[12].title)
        assertEquals("Dewasa2", ordered[13].title)
        assertEquals("Film13", ordered[14].title)
        assertEquals(22, ordered.size)
        // Mode biasa urutan tidak disentuh.
        assertEquals(posters, Logic.orderCatalog(posters, adultMode = false))
        // Label status menyebut sumber dewasa saat mode aktif.
        assertEquals(
            "133 judul · XVD/NX/PNH/R34 · Mode Dewasa",
            Logic.catalogStatusLabel(133, true)
        )
        assertEquals("20 judul", Logic.catalogStatusLabel(20, false))
        // Provider yang dihapus tidak dikenal lagi; riwayat
        // lamanya disaring decodeHistory, bukan kartu mati.
        assertFalse(Logic.isKnownProvider("provider-dihapus"))
        assertTrue(
            Logic.decodeHistory(
                "provider-dihapus\td1\tid1\tJudul Lama\t\t2024\t0\t1\t2\tmovie\t0"
            ).isEmpty()
        )
        // Pilihan kategori tersimpan per mode.
        assertEquals("browse:catalog:1", Logic.browseSectionPrefKey(true))
        assertEquals("browse:catalog:0", Logic.browseSectionPrefKey(false))
        // Chip provider dewasa ber-prefix, bersih di mode biasa.
        assertEquals("xvideos:trending", Logic.adultSectionKey("xvideos", "trending"))
        assertEquals(
            "xvideos" to "trending",
            Logic.parseAdultSection("xvideos:trending"),
        )
        assertEquals(null, Logic.parseAdultSection("trending"))
        assertEquals("", Logic.sectionForMode("xvideos:trending", false))
        assertEquals("trending", Logic.sectionForMode("trending", false))
        // Chip section ber-prefix provider sah di mode dewasa
        // (kunci sama antar-provider tidak bertabrakan).
        assertEquals(
            "xvideos:trending",
            Logic.sectionForMode("xvideos:trending", true),
        )
        assertEquals("indonesia", Logic.sectionForMode("indonesia", true))
    }

    @Test fun headerTanpaGearPengaturanLewatAnda() {
        // Perintah pemilik 2026-12-29: gear kanan atas dihapus,
        // Pengaturan cukup lewat Anda bar bawah.
        assertEquals(listOf("cari"), Logic.headerActions())
    }

    @Test fun auditRaceBackDanChat() {
        assertTrue(Logic.isCurrentGeneration(3, 3))
        assertFalse(Logic.isCurrentGeneration(2, 3))
        assertTrue(Logic.shouldRetryAfterRejoin(0, joined = false))
        assertFalse(Logic.shouldRetryAfterRejoin(0, joined = true))
        assertFalse(Logic.shouldRetryAfterRejoin(5, joined = false))
        assertEquals(200, Logic.trimChatLines((1..250).map { "$it" }).size)
        assertEquals("close-sheet", Logic.backAction("player", true))
        assertEquals("exit-player", Logic.backAction("player", false))
        assertEquals("catalog", Logic.backAction("detail", false))
        assertEquals("catalog", Logic.backAction("settings", false))
        assertEquals("exit-app", Logic.backAction("catalog", false))
        assertEquals("exit-app", Logic.backAction("join", false))
    }

    @Test fun privasiPencarianDewasaDanLabelSumber() {
        assertFalse(Logic.shouldSaveSearchHistory(adultMode = true))
        assertTrue(Logic.shouldSaveSearchHistory(adultMode = false))
        assertEquals("mpd", Logic.streamExt("https://x/y.mpd?sig=abc", ""))
        assertEquals("m3u8", Logic.streamExt("https://x/y", ".m3u8"))
        val a = PlaySource("https://x/a.mpd", "Indonesian Dub", 720, "", "mpd", "browser")
        val b = PlaySource("https://x/b.mpd", "Indonesian Dub", 720, "", "mpd", "browser")
        val c = PlaySource("https://x/c.mp4", "Original Audio", 480, "", "mp4", "browser")
        assertEquals(
            listOf("Dub Indonesia · 720p (1)", "Dub Indonesia · 720p (2)", "Original Audio · 480p"),
            Logic.sourceButtonLabels(listOf(a, b, c)),
        )
    }

    @Test fun resumeDanMenuSubtitle() {
        assertEquals(
            "resume:" + Logic.FILM_PROVIDER + "|slug|1|2",
            Logic.resumeKey(Logic.FILM_PROVIDER, "slug", 1, 2),
        )
        assertFalse(Logic.shouldResume(5.0))
        assertTrue(Logic.shouldResume(754.0))
        assertEquals("12:34", Logic.formatPosition(754.0))
        assertEquals("1:02:03", Logic.formatPosition(3723.0))
        assertEquals(
            listOf("Mati", "Bahasa Indonesia", "English"),
            Logic.subtitleChoices(
                listOf(
                    Caption("Bahasa Indonesia", "https://x/id.srt"),
                    Caption("English", "https://x/en.srt"),
                ),
            ),
        )
    }

    @Test fun kartuDewasaJudulBersihDanRasio169() {
        // Screenshot pemilik 2026-12-29 20:06 WIB: judul dewasa
        // mentah nama berkas penuh garis bawah, thumbnail terlalu
        // tinggi ber bilah hitam.
        val item = CatalogItem(
            id = "1", title = "bokep_indo.ngentot_guruku_yang_sedang_kesepian",
            type = "movie", poster = "", year = "5 min", genre = "",
            rating = "", detailPath = "x", provider = "xvideos",
        )
        assertEquals(
            "Bokep indo ngentot guruku yang sedang kesepian",
            Logic.cardTitle(item),
        )
        assertEquals(
            "Cute indonesia muslim woman",
            Logic.cleanAdultTitle("cute_indonesia_muslim_woman."),
        )
        // Judul film normal tidak diubah.
        assertEquals(
            "Squid Game",
            Logic.cardTitle(item.copy(title = "Squid Game", provider = Logic.FILM_PROVIDER)),
        )
        // Thumbnail lebar persis 16:9 dari lebar isi kartu.
        assertEquals(182, Logic.wideThumbHeightDp(324))
        assertEquals(270, Logic.wideThumbHeightDp(480))
        // Poster tegak persis 2:3 lebar nyata kartu.
        assertEquals(99, Logic.posterThumbHeight(66))
        assertEquals(180, Logic.posterThumbHeight(120))
    }

    @Test fun chipKategoriBergantiModeDewasa() {
        // Klarifikasi pemilik 2026-12-29 20:08 WIB: Mode Dewasa
        // aktif tapi chip masih Semua/Trending/Hollywood normal
        // dan upstream tidak masuk katalog dewasa.
        val chips = Logic.adultChips(
            listOf(
                "trending" to "Trending Dunia",
                "indonesia" to "Indonesia",
                "asian" to "Asian",
            ),
        )
        assertEquals(
            listOf(
                "Semua", "Midnight", "Hentai", "Adult", "Erotic",
                "JAV", "Ecchi", "Porn", "Uncensored", "Sex",
                "Anime Hentai", "Trending Dunia", "Indonesia", "Asian",
            ),
            chips.map { it.second },
        )
        assertEquals("adult:9", chips[0].first)
        // Chip normal tidak boleh bocor ke mode dewasa dan
        // sebaliknya kategori dewasa tidak terbawa mode biasa.
        assertEquals("adult:9", Logic.sectionForMode("", adultMode = true))
        assertEquals(
            "adult:9",
            Logic.sectionForMode("ranking:123", adultMode = true),
        )
        assertEquals("midnight", Logic.sectionForMode("midnight", adultMode = true))
        assertEquals("", Logic.sectionForMode("midnight", adultMode = false))
        assertEquals("", Logic.sectionForMode("adult:9", adultMode = false))
        // Kategori kata-cari upstream dewasa dari perangkat.
        assertEquals("midnight", Logic.adultKeyword("midnight"))
        assertEquals("anime hentai", Logic.adultKeyword("anime hentai"))
        assertEquals(null, Logic.adultKeyword("adult:9"))
        // Feed dewasa menyesuaikan etalase asli provider
        // (pemilik 2027-01-01): modul tabId=9 jadi chip
        // sesudah Semua, bukan pencarian kata, dan pilihan
        // modul tersimpan per mode tidak dibuang.
        val feedChips = Logic.adultChips(
            listOf("xvideos:trending" to "XVD Trending"),
            listOf("feed:abc" to "Modul Hari Ini"),
        )
        assertEquals(
            listOf("Semua", "Modul Hari Ini", "Midnight"),
            feedChips.take(3).map { it.second },
        )
        assertEquals(null, Logic.adultKeyword("feed:abc"))
        assertEquals("abc", Logic.feedSectionCode("feed:abc"))
        assertEquals(
            "feed:abc",
            Logic.sectionForMode("feed:abc", adultMode = true),
        )
    }

    @Test fun kategoriDewasaKataCariWajibRelevan() {
        fun item(title: String, provider: String, genre: String = ""): CatalogItem =
            CatalogItem("1", title, "movie", "", "", genre, "", "", provider, adult = true)
        // Screenshot pemilik 2026-12-30 06:53: chip Hentai,
        // kartu XVD generik bukan hentai wajib dibuang.
        val generic = item("Bokep indo ngentot guruku yang sedang kesepian", "xvideos")
        assertFalse(Logic.matchesAdultCategory(generic, "hentai"))
        assertTrue(Logic.matchesAdultCategory(item("Hentai Anime Girl", "xvideos"), "hentai"))
        assertTrue(Logic.matchesAdultCategory(item("Polos", "xnxx", "Anime, Ecchi"), "hentai"))
        // upstream pencarian kategori tetap, tidak disaring.
        assertTrue(Logic.matchesAdultCategory(item("Judul upstream", Logic.FILM_PROVIDER), "hentai"))
        // Semua/Midnight/section provider tidak disaring.
        assertTrue(Logic.matchesAdultCategory(generic, "adult:9"))
        assertTrue(Logic.matchesAdultCategory(generic, "midnight"))
        assertTrue(Logic.matchesAdultCategory(generic, "xvideos:trending"))
        // Screenshot 07:38: live-action Manga Romance bukan
        // hentai; manga saja tidak cukup.
        val manga = item("Ai ai-generated manga romance", "xvideos")
        assertFalse(Logic.matchesAdultCategory(manga, "hentai"))
        val romance = item("Manga Romance", "xnxx")
        assertFalse(Logic.matchesAdultCategory(romance, "anime hentai"))
        val tigaD = item("3D Hentai Girl", "xvideos")
        assertTrue(Logic.matchesAdultCategory(tigaD, "hentai"))
        // Pengisian kategori: kueri sinonim + 2 halaman.
        val kueri = Logic.adultCategoryQueries("hentai")
        assertEquals(listOf("hentai", "anime hentai", "ecchi"), kueri)
        assertEquals(listOf(1, 2), Logic.adultCategoryPages(1))
        assertEquals(listOf(3, 4), Logic.adultCategoryPages(2))
        // Cadangan Midnight disaring ketat termasuk upstream.
        val cadangan = listOf(
            item("Hentai upstream", Logic.FILM_PROVIDER),
            item("Film Biasa", Logic.FILM_PROVIDER)
        )
        val ketat = Logic.filterAdultCategoryStrict(cadangan, "hentai")
        assertEquals(listOf("Hentai upstream"), ketat.map { it.title })
        // Saring mengosongkan provider: tetap kosong.
        assertEquals(emptyList<CatalogItem>(), Logic.filterAdultCategory(listOf(generic), "hentai"))
    }

    @Test fun sinonimKategoriDanPencarianDewasa() {
        fun item(title: String, provider: String): CatalogItem =
            CatalogItem("1", title, "movie", "", "", "", "", "", provider, adult = true)
        assertTrue(Logic.matchesAdultCategory(item("Japanese Uncensored", "pornhub"), "jav"))
        assertTrue(Logic.matchesAdultCategory(item("No Censor Edition", "xnxx"), "uncensored"))
        // Token utuh: sex tidak cocok Essex.
        assertFalse(Logic.matchesAdultCategory(item("Essex Girls", "xvideos"), "sex"))
        assertTrue(Logic.matchesAdultCategory(item("Hot Sex Tape", "xvideos"), "sex"))
        // Pencarian dewasa: generik dibuang, film tetap.
        val generic = item("Bokep indo guruku", "xvideos")
        val hentai = item("Hentai Story", "xvideos")
        val campuran = listOf(generic, hentai, item("Film Lain", Logic.FILM_PROVIDER))
        val hasil = Logic.filterAdultSearch(campuran, "hentai")
        assertEquals(listOf("Hentai Story", "Film Lain"), hasil.map { it.title })
        // Gagal sebagian tombol kecil, gagal total besar.
        assertEquals("small", Logic.retryStyle(112, true))
        assertEquals("big", Logic.retryStyle(0, true))
        assertEquals("none", Logic.retryStyle(112, false))
    }

    @Test fun topBarDanChipRingkas() {
        // Perintah pemilik 2026-12-29 20:22 WIB.
        assertTrue(Logic.HEADER_LOGO_DP <= 28)
        assertTrue(Logic.HEADER_TITLE_SP <= 18f)
        assertTrue(Logic.HEADER_ICON_DP <= 42)
        assertTrue(Logic.CHIP_HEIGHT_DP in 34..38)
        assertTrue(Logic.CHIP_TEXT_SP <= 14f)
    }

    @Test fun episodeDiAtas200TetapTerjangkau() {
        val eps = (1..230).map { Episode(1, it, "E$it") }
        val groups = Logic.episodeGroups(eps)
        assertEquals(5, groups.size)
        assertEquals("S1 E201–230", groups.last().first)
        assertEquals(230, groups.last().second.last().ep)
        assertEquals(230, groups.sumOf { it.second.size })
        // Auto-next: episode berikut, terakhir tidak ada.
        assertEquals(2, Logic.nextEpisode(eps, Episode(1, 1, ""))?.ep)
        assertEquals(null, Logic.nextEpisode(eps, Episode(1, 230, "")))
        assertEquals(null, Logic.nextEpisode(eps, Episode(9, 9, "")))
    }

    @Test fun sumberProviderLainHanyaJudulSamaPersis() {
        assertTrue(Logic.sameTitle("Squid Game", "2024", "squid  game!", "2024"))
        assertTrue(Logic.sameTitle("Squid Game", "", "Squid Game", "2024"))
        assertFalse(Logic.sameTitle("Squid Game", "2024", "Squid Game 2", "2024"))
        assertFalse(Logic.sameTitle("Squid Game", "2021", "Squid Game", "2024"))
        assertEquals(60, Logic.MAX_SOURCES_SHOWN)
    }

    @Test fun resumeTidakMepetAkhirDanBackTutupPanel() {
        assertTrue(Logic.shouldResume(754.0, 3600.0))
        assertFalse(Logic.shouldResume(3595.0, 3600.0))
        assertFalse(Logic.shouldResume(5.0, 3600.0))
        assertEquals("close-sheet", Logic.backAction("catalog", true))
        assertEquals(500, Logic.cleanChatInput("x".repeat(600)).length)
    }

    @Test fun penontonKeluarPlayerTidakDiseretAnchor() {
        // Anchor/play/pause/seek/film baru tidak menarik
        // penonton yang keluar manual ke katalog; banner
        // gabung nonton yang menawarkan masuk lagi. Stop
        // tetap diikuti supaya banner hilang.
        assertFalse(Logic.shouldApplySync("anchor", followingRoom = false))
        assertFalse(Logic.shouldApplySync("pause", followingRoom = false))
        assertFalse(Logic.shouldApplySync("url", followingRoom = false))
        assertTrue(Logic.shouldApplySync("stop", followingRoom = false))
        assertTrue(Logic.shouldApplySync("anchor", followingRoom = true))
        assertTrue(Logic.shouldApplySync("url", followingRoom = true))
        // Host rejoin film jalan: state basi tidak diterapkan.
        assertFalse(Logic.shouldApplyRejoinState(isHost = true, hasPlayer = true))
        assertTrue(Logic.shouldApplyRejoinState(isHost = false, hasPlayer = true))
        assertTrue(Logic.shouldApplyRejoinState(isHost = true, hasPlayer = false))
        // Rantai reconnect berlanjut sesudah percobaan gagal.
        assertTrue(Logic.shouldScheduleRejoinOnError(true, false, false))
        assertFalse(Logic.shouldScheduleRejoinOnError(false, false, false))
        assertFalse(Logic.shouldScheduleRejoinOnError(true, true, false))
        assertFalse(Logic.shouldScheduleRejoinOnError(true, false, true))
    }

    @Test fun bannerGabungNontonKatalog() {
        fun label(
            title: String,
            hasUrl: Boolean = true,
            isHost: Boolean = false,
            metaAdult: Boolean = false,
            adultMode: Boolean = false
        ): String? = Logic.roomBannerLabel(
            title,
            hasUrl,
            isHost,
            metaAdult,
            adultMode
        )
        // Penonton di katalog sesudah keluar player: banner
        // tampil selama host masih memutar.
        assertEquals("▶ Sedang diputar: Stranger Things", label("Stranger Things"))
        // Judul kosong tetap ada jalan masuk.
        assertEquals("▶ Sedang diputar: Film room", label("  "))
        // Host stop / tidak ada film: banner hilang.
        assertEquals(null, label("Stranger Things", hasUrl = false))
        // Host sendiri tidak ditawari gabung filmnya.
        assertEquals(null, label("Stranger Things", isHost = true))
        // Judul dewasa tidak bocor saat Mode Dewasa mati,
        // tampil saat mode dewasa aktif.
        assertEquals(null, label("Judul Dewasa", metaAdult = true))
        assertEquals(
            "▶ Sedang diputar: Judul Dewasa",
            label("Judul Dewasa", metaAdult = true, adultMode = true)
        )
        // Host pause: banner jujur dijeda (0.1.60).
        assertEquals(
            "⏸ Dijeda: Stranger Things",
            Logic.roomBannerLabel(
                "Stranger Things",
                true,
                false,
                false,
                false,
                playing = false
            )
        )
    }

    @Test fun driftSyncPakaiOffsetJamServer() {
        // Jam perangkat maju 10 detik: offset -10 detik dari pong
        // membuat drift anchor segar ~0, bukan +10 tiap anchor.
        val offset = Logic.serverOffsetMs(
            serverTimeMs = 100_000, t0Ms = 109_900, nowMs = 110_100,
        )
        assertEquals(-10_000L, offset)
        assertEquals(0.0, Logic.syncDriftSec(100_000, 110_000, offset), 0.001)
        assertEquals(5.0, Logic.syncDriftSec(100_000, 115_000, offset), 0.001)
        // Anchor basi >15 detik tidak diekstrapolasi.
        assertEquals(0.0, Logic.syncDriftSec(100_000, 200_000, offset), 0.001)
    }

    @Test fun dedupeKatalogNonLatinDanTipe() {
        fun item(
            t: String, year: String = "2013", type: String = "movie",
            provider: String = Logic.FILM_PROVIDER,
        ) = CatalogItem("1", t, type, "", year, "", "", t, provider)
        // Judul non-Latin tidak runtuh jadi satu kartu.
        val merged = Logic.mergeCatalog(
            listOf(listOf(item("進撃の巨人"), item("君の名は"), item("Up"))),
        )
        assertEquals(3, merged.size)
        // Judul sama tahun kosong vs terisi = satu kartu.
        assertEquals(
            1,
            Logic.mergeCatalog(
                listOf(listOf(item("Squid Game", "")), listOf(item("Squid Game", "2024"))),
            ).size,
        )
        // Film vs series dan poster vs thumbnail dewasa terpisah.
        assertEquals(
            2,
            Logic.mergeCatalog(
                listOf(listOf(item("Dark", "2017"), item("Dark", "2017", "series"))),
            ).size,
        )
        assertEquals(
            2,
            Logic.mergeCatalog(
                listOf(
                    listOf(
                        item("Hot", "10:00"),
                        item("Hot", "10:00", provider = "xvideos"),
                    ),
                ),
            ).size,
        )
        assertTrue(Logic.captionNeedsRegister("https://cdn.example/id.srt"))
        assertFalse(Logic.captionNeedsRegister("/api/stream/abc"))
    }

    @Test fun skemaUrlHurufBesarTidakLewatiProksi() {
        // Putaran 4: "HTTP://" dulu lolos posterUrl/caption dan
        // dimuat langsung berheader token room ke CDN asing.
        assertTrue(Logic.posterUrl("HTTP://cdn.example/p.jpg")
            .startsWith(Logic.SERVER_BASE + "/api/poster?u="))
        assertTrue(Logic.posterUrl("//cdn.example/p.jpg")
            .startsWith(Logic.SERVER_BASE + "/api/poster?u="))
        assertEquals("", Logic.posterUrl("data:image/png;base64,xx"))
        assertEquals("", Logic.posterUrl("file:///sdcard/p.jpg"))
        assertEquals(
            Logic.SERVER_BASE + "/api/poster?id=1",
            Logic.posterUrl("/api/poster?id=1"),
        )
        assertTrue(Logic.captionNeedsRegister("HTTP://cdn.example/id.vtt"))
        assertTrue(Logic.captionNeedsRegister("http://cdn.example/id.srt"))
        assertTrue(Logic.captionNeedsRegister("//cdn.example/id.srt"))
        assertFalse(Logic.captionNeedsRegister(
            Logic.SERVER_BASE + "/api/stream/abc"))
        // Header token hanya untuk server sendiri.
        assertTrue(Logic.isServerUrl("/api/stream/abc"))
        assertTrue(Logic.isServerUrl(Logic.SERVER_BASE + "/api/stream/abc"))
        assertFalse(Logic.isServerUrl("https://cdn.example/x.mpd"))
        assertFalse(Logic.isServerUrl("//cdn.example/x.mpd"))
        assertFalse(Logic.isServerUrl(Logic.SERVER_BASE + ".evil.example/x"))
    }

    @Test fun residuPrivasiTerjangkauHapus() {
        assertFalse(Logic.hasPrivacyResidue(setOf("name", "room")))
        assertTrue(Logic.hasPrivacyResidue(setOf("searchHistory")))
        assertTrue(Logic.hasPrivacyResidue(setOf("resume:x|y|0|0")))
        assertTrue(Logic.hasPrivacyResidue(setOf("detailPoster")))
        assertTrue(Logic.hasPrivacyResidue(
            setOf(Logic.browseSectionPrefKey(true)),
        ))
        // Semua kunci detail yang ditulis showDetail terdaftar.
        assertEquals(8, Logic.DETAIL_PREF_KEYS.size)
        assertTrue("detailTitle" in Logic.DETAIL_PREF_KEYS)
    }

    @Test fun dedupeDewasaGenerikDanDubTidakTerpotong24() {
        fun adult(path: String, provider: String = "xvideos") =
            CatalogItem(path, "Video", "movie", "", "10:00", "", "",
                path, provider, adult = true)
        // Judul generik sama, video berbeda: tetap dua kartu;
        // identitas sama (halaman berikut) tetap dedupe.
        assertEquals(
            2,
            Logic.mergeCatalog(
                listOf(listOf(adult("a"), adult("b"), adult("a"))),
            ).size,
        )
        assertEquals(
            2,
            Logic.mergeCatalog(
                listOf(listOf(adult("a"), adult("a", "xnxx"))),
            ).size,
        )
        // Cocok lintas-provider judul generik dewasa ditolak,
        // judul panjang spesifik diterima, film normal tetap.
        val detail = CatalogItem(
            "1", "Video", "movie", "", "", "", "", "d", Logic.FILM_PROVIDER,
            adult = true,
        )
        assertFalse(Logic.canCrossMatch(detail, adult("a")))
        val longDetail = detail.copy(
            title = "Judul Panjang Spesifik Sekali",
        )
        assertTrue(Logic.canCrossMatch(
            longDetail,
            adult("a").copy(title = "Judul Panjang Spesifik Sekali"),
        ))
        // Dub maks 60 selaras sumber tampil, Original dipertahankan.
        val dubs = (1..70).map { Dub("d$it", "Dub $it", "") } +
            Dub("orig", "Original Audio", "")
        val picked = Logic.selectDubs(dubs)
        assertEquals(60, picked.size)
        assertTrue(picked.any { it.id == "orig" })
        assertEquals(3, Logic.selectDubs(dubs.take(3)).size)
    }

    @Test fun paginationSebagianProviderGagalTidakTerlewat() {
        assertEquals("advance", Logic.paginationOutcome(10, 20, false))
        assertEquals(
            "advance-partial", Logic.paginationOutcome(10, 15, true),
        )
        assertEquals("retry", Logic.paginationOutcome(10, 10, true))
        assertEquals("ended", Logic.paginationOutcome(10, 10, false))
        // Label sesudah rejoin mengikuti mode/kategori, bukan
        // selalu label polos.
        assertEquals(
            "20 judul",
            Logic.statusAfterRejoin(Logic.NETWORK_ERROR, 20, false, "genre:1"),
        )
        assertTrue(
            Logic.statusAfterRejoin(Logic.NETWORK_ERROR, 20, true)
                .contains("Mode Dewasa"),
        )
    }

    @Test fun subtitleOpaqueBawaEkstensiDanPilihanDipertahankan() {
        // URL opaque proksi tanpa ekstensi: ext asal menentukan
        // MIME, WebVTT tidak ditebak SubRip.
        assertEquals("vtt", Logic.captionMimeKind("vtt", "/api/stream/abc"))
        assertEquals("vtt", Logic.captionMimeKind("", "https://x/id.VTT?y=1"))
        assertEquals("ssa", Logic.captionMimeKind("ass", "/api/stream/abc"))
        assertEquals("srt", Logic.captionMimeKind("", "/api/stream/abc"))
        val caps = listOf(
            Caption("Indonesia", "/a", "vtt"),
            Caption("English", "/b", "srt"),
        )
        // Mati tetap mati di fallback/auto-next; bahasa pilihan
        // dipilih lagi; tanpa pilihan subtitle pertama.
        assertEquals(-1, Logic.pickCaptionIndex(caps, "English", off = true))
        assertEquals(1, Logic.pickCaptionIndex(caps, "english", off = false))
        assertEquals(0, Logic.pickCaptionIndex(caps, "Arab", off = false))
        assertEquals(0, Logic.pickCaptionIndex(caps, "", off = false))
        assertEquals(-1, Logic.pickCaptionIndex(emptyList(), "", off = false))
        // Daftar mentah bahasa lain duluan: yang muncul
        // tetap Indonesia, bukan bahasa lain (pemilik
        // 2026-12-31, versi Original Audio).
        val mentah = listOf(
            Caption("English", "/en", "srt"),
            Caption("id-ID", "/id", "vtt")
        )
        assertEquals(1, Logic.pickCaptionIndex(mentah, "", off = false))
        assertEquals(1, Logic.pickCaptionIndex(mentah, "Arab", off = false))
        assertEquals("id-ID", Logic.sortCaptions(mentah).first().lang)
    }

    @Test fun buruCaptionIndonesiaOriginalAudio() {
        // Label Indonesia semua bentuk upstream dikenali;
        // bahasa lain tidak ikut terangkat.
        val indoLangs = listOf(
            "Bahasa Indonesia", "Indonesian", "Indonesia",
            "indo", "id", "ind", "in", "id-ID", "in_ID"
        )
        for (lang in indoLangs) {
            assertTrue(lang, Logic.isIndonesianCaption(lang))
        }
        for (lang in listOf("English", "en", "Hindi", "Indian")) {
            assertFalse(lang, Logic.isIndonesianCaption(lang))
        }
        // Bahasa Melayu/Malaysia bukan Indonesia: caption
        // Melayu saja tidak menghentikan buruan dan tidak
        // dipilih otomatis mengalahkan Indonesia.
        for (lang in listOf("Bahasa Melayu", "Bahasa Malaysia", "Malay", "ms-MY")) {
            assertFalse(lang, Logic.isIndonesianCaption(lang))
        }
        val malayOnly = listOf(Caption("Bahasa Melayu", "/ms"))
        assertTrue(Logic.needsCaptionHunt(malayOnly, true))
        val malayFirst = listOf(Caption("Bahasa Melayu", "/ms"), Caption("Bahasa Indonesia", "/id"))
        assertEquals(1, Logic.pickCaptionIndex(malayFirst, "", false))
        assertEquals("Bahasa Indonesia", Logic.sortCaptions(malayFirst).first().lang)
        // extCaptions kosong atau hanya bahasa lain dengan
        // sumber jalan = buru menyusul; sudah ada Indonesia
        // atau tidak ada sumber = tidak berburu sia-sia.
        assertTrue(Logic.needsCaptionHunt(emptyList(), true))
        val englishOnly = listOf(Caption("English", "/en"))
        assertTrue(Logic.needsCaptionHunt(englishOnly, true))
        val indoCap = listOf(Caption("Indonesian", "/id"))
        assertFalse(Logic.needsCaptionHunt(indoCap, true))
        assertFalse(Logic.needsCaptionHunt(emptyList(), false))
        // Original Audio diburu dulu, lalu Sub/Dub Indonesia.
        assertEquals(0, Logic.captionHuntDubRank("Original Audio"))
        assertEquals(0, Logic.captionHuntDubRank(""))
        assertEquals(1, Logic.captionHuntDubRank("Indonesian sub"))
        assertEquals(2, Logic.captionHuntDubRank("Indonesian dub"))
        assertEquals(3, Logic.captionHuntDubRank("Spanish dub"))
        // Anggaran buruan total: sisa menyusut dan berhenti
        // di nol, tidak negatif menahan autoplay selamanya.
        assertEquals(Logic.CAPTION_HUNT_BUDGET_MS, Logic.captionHuntRemainingMs(1_000, 1_000))
        val sisa = Logic.captionHuntRemainingMs(1_000, 6_000)
        assertEquals(Logic.CAPTION_HUNT_BUDGET_MS - 5_000, sisa)
        assertEquals(0L, Logic.captionHuntRemainingMs(1_000, 999_000))
    }

    @Test fun indeksResumeDibatasiTerbaru() {
        val lama = (1..70).map { "resume:" + Logic.FILM_PROVIDER + "|judul$it|0|0" }
        val (kept, removed) = Logic.resumeIndexUpdate(
            lama, "resume:" + Logic.FILM_PROVIDER + "|baru|1|2",
        )
        assertEquals(Logic.MAX_RESUME_KEYS, kept.size)
        assertEquals("resume:" + Logic.FILM_PROVIDER + "|baru|1|2", kept.first())
        assertEquals(11, removed.size)
        // Kunci yang disimpan lagi naik ke depan tanpa duplikat.
        val (kept2, removed2) = Logic.resumeIndexUpdate(
            listOf("resume:a|1|0|0", "resume:b|2|0|0"),
            "resume:b|2|0|0",
        )
        assertEquals(listOf("resume:b|2|0|0", "resume:a|1|0|0"), kept2)
        assertEquals(emptyList<String>(), removed2)
    }

    @Test fun aliasFormatDanSubtitleTtml() {
        // Kind server "dash"/"hls" sama dengan mpd/m3u8.
        assertEquals("mpd", Logic.normalizeStreamExt("dash"))
        assertEquals("mpd", Logic.normalizeStreamExt(".MPD"))
        assertEquals("m3u8", Logic.normalizeStreamExt("hls"))
        assertEquals("mkv", Logic.normalizeStreamExt("matroska"))
        assertEquals("mp4", Logic.normalizeStreamExt("mp4"))
        val dash = PlaySource("https://x/a", "Original", 720, "", "dash", "server")
        assertEquals(0, Logic.formatRank(dash))
        // Subtitle TTML/WebVTT tidak ditebak SubRip.
        assertEquals("ttml", Logic.captionMimeKind("ttml", "/api/stream/abc"))
        assertEquals("ttml", Logic.captionMimeKind("dfxp", "/api/stream/abc"))
        assertEquals("vtt", Logic.captionMimeKind("webvtt", "/api/stream/abc"))
        // Batas video ikut layar landscape, portrait dibalik.
        assertEquals(1920 to 1080, Logic.maxVideoSizePx(1920, 1080))
        assertEquals(1600 to 720, Logic.maxVideoSizePx(720, 1600))
        assertEquals(640 to 360, Logic.maxVideoSizePx(0, 0))
    }

    @Test fun fallbackLompatUrlSamaDanCaptionKode() {
        fun src(url: String, q: Int) =
            PlaySource(url, "Dub Indonesia", q, "", "mpd", "browser")
        val sources = listOf(
            src("https://x/m.mpd", 1080), src("https://x/m.mpd", 720),
            src("https://x/m.mpd", 480), src("https://x/v.mp4", 720),
        )
        assertEquals(3, Logic.nextFallbackIndex(sources, 0))
        assertEquals(-1, Logic.nextFallbackIndex(sources, 3))
        // Subtitle berkode id diprioritaskan, label dobel bernomor.
        val caps = Logic.sortCaptions(
            listOf(Caption("en", "https://x/en"), Caption("id", "https://x/id")),
        )
        assertEquals("id", caps[0].lang)
        assertEquals(
            listOf("Mati", "English (1)", "English (2)"),
            Logic.subtitleChoices(
                listOf(Caption("English", "a"), Caption("English", "b")),
            ),
        )
        // Film vs series judul sama tidak cocok.
        assertFalse(
            Logic.sameTitle("Dark", "2017", "Dark", "2017", "movie", "series"),
        )
        assertEquals(
            "xvideos:trending",
            Logic.sectionForMode("xvideos:trending", adultMode = true),
        )
    }

    @Test fun riwayatEpisodeDanKodeRoom() {
        val item = CatalogItem(
            "1", "Series", "series", "", "2024", "", "", "dark", Logic.FILM_PROVIDER,
        )
        val raw = Logic.encodeHistory(
            listOf(item), mapOf(Logic.historyKey(item) to Episode(2, 5, "")),
        )
        assertEquals(5, Logic.decodeHistoryEpisodes(raw)[Logic.historyKey(item)]?.ep)
        assertEquals("series", Logic.decodeHistory(raw)[0].type)
        assertTrue(Logic.validRoomCode("AMW9VL"))
        assertFalse(Logic.validRoomCode("AB&CD"))
        assertFalse(Logic.validRoomCode("ABC"))
        // Emoji di batas chat tidak terbelah.
        val chat = Logic.cleanChatInput("x".repeat(499) + "🎬🎬")
        assertEquals(500, chat.codePointCount(0, chat.length))
        // Danmaku lane penuh = lewati, bukan tumpuk.
        assertEquals(-1, Logic.danmakuLane(longArrayOf(9999, 9999), 100))
    }

    @Test fun subtitleIndonesiaPertama() {
        val caps = Logic.sortCaptions(
            listOf(Caption("English", "https://x/en.srt"), Caption("Bahasa Indonesia", "https://x/id.srt")),
        )
        assertEquals("Bahasa Indonesia", caps[0].lang)
    }

    @Test fun hasilAsyncLayarLamaTidakMenimpaLayarBaru() {
        // Layar sama + generasi sama: terapkan.
        assertTrue(Logic.shouldApplyAsync(3, 3, 7, 7))
        // Pengguna sudah pindah layar: buang walau generasi sama.
        assertFalse(Logic.shouldApplyAsync(3, 4, 7, 7))
        // Muat lebih baru di layar sama: buang yang lama.
        assertFalse(Logic.shouldApplyAsync(3, 3, 7, 8))
    }

    @Test fun dataMobileNullAdalahErrorBukanKosong() {
        assertEquals("isi", Logic.requireMobileData("isi"))
        var thrown = false
        try {
            Logic.requireMobileData<String>(null)
        } catch (e: java.io.IOException) {
            thrown = true
        }
        assertTrue(thrown)
    }

    @Test fun paginationDewasaMenggabungDariDaftarMentah() {
        fun poster(t: String) = CatalogItem(
            t, t, "movie", "", "2024", "", "", t, Logic.FILM_PROVIDER, true,
        )
        fun wide(t: String) = CatalogItem(
            t, t, "movie", "", "", "", "", t, "xvideos", true,
        )
        val raw = (1..14).map { poster("Film $it") } + wide("Video A")
        val ordered = Logic.orderCatalog(raw, adultMode = true)
        // Urutan tampil mengacak daftar mentah (wide naik).
        assertTrue(ordered != raw)
        // Halaman berikut digabung ke mentah: awalan utuh,
        // tidak ada judul hilang/dobel sesudah diurutkan lagi.
        val merged = Logic.appendCatalog(
            raw, listOf(listOf(wide("Video B"), poster("Film 1"))),
        )
        assertEquals(raw, merged.take(raw.size))
        assertEquals(
            merged.size,
            Logic.orderCatalog(merged, adultMode = true).size,
        )
    }

    @Test fun anchorHostBufferingTidakMempausePenonton() {
        // Niat putar tetap disiarkan walau sedang buffering.
        assertTrue(Logic.syncPlaying(playWhenReady = true))
        assertFalse(Logic.syncPlaying(playWhenReady = false))
    }

    @Test fun resumeBasiDihapusDiAwalDanAkhir() {
        assertEquals("save", Logic.resumeAction(600.0, 3600.0))
        assertEquals("clear", Logic.resumeAction(3590.0, 3600.0))
        assertEquals("clear", Logic.resumeAction(5.0, 3600.0))
        assertEquals("keep", Logic.resumeAction(0.0, 3600.0))
        // Durasi belum diketahui: posisi tengah tetap disimpan.
        assertEquals("save", Logic.resumeAction(600.0, 0.0))
    }

    @Test fun episodeBerikutLangsungSesudahKembaliDariLatar() {
        // Tanpa hitung mundur/konfirmasi: host kembali ke film
        // selesai langsung pindah, penonton menunggu sync host.
        assertTrue(Logic.shouldResumeEndedNext(true, true, true))
        assertFalse(Logic.shouldResumeEndedNext(true, true, false))
        assertFalse(Logic.shouldResumeEndedNext(true, false, true))
        assertFalse(Logic.shouldResumeEndedNext(false, true, true))
        assertTrue(Logic.shouldPlayNextOnEnded(isHost = true, hasNext = true))
        assertFalse(Logic.shouldPlayNextOnEnded(isHost = false, hasNext = true))
        assertFalse(Logic.shouldPlayNextOnEnded(isHost = true, hasNext = false))
    }

    @Test fun preloadAmbangLebihAwalSisa300DetikAtau75Persen() {
        // Pemilik 2026-12-30 13:43: perpindahan episode kurang
        // smooth, preload mulai lebih awal dari sisa 120 detik.
        assertFalse(Logic.preloadDue(0.0, 3600.0))
        assertFalse(Logic.preloadDue(2699.0, 3600.0))
        assertTrue(Logic.preloadDue(2700.0, 3600.0))
        assertFalse(Logic.preloadDue(899.0, 1200.0))
        assertTrue(Logic.preloadDue(900.0, 1200.0))
        assertFalse(Logic.preloadDue(299.0, 600.0))
        assertTrue(Logic.preloadDue(300.0, 600.0))
        assertTrue(Logic.preloadDue(100.0, 200.0))
        assertFalse(Logic.preloadDue(10.0, 0.0))
        assertFalse(Logic.preloadDue(-1.0, 3600.0))
        // Buffer awal lebih siap: warm 1 MB, mulai putar sesudah
        // buffer 1 detik, pulih rebuffer sesudah 2 detik.
        assertEquals(2 * 1024 * 1024, Logic.PRELOAD_WARM_MANIFEST_BYTES)
        assertEquals(4 * 1024 * 1024, Logic.PRELOAD_WARM_RANGE_BYTES)
        assertEquals(1000, Logic.BUFFER_FOR_PLAYBACK_MS)
        assertEquals(2000, Logic.BUFFER_AFTER_REBUFFER_MS)
        // Buffer minimum tidak dikurangi dari bawaan Media3:
        // buffer depan kecil membuat rebuffer/kedipan lebih
        // sering di jaringan variabel.
        assertEquals(50_000, Logic.BUFFER_MIN_MS)
        assertEquals(50_000, Logic.BUFFER_MAX_MS)
    }

    @Test fun logPlayerTerstrukturTanpaUrlToken() {
        // Artifact/kedipan saat menonton (pemilik 13:46):
        // sebab belum terbukti dari log Koyeb, log player
        // terstruktur codec/resolusi/dropped/seek tanpa
        // URL/token/judul untuk membuktikannya di perangkat.
        assertEquals(
            "event=video-format codec=video/hevc w=1920 h=1080 " +
                "bitrate=4500000 posSec=120 ep=S1E20",
            Logic.playerLogLine(
                "video-format",
                "codec=video/hevc w=1920 h=1080 bitrate=4500000",
                120.0,
                "S1E20"
            )
        )
        assertFalse(Logic.shouldLogDroppedFrames(0))
        assertFalse(Logic.shouldLogDroppedFrames(2))
        assertTrue(Logic.shouldLogDroppedFrames(3))
        assertTrue(Logic.shouldLogDroppedFrames(30))
        assertEquals("auto-transition", Logic.seekReasonName(0))
        assertEquals("seek", Logic.seekReasonName(1))
        assertEquals("seek-adjustment", Logic.seekReasonName(2))
        assertEquals("skip", Logic.seekReasonName(3))
        assertEquals("remove", Logic.seekReasonName(4))
        assertEquals("internal", Logic.seekReasonName(5))
        assertEquals("unknown", Logic.seekReasonName(99))
    }

    @Test fun janganLoncatEpisodeSebelumBenarBenarTamat() {
        // Bug pemilik 13:53: nonton belum habis tiba-tiba
        // loncat episode berikut. STATE_ENDED palsu (durasi
        // manifest/mp4 salah, seek sync lewat durasi) tidak
        // boleh memicu auto-next: hanya posisi mepet durasi.
        assertTrue(Logic.isReallyEnded(1799.0, 1800.0))
        assertTrue(Logic.isReallyEnded(1798.0, 1800.0))
        assertTrue(Logic.isReallyEnded(1800.0, 1800.0))
        assertFalse(Logic.isReallyEnded(900.0, 1800.0))
        assertFalse(Logic.isReallyEnded(1790.0, 1800.0))
        assertFalse(Logic.isReallyEnded(0.0, 1800.0))
        // Durasi tidak diketahui: tidak terbukti tamat.
        assertFalse(Logic.isReallyEnded(1799.0, 0.0))
        assertFalse(Logic.isReallyEnded(1799.0, -1.0))
        // Seek sync penonton tidak boleh melewati durasi
        // sumbernya sendiri (durasi antar-sumber beda):
        // seek lewat akhir memicu ended palsu -> loncat.
        assertEquals(1797.0, Logic.clampSeekPosition(1850.0, 1800.0), 0.0)
        assertEquals(900.0, Logic.clampSeekPosition(900.0, 1800.0), 0.0)
        assertEquals(1850.0, Logic.clampSeekPosition(1850.0, 0.0), 0.0)
        assertEquals(0.0, Logic.clampSeekPosition(-5.0, 1800.0), 0.0)
        // Regresi auto-pause pemilik 2027-01-02: tick sudah
        // menimpa lastPos jadi 0 episode baru, tetapi posisi
        // akhir tertangkap discontinuity membuktikan tamat.
        assertTrue(Logic.queuedTransitionReallyEnded(1799.0, 1800.0, 0.0, 1800.0))
        assertFalse(Logic.queuedTransitionReallyEnded(900.0, 1800.0, 0.0, 1800.0))
        assertTrue(Logic.queuedTransitionReallyEnded(-1.0, 0.0, 1799.0, 1800.0))
        assertFalse(Logic.queuedTransitionReallyEnded(-1.0, 0.0, 0.0, 1800.0))
        assertTrue(Logic.queuedTransitionReallyEnded(1799.0, 0.0, 0.0, 1800.0))
    }

    @Test fun transisiEpisodeTanpaKontrolMunculSendiri() {
        // Episode berikut judul sama = transisi mulus; judul
        // lain/episode sama/mundur bukan transisi.
        fun ep(se: Int, e: Int) = Episode(se, e, "")
        assertTrue(Logic.isEpisodeTransition("/x", ep(1, 1), "/x", ep(1, 2)))
        assertTrue(Logic.isEpisodeTransition("/x", ep(1, 12), "/x", ep(2, 1)))
        assertFalse(Logic.isEpisodeTransition("/x", ep(1, 2), "/x", ep(1, 2)))
        assertFalse(Logic.isEpisodeTransition("/x", ep(1, 2), "/x", ep(1, 1)))
        assertFalse(Logic.isEpisodeTransition("/x", ep(1, 1), "/y", ep(1, 2)))
        assertFalse(Logic.isEpisodeTransition("", ep(1, 1), "", ep(1, 2)))
        assertFalse(Logic.isEpisodeTransition("/x", ep(0, 0), "/x", ep(1, 1)))
        assertFalse(Logic.isEpisodeTransition("/x", null, "/x", ep(1, 1)))
        assertTrue(Logic.sameEpisode(ep(1, 2), ep(1, 2)))
        assertFalse(Logic.sameEpisode(ep(1, 2), ep(1, 3)))
        assertFalse(Logic.sameEpisode(null, ep(1, 2)))
        // Reuse player/view hanya transisi di layar player.
        assertTrue(Logic.shouldSeamlessTransition(true, true, true, "player"))
        assertFalse(Logic.shouldSeamlessTransition(false, true, true, "player"))
        assertFalse(Logic.shouldSeamlessTransition(true, false, true, "player"))
        assertFalse(Logic.shouldSeamlessTransition(true, true, false, "player"))
        assertFalse(Logic.shouldSeamlessTransition(true, true, true, "detail"))
        // Kontrol ditekan selama transisi; D-pad/sentuh
        // pengguna yang memunculkannya lagi.
        assertTrue(Logic.shouldSuppressController(true, userInput = false))
        assertFalse(Logic.shouldSuppressController(true, userInput = true))
        assertFalse(Logic.shouldSuppressController(false, userInput = false))
        assertFalse(Logic.controllerAutoShow(suppressed = true))
        assertTrue(Logic.controllerAutoShow(suppressed = false))
    }

    @Test fun antrePlaylistEpisodeBerikutHanyaHostTanpaResume() {
        // isHost, hasQueued, screen, manualLeave,
        // hasResume: antrean playlist host
        // membuat transisi tanpa prepare ulang (jeda
        // ganti episode pemilik 2027-01-01).
        assertTrue(
            Logic.shouldQueueNextEpisode(
                true, false, "player", false, false
            )
        )
        // Penonton tidak mendahului sync host.
        assertFalse(
            Logic.shouldQueueNextEpisode(
                false, false, "player", false, false
            )
        )
        // Sudah ada antrean di playlist: jangan dobel.
        assertFalse(
            Logic.shouldQueueNextEpisode(
                true, true, "player", false, false
            )
        )
        // Resume tersimpan episode berikut: jalur lama.
        assertFalse(
            Logic.shouldQueueNextEpisode(
                true, false, "player", false, true
            )
        )
        assertFalse(
            Logic.shouldQueueNextEpisode(
                true, false, "detail", false, false
            )
        )
        assertFalse(
            Logic.shouldQueueNextEpisode(
                true, false, "player", true, false
            )
        )
    }

    @Test fun preloadSatuSajaDedupeGagalDanHematData() {
        val key = Logic.preloadKey(Logic.FILM_PROVIDER, "/detail/x", 1, 1)
        // due, hasNext, saveData, key, blockedKeys.
        assertTrue(Logic.shouldStartPreload(true, true, false, key, emptySet()))
        // Sedang jalan/siap/gagal: kunci sama tidak diulang.
        assertFalse(Logic.shouldStartPreload(true, true, false, key, setOf(key)))
        assertFalse(Logic.shouldStartPreload(false, true, false, key, emptySet()))
        assertFalse(Logic.shouldStartPreload(true, false, false, key, emptySet()))
        assertFalse(Logic.shouldStartPreload(true, true, true, key, emptySet()))
        assertFalse(Logic.shouldStartPreload(true, true, false, "", emptySet()))
        // metered, restrictBackground, powerSave.
        assertTrue(Logic.preloadSaveData(true, false, false))
        assertTrue(Logic.preloadSaveData(false, true, false))
        assertTrue(Logic.preloadSaveData(false, false, true))
        assertFalse(Logic.preloadSaveData(false, false, false))
    }

    @Test fun preloadBatalBilaEpisodeAsalBerubah() {
        // forKey, currentKey, inPlayer, manualLeave.
        assertTrue(Logic.preloadStillValid("a", "a", true, false))
        assertFalse(Logic.preloadStillValid("a", "b", true, false))
        assertFalse(Logic.preloadStillValid("a", "a", false, false))
        assertFalse(Logic.preloadStillValid("a", "a", true, true))
        assertFalse(Logic.preloadStillValid("", "", true, false))
    }

    @Test fun preloadWarmTerbatasDanLabelPenontonCocok() {
        assertEquals("manifest", Logic.preloadWarmKind("dash"))
        assertEquals("manifest", Logic.preloadWarmKind("m3u8"))
        assertEquals("range", Logic.preloadWarmKind("mp4"))
        assertEquals("range", Logic.preloadWarmKind("mkv"))
        assertEquals(Logic.PRELOAD_WARM_MANIFEST_BYTES, Logic.preloadWarmCapBytes("mpd"))
        assertEquals(Logic.PRELOAD_WARM_RANGE_BYTES, Logic.preloadWarmCapBytes("mp4"))
        assertTrue(Logic.preloadLabelMatches("Dub Indonesia", ""))
        assertTrue(Logic.preloadLabelMatches("Dub Indonesia", "Dub Indonesia"))
        assertFalse(Logic.preloadLabelMatches("Dub Indonesia", "Original Audio"))
        assertFalse(Logic.preloadStale(0L))
        assertFalse(Logic.preloadStale(Logic.PRELOAD_MAX_AGE_MS))
        assertTrue(Logic.preloadStale(Logic.PRELOAD_MAX_AGE_MS + 1))
    }

    @Test fun fokusAwalMenuSubtitleTepatPilihanAktif() {
        assertEquals(1, Logic.subtitleFocusChild(-1))
        assertEquals(2, Logic.subtitleFocusChild(0))
        assertEquals(4, Logic.subtitleFocusChild(2))
    }

    @Test fun lebarModalDibatasiDiTv() {
        assertEquals(312, Logic.modalWidthDp(360))
        assertEquals(560, Logic.modalWidthDp(1920))
        assertEquals(200, Logic.modalWidthDp(200))
    }

    @Test fun tinggiModalSubtitleDibatasiLayar() {
        // Pilihan sedikit: tinggi secukupnya, bukan sepenuh layar.
        assertEquals(96 + 2 * 56, Logic.subtitleDialogHeightDp(2, 1080))
        // Caption banyak di layar pendek: dibatasi layar-64.
        assertEquals(360 - 64, Logic.subtitleDialogHeightDp(30, 360))
        assertEquals(200, Logic.subtitleDialogHeightDp(30, 200))
    }

    @Test fun barisChatServerDibatasi() {
        val line = Logic.capChatLine("n".repeat(50), "x".repeat(900), false)
        assertEquals(32 + 2 + 500, line.length)
        assertEquals(500, Logic.capChatLine("", "y".repeat(900), true).length)
        assertEquals("A: halo", Logic.capChatLine(" A ", " halo ", false))
    }

    @Test fun posisiSyncHostDiClamp() {
        assertEquals(0.0, Logic.clampSyncPositionSec(-5.0), 0.0)
        assertEquals(0.0, Logic.clampSyncPositionSec(Double.NaN), 0.0)
        assertEquals(120.0, Logic.clampSyncPositionSec(120.0), 0.0)
        assertEquals(86_400.0, Logic.clampSyncPositionSec(1e9), 0.0)
    }

    @Test fun gabungKatalogIndeksSemantikSama() {
        fun item(title: String, year: String, provider: String, path: String) =
            CatalogItem(path, title, "movie", "", year, "", "", path, provider)
        val merged = Logic.mergeCatalog(
            listOf(
                listOf(
                    item("Film A", "2020", Logic.FILM_PROVIDER, "a1"),
                    item("Film A", "", Logic.FILM_PROVIDER, "a2"),
                    item("Film A", "2021", Logic.FILM_PROVIDER, "a3"),
                    item("Video", "", "xvideos", "x1"),
                    item("Video", "", "xvideos", "x2"),
                    item("Video", "", "xnxx", "x1"),
                    item("Video", "", "xvideos", "x1"),
                ),
            ),
        )
        // Film A: tahun kosong duplikat, 2021 beda tahun tampil;
        // dewasa hanya identitas sama yang dedupe.
        assertEquals(
            listOf("a1", "a3", "x1", "x2", "x1"),
            merged.map { it.detailPath },
        )
    }

    @Test fun kataCariDibatasiSatuBaris() {
        assertEquals("film bagus", Logic.cleanSearchQuery("  film\n\t bagus  "))
        assertEquals(100, Logic.cleanSearchQuery("x".repeat(300)).length)
    }

    @Test fun modeTvRelSampingModeHpBarBawah() {
        // Otomatis mengikuti deteksi leanback.
        assertEquals(true, Logic.tvMode("auto", detectedTv = true))
        assertEquals(false, Logic.tvMode("auto", detectedTv = false))
        // Pilihan manual menang dua arah.
        assertEquals(true, Logic.tvMode("tv", detectedTv = false))
        assertEquals(false, Logic.tvMode("hp", detectedTv = true))
        // Nilai rusak kembali Otomatis.
        assertEquals(true, Logic.tvMode("aneh", detectedTv = true))
        assertEquals("side", Logic.navPlacement(tv = true))
        assertEquals("bottom", Logic.navPlacement(tv = false))
        assertEquals("tv", Logic.nextNavPref("auto"))
        assertEquals("hp", Logic.nextNavPref("tv"))
        assertEquals("auto", Logic.nextNavPref("hp"))
        assertEquals(
            "Tampilan: Otomatis (TV, rel samping)",
            Logic.navModeLabel("auto", detectedTv = true)
        )
        assertEquals(
            "Tampilan: HP (bar bawah)",
            Logic.navModeLabel("hp", detectedTv = true)
        )
        assertEquals("auto", Logic.sanitizeNavPref(null))
        assertEquals("tv", Logic.sanitizeNavPref("tv"))
        // Fokus rel: item aktif dikenal, tak dikenal Beranda.
        assertEquals(4, Logic.navIndex("anda"))
        assertEquals(0, Logic.navIndex("player"))
    }

    @Test fun gridTvLebihBanyakPosterHpTetapEmpat() {
        assertEquals(4, Logic.catalogSpan(tv = false, widthDp = 1920))
        assertEquals(8, Logic.catalogSpan(tv = true, widthDp = 960))
        assertEquals(10, Logic.catalogSpan(tv = true, widthDp = 1440))
        assertEquals(6, Logic.catalogSpan(tv = true, widthDp = 800))
        // Thumbnail dewasa TV 2-3 per baris, HP penuh.
        assertEquals(3, Logic.wideSpanSize(tv = true, span = 8))
        assertEquals(4, Logic.wideSpanSize(tv = true, span = 10))
        assertEquals(4, Logic.wideSpanSize(tv = false, span = 4))
        assertEquals(138, Logic.posterHeightDp(false, 400, 4))
        assertEquals(123, Logic.posterHeightDp(false, 360, 4))
        assertEquals(159, Logic.posterHeightDp(true, 960, 8))
    }

    @Test fun decodePosterIkutLebarKartu() {
        // TV 960dp 8 kolom: kartu 106dp, decode 106x159dp
        // (pemanggil mengubah ke px: bitmap pas piksel kartu,
        // bukan 2x piksel/memori 4x seperti dulu).
        assertEquals(
            106 to 159,
            Logic.posterDecodeDp(wide = false, tv = true, 960, 8),
        )
        // HP 360dp 4 kolom: kartu 82dp, decode 82x123dp.
        assertEquals(
            82 to 123,
            Logic.posterDecodeDp(wide = false, tv = false, 360, 4),
        )
        // Thumbnail lebar TV 3 kolom kartu, dibatasi 240x135dp.
        assertEquals(
            240 to 135,
            Logic.posterDecodeDp(wide = true, tv = true, 960, 8),
        )
        // Layar sangat kecil/lebar tidak menghasilkan nol/raksasa.
        assertEquals(
            80 to 120,
            Logic.posterDecodeDp(wide = false, tv = false, 240, 4),
        )
        assertEquals(
            160 to 240,
            Logic.posterDecodeDp(wide = false, tv = true, 1920, 4),
        )
    }

    @Test fun dpadPertamaMembangunkanKontrolPlayer() {
        for (key in listOf("ok", "up", "down", "left", "right")) {
            assertEquals(true, Logic.wakeController("player", false, false, key))
        }
        // Kontrol sudah tampil: tekanan bekerja normal.
        assertEquals(false, Logic.wakeController("player", true, false, "ok"))
        // Lembar terbuka / layar lain / tombol lain: tidak bangun.
        assertEquals(false, Logic.wakeController("player", false, true, "ok"))
        assertEquals(false, Logic.wakeController("catalog", false, false, "ok"))
        assertEquals(false, Logic.wakeController("player", false, false, "back"))
    }

    @Test fun panelEpisodeDpadKananKiri() {
        // Pemilik 2027-01-01: kanan memunculkan panel episode,
        // kiri menutupnya. Kontrol sembunyi (nonton biasa)
        // atau fokus tepi kanan membuka; navigasi kanan
        // antar-ikon/seek bar tidak dirampas.
        fun action(
            panel: Boolean = false,
            sheet: Boolean = false,
            key: String = "right",
            visible: Boolean = false,
            edge: Boolean = false
        ): String = Logic.episodePanelKeyAction(
            panel,
            sheet,
            key,
            visible,
            edge
        )
        assertEquals("open", action())
        assertEquals("open", action(visible = true, edge = true))
        assertEquals("", action(visible = true, edge = false))
        assertEquals("", action(sheet = true))
        assertEquals("", action(key = "up"))
        assertEquals("close", action(panel = true, key = "left"))
        assertEquals("", action(panel = true, key = "right"))
        assertEquals("", action(panel = true, key = "down"))
        // Grup panel memuat episode kini (AoT S1 E25 grup 1,
        // episode 230 grup terakhir), baris kini bertanda.
        val eps = (1..230).map { Episode(1, it, "") }
        assertEquals(0, Logic.episodePanelGroupIndex(eps, Episode(1, 25, "")))
        assertEquals(4, Logic.episodePanelGroupIndex(eps, Episode(1, 230, "")))
        assertEquals(0, Logic.episodePanelGroupIndex(eps, null))
        assertEquals(0, Logic.episodePanelGroupIndex(eps, Episode(9, 9, "")))
        assertEquals(
            "S1 E25 · Sedang diputar",
            Logic.episodeRowLabel(Episode(1, 25, ""), Episode(1, 25, ""))
        )
        assertEquals(
            "S1 E26",
            Logic.episodeRowLabel(Episode(1, 26, "S1 E26"), Episode(1, 25, ""))
        )
        assertEquals(
            "Film",
            Logic.episodeRowLabel(Episode(0, 0, "Film"), null)
        )
    }

    @Test fun kontrolPlayerGambarSendiriWaktuSeekAutoHide() {
        // Pemilik 2026-12-30 15:54: kontrol bawaan ExoPlayer
        // jelek; kontrol gambar sendiri ala YouTube: waktu
        // rapi, seek bar merah, auto-hide hanya saat memutar.
        assertEquals("0:00", Logic.formatPlayerTime(0))
        assertEquals("0:07", Logic.formatPlayerTime(7_400))
        assertEquals("12:34", Logic.formatPlayerTime(754_000))
        assertEquals("1:02:03", Logic.formatPlayerTime(3_723_000))
        // Durasi belum diketahui (TIME_UNSET/negatif): 0:00,
        // label waktu tanpa "/ 0:00" menyesatkan.
        assertEquals("0:00", Logic.formatPlayerTime(-9_223_372_036_854_775_807L))
        assertEquals("12:34 / 45:00", Logic.playerTimeLabel(754_000, 2_700_000))
        assertEquals("12:34", Logic.playerTimeLabel(754_000, 0))
        assertEquals("12:34", Logic.playerTimeLabel(754_000, -1))
        // Seek bar 0..1000: posisi <-> progres dibatasi tepi.
        assertEquals(0, Logic.seekProgress(0, 2_700_000))
        assertEquals(500, Logic.seekProgress(1_350_000, 2_700_000))
        assertEquals(1000, Logic.seekProgress(9_999_000, 2_700_000))
        assertEquals(0, Logic.seekProgress(1_000, 0))
        assertEquals(1_350_000L, Logic.seekPositionMs(500, 2_700_000))
        assertEquals(2_700_000L, Logic.seekPositionMs(5_000, 2_700_000))
        assertEquals(0L, Logic.seekPositionMs(-5, 2_700_000))
        assertEquals(0L, Logic.seekPositionMs(500, 0))
        // Lompat 10 detik dibatasi awal/akhir film.
        assertEquals(0L, Logic.skipPositionMs(5_000, -10_000, 2_700_000))
        assertEquals(25_000L, Logic.skipPositionMs(15_000, 10_000, 2_700_000))
        assertEquals(
            2_700_000L,
            Logic.skipPositionMs(2_695_000, 10_000, 2_700_000)
        )
        // Auto-hide: hanya memutar + tanpa lembar + tidak
        // sedang menggeser seek; pause kontrol tetap tampil.
        assertTrue(Logic.shouldAutoHideControls(true, false, false))
        assertFalse(Logic.shouldAutoHideControls(false, false, false))
        assertFalse(Logic.shouldAutoHideControls(true, true, false))
        assertFalse(Logic.shouldAutoHideControls(true, false, true))
    }

    @Test fun kodeRoomDinormalisasiPersisServer() {
        // Huruf kecil/besar dan spasi tepi = room yang sama.
        assertEquals("WEGEFG3", Logic.normalizeRoomCode("  wegefg3 "))
        assertEquals("WEGEFG3", Logic.normalizeRoomCode("WEGEFG3"))
        assertEquals("ABC-123", Logic.normalizeRoomCode("abc-123"))
        // Karakter yang dibuang server tidak tampil seolah
        // bagian kode: '_' dan tanda lain hilang, potong 12.
        assertEquals("ABCDEF", Logic.normalizeRoomCode("abc_def"))
        assertEquals("ABCDEFGHIJKL", Logic.normalizeRoomCode("abcdefghijklmnop"))
        assertEquals(true, Logic.validRoomCode("WEGEFG3"))
        assertEquals(false, Logic.validRoomCode("abc_def"))
        assertEquals(false, Logic.validRoomCode("ABCDEFGHIJKLM"))
    }

    @Test fun pilihanResolusiPlayer() {
        fun src(label: String, q: Int, ext: String = "mpd"): PlaySource =
            PlaySource("https://x/$label$q$ext", label, q, "", ext, "server")
        val sources = listOf(
            src("Dub Indonesia", 1080),
            src("Dub Indonesia", 720, "mp4"),
            src("Dub Indonesia", 720),
            src("Dub Indonesia", 480),
            src("Original", 2160),
            src("Original", 360)
        )
        // Menu hanya resolusi dub yang sama + track adaptif:
        // ganti resolusi tidak pernah mengganti dub.
        assertEquals(
            listOf(1080, 720, 480),
            Logic.resolutionChoices(
                sources,
                0,
                listOf(1280 to 720, 854 to 480)
            )
        )
        assertEquals(
            listOf(1080, 720, 480, 240),
            Logic.resolutionChoices(sources, 0, listOf(426 to 240))
        )
        val picked = Logic.pickSourceForResolution(sources, 0, 720)
        assertEquals("mpd", picked?.ext)
        assertEquals("Dub Indonesia", picked?.label)
        // 360 hanya ada di Original: tidak pindah dub diam-diam.
        assertEquals(null, Logic.pickSourceForResolution(sources, 0, 360))
        assertEquals("Otomatis", Logic.resolutionLabel(0))
        assertEquals("720p", Logic.resolutionLabel(720))
        assertEquals(0, Logic.sanitizeResolutionChoice(99999))
        assertEquals(1280 to 720, Logic.maxVideoSizeForChoice(1920, 1080, 720))
        assertEquals(1920 to 1080, Logic.maxVideoSizeForChoice(1920, 1080, 2160))
        assertEquals(1920 to 1080, Logic.maxVideoSizeForChoice(1920, 1080, 0))
        // Sumber otomatis menghormati cap, tetap dub teratas.
        assertEquals(720, Logic.preferredAutoSource(sources, 720)?.quality)
        assertEquals(480, Logic.preferredAutoSource(sources, 500)?.quality)
        assertEquals(1080, Logic.preferredAutoSource(sources, 0)?.quality)
        val originalOnly = listOf(src("Original", 2160), src("Original", 360))
        assertEquals(360, Logic.preferredAutoSource(originalOnly, 144)?.quality)
        // Glitch artifact video lama TV kotak (pemilik
        // 2026-12-31): ladder 4:3 DASH bebas naik-turun di
        // mode Otomatis membuat decoder STB konfigurasi
        // ulang + surface scaling berubah tiap switch.
        // Sama website: kunci satu track tertinggi yang
        // muat layar, jangan ABR bebas.
        val kotak = listOf(1440 to 1080, 960 to 720, 640 to 480, 480 to 360)
        assertEquals(1080, Logic.autoLockHeight(kotak, 1920, 1080, 0))
        assertEquals(720, Logic.autoLockHeight(kotak, 1280, 720, 0))
        assertEquals(480, Logic.autoLockHeight(kotak, 1280, 720, 480))
        // Pilihan di antara dua nominal ladder dikunci ke
        // nominal terdekat di bawahnya, bukan dibiarkan ABR.
        assertEquals(480, Logic.autoLockHeight(kotak, 1280, 720, 540))
        assertEquals(360, Logic.autoLockHeight(kotak, 320, 240, 0))
        assertEquals(null, Logic.autoLockHeight(emptyList(), 1920, 1080, 0))
    }

    @Test fun resolusiFilmLayarLebarNominal() {
        // Pemilik 2027-01-02: Hobbit mpd Original 720p,
        // pilihan 480p kadang tidak terganti. Track film
        // 2.39:1 tingginya bukan nominalnya: 720p = 1280x536,
        // 480p = 854x356. Mencocokkan height == pilihan tidak
        // pernah ketemu, kunci gagal, pindah sumber diam.
        val lebar = listOf(
            1920 to 800,
            1280 to 536,
            854 to 356,
            640 to 268
        )
        assertEquals(1080, Logic.nominalQuality(1920, 800))
        assertEquals(720, Logic.nominalQuality(1280, 536))
        assertEquals(480, Logic.nominalQuality(854, 356))
        assertEquals(360, Logic.nominalQuality(640, 268))
        assertEquals(720, Logic.nominalQuality(1278, 536))
        assertEquals(480, Logic.nominalQuality(640, 480))
        assertEquals(0, Logic.nominalQuality(0, 720))
        // Pilihan nominal mengunci tinggi piksel sebenarnya.
        assertEquals(356, Logic.trackHeightForChoice(lebar, 480))
        assertEquals(536, Logic.trackHeightForChoice(lebar, 720))
        assertEquals(800, Logic.trackHeightForChoice(lebar, 1080))
        // Di antara nominal: terdekat di bawah; di bawah
        // semua: terkecil yang ada, tetap terganti.
        assertEquals(356, Logic.trackHeightForChoice(lebar, 540))
        assertEquals(268, Logic.trackHeightForChoice(lebar, 240))
        // Track tunggal beda nominal: null supaya pemanggil
        // pindah sumber, bukan mengunci track yang sama.
        assertEquals(
            null,
            Logic.trackHeightForChoice(listOf(1280 to 536), 480)
        )
        assertEquals(
            536,
            Logic.trackHeightForChoice(listOf(1280 to 536), 720)
        )
        assertEquals(null, Logic.trackHeightForChoice(lebar, 0))
        assertEquals(
            356,
            Logic.autoLockHeight(lebar, 1920, 1080, 480)
        )
        // Menu menawarkan nominal, bukan 800/536/356/268.
        fun src(label: String, q: Int): PlaySource =
            PlaySource("https://x/$label$q", label, q, "", "mpd", "server")
        assertEquals(
            listOf(1080, 720, 480, 360),
            Logic.resolutionChoices(
                listOf(src("Original Audio", 720)),
                0,
                lebar
            )
        )
        // Cap 480p harus memuat lebar 854 track-nya sendiri.
        assertEquals(
            854 to 480,
            Logic.maxVideoSizeForChoice(1920, 1080, 480)
        )
    }

    @Test fun volumeTambahanGainAman() {
        assertEquals(100, Logic.sanitizeVolumePercent(50))
        assertEquals(200, Logic.sanitizeVolumePercent(200))
        assertEquals(300, Logic.sanitizeVolumePercent(300))
        assertEquals(300, Logic.sanitizeVolumePercent(400))
        assertEquals(0, Logic.volumeGainMb(100))
        assertEquals(352, Logic.volumeGainMb(150))
        assertEquals(602, Logic.volumeGainMb(200))
        assertEquals(954, Logic.volumeGainMb(300))
    }

    @Test fun tokenPosterHanyaSuksesDanBentukWajar() {
        val current = "token-lama-yang-valid-123456"
        val fresh = "token-baru-yang-valid-654321"
        assertEquals(fresh, Logic.acceptedPosterToken(200, fresh, current))
        assertEquals(fresh, Logic.acceptedPosterToken(204, fresh, current))
        // Error tidak menimpa dan tidak mengosongkan token berlaku.
        assertEquals(current, Logic.acceptedPosterToken(401, fresh, current))
        assertEquals(current, Logic.acceptedPosterToken(500, "", current))
        assertEquals(current, Logic.acceptedPosterToken(200, "", current))
        assertEquals(current, Logic.acceptedPosterToken(200, null, current))
        // Bentuk aneh ditolak: pendek, spasi, kontrol, raksasa.
        assertEquals(current, Logic.acceptedPosterToken(200, "pendek", current))
        assertEquals(
            current,
            Logic.acceptedPosterToken(200, "ada spasi di token ini ya", current)
        )
        assertEquals(
            current,
            Logic.acceptedPosterToken(200, "a".repeat(600), current)
        )
    }

    @Test fun tokenAkunHanyaBentukWajar() {
        assertEquals(
            "abc.DEF-123_~+/=",
            Logic.acceptedAccountToken(" abc.DEF-123_~+/= ")
        )
        assertEquals("", Logic.acceptedAccountToken(""))
        assertEquals("", Logic.acceptedAccountToken(null))
        assertEquals("", Logic.acceptedAccountToken("ada spasi"))
        assertEquals("", Logic.acceptedAccountToken("a".repeat(4097)))
    }

    @Test fun identitasMinimalPlayInfo() {
        // Pratinjau 15 menit pemilik 2027-01-02: identitas
        // penuh dijawab pratinjau, identitas kecil ini
        // (device/gaid/build sama) dijawab penuh.
        val fields = Logic.minimalPlayClientInfo(
            S.PKG, 12345678, "14",
            "0123456789abcdef0123456789abcdef",
            "123e4567-e89b-12d3-a456-426614174000",
            "build-tag"
        )
        assertEquals(
            listOf(
                "package_name", "version_code", "os_version",
                "device_id", "gaid", "X-Client-Build"
            ),
            fields.map { it.first }
        )
        assertEquals(12345678, fields[1].second)
        assertEquals(
            S.PKG + "/12345678 (Linux; U; " +
                "Android 14; en_US; Pixel 8; " +
                "Build/TQ2A.230405.003; Cronet/135.0.7012.3)",
            Logic.minimalPlayUserAgent(
                S.PKG, 12345678, "14",
                "Pixel 8"
            )
        )
    }

    @Test fun providerWebLamaDihapusInisialTampilanHilang() {
        // 0.1.76: MVW dihapus tuntas, inisial MVB/MVW tidak
        // tampil; inisial provider lain tetap.
        assertFalse(Logic.isKnownProvider(Logic.FILM_PROVIDER_OLD))
        assertEquals("", Logic.providerInitial(Logic.FILM_PROVIDER))
        assertEquals("", Logic.providerInitial(Logic.FILM_PROVIDER_OLD))
        assertEquals("XVD", Logic.providerInitial("xvideos"))
        assertEquals("NX", Logic.providerInitial("xnxx"))
        assertEquals("PNH", Logic.providerInitial("pornhub"))
        assertEquals("R34", Logic.providerInitial("rule34video"))
        assertEquals("CSM", Logic.providerInitial("custom"))
        // Log internal tetap enum aman MVB, bukan tampilan.
        assertEquals("MVB", Logic.providerLogInitial(Logic.FILM_PROVIDER))
        assertEquals(
            "20 judul",
            Logic.catalogStatusLabel(20, false)
        )
        assertEquals(
            "20 judul",
            Logic.catalogStatusLabel(20, false, "genre:1")
        )
        assertEquals(
            "20 judul · XVD/NX/PNH/R34 · Mode Dewasa",
            Logic.catalogStatusLabel(20, true)
        )
    }

    @Test fun riwayatLamaProviderWebAman() {
        // Riwayat lama provider web aman: dinormalisasi ke
        // provider film, episode lanjut tetap terbaca kuncinya.
        val raw = Logic.FILM_PROVIDER_OLD + "\tslug-a\tid-a\tFilm Lama\t" +
            "\t2024\t0\t1\t3\tseries\t0"
        val hist = Logic.decodeHistory(raw)
        assertEquals(1, hist.size)
        assertEquals(Logic.FILM_PROVIDER, hist[0].provider)
        assertEquals(
            Episode(1, 3, ""),
            Logic.decodeHistoryEpisodes(raw)[
                Logic.historyKey(hist[0])
            ]
        )
        assertEquals(
            Logic.FILM_PROVIDER,
            Logic.knownProviderOr(Logic.FILM_PROVIDER_OLD, "xvideos")
        )
        assertEquals(
            Logic.FILM_PROVIDER,
            Logic.normalizeProvider(Logic.FILM_PROVIDER_OLD)
        )
        // Tombol sumber provider film tidak kosong: dub+resolusi.
        assertEquals(
            listOf("Dub Indonesia · 720p"),
            Logic.sourceButtonLabels(
                listOf(
                    PlaySource(
                        url = "/api/stream/x",
                        label = "Dub Indonesia",
                        quality = 720,
                        codec = "",
                        ext = "mpd",
                        origin = "server",
                        provider = Logic.FILM_PROVIDER
                    )
                )
            )
        )
    }

    @Test fun providerPathAllowlistDanEncode() {
        assertEquals(Logic.FILM_PROVIDER, Logic.providerPathSegment(Logic.FILM_PROVIDER))
        assertEquals(null, Logic.providerPathSegment(Logic.FILM_PROVIDER_OLD))
        assertEquals("custom", Logic.providerPathSegment("custom"))
        // Id asing / traversal / segmen sisipan ditolak mentah.
        assertEquals(null, Logic.providerPathSegment("asing"))
        assertEquals(null, Logic.providerPathSegment("../" + Logic.FILM_PROVIDER))
        assertEquals(null, Logic.providerPathSegment(Logic.FILM_PROVIDER + "/sections"))
        assertEquals(null, Logic.providerPathSegment(Logic.FILM_PROVIDER + "?adult=1"))
        assertEquals(null, Logic.providerPathSegment(""))
        assertEquals("xnxx", Logic.knownProviderOr("xnxx", Logic.FILM_PROVIDER))
        assertEquals(Logic.FILM_PROVIDER, Logic.knownProviderOr("asing", Logic.FILM_PROVIDER))
    }

    @Test fun urlMediaServerAllowlistHttpsProksiSendiri() {
        val stream = S.E_STREAM + "abc123_-XYZ"
        assertTrue(Logic.isAllowedServerMediaUrl(stream))
        assertTrue(Logic.isAllowedServerMediaUrl(Logic.SERVER_BASE + stream))
        assertEquals(stream, Logic.serverMediaPath(Logic.SERVER_BASE + stream))
        assertTrue(Logic.isProxyStreamPath(stream))
        // Asing, http, protocol-relative, userinfo, skema lain.
        assertFalse(Logic.isAllowedServerMediaUrl("https://asing.example/x.mp4"))
        assertFalse(
            Logic.isAllowedServerMediaUrl(
                Logic.SERVER_BASE.replaceFirst("https://", "http://") + stream
            )
        )
        assertFalse(Logic.isAllowedServerMediaUrl("//asing.example/x.mp4"))
        assertFalse(
            Logic.isAllowedServerMediaUrl(
                "https://pengguna@asing.example/x.mp4"
            )
        )
        assertFalse(Logic.isAllowedServerMediaUrl("data:video/mp4;base64,AAAA"))
        assertFalse(Logic.isAllowedServerMediaUrl("file:///sdcard/x.mp4"))
        assertFalse(Logic.isAllowedServerMediaUrl("/path/lain"))
        assertFalse(Logic.isAllowedServerMediaUrl(""))
        assertFalse(Logic.isProxyStreamPath(stream + "/segmen"))
        assertFalse(Logic.isProxyStreamPath(stream + "?x=1"))
    }

    @Test fun chatBatas500DanJedaKirim() {
        assertEquals(500, Logic.cleanChatInput("a".repeat(900)).length)
        assertTrue(Logic.chatSendAllowed(0L, 10_000L))
        assertFalse(Logic.chatSendAllowed(10_000L, 10_100L))
        assertTrue(
            Logic.chatSendAllowed(
                10_000L,
                10_000L + Logic.CHAT_MIN_INTERVAL_MS
            )
        )
    }

    @Test fun kunciIntiSyncTidakDitimpahDataTambahan() {
        assertTrue(Logic.isSyncCoreKey("type"))
        assertTrue(Logic.isSyncCoreKey("action"))
        assertFalse(Logic.isSyncCoreKey("position"))
        assertFalse(Logic.isSyncCoreKey("url"))
        assertFalse(Logic.isSyncCoreKey("meta"))
    }

    @Test fun identitasTerbuktiFormatSama() {
        // Regresi 0.1.31: GAID/x-client-build acak per
        // instalasi membuat sumber kosong semua judul di
        // perangkat pemilik. Nilai terbukti di S wajib
        // berbentuk sama persis yang diterima upstream.
        assertTrue(Logic.isValidGaid(S.GAID))
        assertEquals(36, S.GAID.length)
        assertTrue(Logic.isValidClientBuild(S.CLIENT_BUILD))
        assertEquals(52, S.CLIENT_BUILD.length)
        assertFalse(Logic.isValidGaid(""))
        assertFalse(Logic.isValidGaid("bukan-uuid"))
        assertFalse(Logic.isValidClientBuild(""))
        assertFalse(Logic.isValidClientBuild("123.abc"))
    }

    @Test fun gerbangTokenKosongTidakMengirim() {
        // Token kosong selamanya: tunggu sampai batas lalu
        // kosong, pemanggil wajib tidak mengirim request.
        var now = 0L
        var sleeps = 0
        val empty = Logic.awaitRoomToken(
            read = { "" },
            nowMs = { now },
            sleepMs = {
                sleeps++
                now += it
            },
            waitMs = 1000L,
            pollMs = 100L
        )
        assertEquals("", empty)
        assertTrue(sleeps in 1..11)
        // Token terbit di tengah tunggu: langsung dipakai.
        now = 0L
        var reads = 0
        val token = Logic.awaitRoomToken(
            read = {
                reads++
                if (reads >= 3) "token-room" else ""
            },
            nowMs = { now },
            sleepMs = { now += it },
            waitMs = 1000L,
            pollMs = 100L
        )
        assertEquals("token-room", token)
        // Token sudah ada: tanpa menunggu sama sekali.
        var slept = false
        val ready = Logic.awaitRoomToken(
            read = { "token-room" },
            nowMs = { 0L },
            sleepMs = { slept = true },
            waitMs = 1000L,
            pollMs = 100L
        )
        assertEquals("token-room", ready)
        assertFalse(slept)
    }

    @Test fun pencarianNyataAttackOnTitanVarianIndonesianTeratas() {
        // Data nyata server live 2026-12-31: cari "attack on
        // titan" halaman 1-3 TANPA series utama; pelengkap
        // "attack on titan [indonesian]" mengembalikan
        // series [Indonesian] 2013 teratas.
        assertEquals(
            "attack on titan [indonesian]",
            Logic.indonesianSearchQuery("attack on titan")
        )
        assertEquals(
            "",
            Logic.indonesianSearchQuery("attack on titan [indonesian]")
        )
        assertEquals("", Logic.indonesianSearchQuery("film indonesia"))
        fun item(s: String): CatalogItem {
            val f = s.split("|")
            return CatalogItem(
                f[0] + f[2], f[0], f[1], "", f[2], "", f[3],
                "d" + f[0] + f[2], Logic.FILM_PROVIDER
            )
        }
        val server = listOf(
            "Attack on Titan|movie|2015|5.0",
            "Attack on Titan|movie|2023|2.6",
            "Attack on Titan the Movie: The Last Attack|movie|2024|9.2",
            "Attack on Titan: Junior High [English]|series|2015|7.2",
            "Attack on Titan: Chronicle|movie|2020|7.0",
            "Attack on Titan: The Roar of Awakening|movie|2018|8.3",
            "Attack on Titan: Junior High|series|2015|7.2"
        ).map { item(it) }
        val pelengkap = listOf(
            item("Attack on Titan [Indonesian]|series|2013|6.6")
        )
        // Bukti aplikasi upstream pemilik 2026-12-31: yang
        // benar "Attack on Titan S1-S6" 2013 rating 9.1
        // dengan pemilih Indonesian dub, dari pencarian
        // perangkat/mobile; varian [Indonesian] 6.6 adalah
        // subject S4 Indonesian sub yang salah diangkat.
        // Satu kartu, wakilnya S1-S6, tanda Dub Indonesia
        // dari varian terkait tetap menempel.
        val perangkat = listOf(
            item("Attack on Titan S1-S6|series|2013|9.1")
        )
        val ranked = Logic.rankSearchResults(
            Logic.mergeCatalog(listOf(server, pelengkap, perangkat)),
            "attack on titan"
        )
        assertEquals("Attack on Titan S1-S6", ranked[0].title)
        assertEquals("9.1", ranked[0].rating)
        assertEquals("series", ranked[0].type)
        assertEquals("2013", ranked[0].year)
        assertEquals("Dub Indonesia", Logic.cardDubLabel(ranked[0]))
        assertEquals(
            1,
            ranked.count {
                it.type == "series" &&
                    Logic.variantTitleKey(it.title) == "attack on titan"
            }
        )
    }

    // Fixture bug pemilik 2026-12-31 10:10: subject
    // [Indonesian] S4 Indonesian sub + series utama.
    private fun aoTItem(
        id: String,
        title: String,
        type: String = "series",
        year: String = "2013",
        rating: String = "9.0"
    ): CatalogItem = CatalogItem(
        id, title, type, "", year, "", rating, "d$id", Logic.FILM_PROVIDER,
        indonesianDub = Logic.isIndonesianVariant(title)
    )

    private fun aoTS4(): DetailParts = DetailParts(
        aoTItem("5767902122117418256", "Attack on Titan [Indonesian]"),
        "",
        "",
        (1..16).map { Episode(4, it, "S4 E$it") },
        listOf(
            Dub(
                "5767902122117418256",
                "Indonesian sub",
                "d5767902122117418256"
            )
        )
    )

    private fun aoTUtama(): DetailParts = DetailParts(
        aoTItem("utama", "Attack on Titan"),
        "Deskripsi series utama.",
        "Jepang",
        (1..3).flatMap { se ->
            (1..12).map { ep ->
                Episode(
                    se,
                    ep,
                    if (se == 1 && ep == 1) "To You, in 2000 Years" else "S$se E$ep"
                )
            }
        } + (1..16).map { Episode(4, it, "") },
        listOf(
            Dub("utama", "Original Audio", "dutama"),
            Dub("dubid", "Indonesian Dub", "ddubid")
        )
    )

    @Test fun detailGabunganAttackOnTitanS4SajaJadiS1SampaiS4() {
        val s4Saja = aoTS4()
        val utama = aoTUtama()
        assertTrue(Logic.needsVariantMerge(s4Saja.item, s4Saja.episodes, s4Saja.dubs))
        assertFalse(
            Logic.needsVariantMerge(
                aoTItem("film", "Film Sehat", type = "movie", year = "2024"),
                emptyList(),
                listOf(Dub("film", "Original Audio", "dfilm"))
            )
        )
        val merged = Logic.mergedDetailParts(listOf(s4Saja, utama))
        assertEquals(listOf(1, 2, 3, 4), merged.episodes.map { it.se }.distinct())
        assertEquals(1, merged.episodes.first().se)
        assertEquals(1, merged.episodes.first().ep)
        assertEquals("To You, in 2000 Years", merged.episodes.first().name)
        assertEquals(52, merged.episodes.size)
        assertEquals("utama", merged.item.id)
        assertEquals("Attack on Titan", merged.item.title)
        assertEquals("series", merged.item.type)
        assertEquals("Deskripsi series utama.", merged.description)
        assertEquals(
            setOf("5767902122117418256", "utama", "dubid"),
            merged.dubs.map { it.id }.toSet()
        )
        assertTrue(merged.item.indonesianDub)
        assertEquals("Dub Indonesia", Logic.detailDubLabel(merged.item, merged.dubs))
        val subSaja = Logic.mergedDetailParts(
            listOf(
                s4Saja,
                utama.copy(dubs = listOf(Dub("utama", "Original Audio", "dutama")))
            )
        )
        assertFalse(subSaja.item.indonesianDub)
        assertEquals("Sub Indonesia", Logic.detailDubLabel(subSaja.item, subSaja.dubs))
    }

    @Test fun varianJudulSamaDanLabelSubTidakJadiDub() {
        val s4Saja = aoTS4()
        val utama = aoTUtama()
        val merged = Logic.mergedDetailParts(listOf(s4Saja, utama))
        val labelKonflik = Logic.mergeVariantDubs(
            listOf(
                listOf(Dub("x", "Indonesian", "")),
                listOf(Dub("x", "Indonesian sub", "dx"))
            )
        )
        assertEquals(1, labelKonflik.size)
        assertEquals("Indonesian sub", labelKonflik.first().label)
        assertEquals("dx", labelKonflik.first().detailPath)
        assertTrue(Logic.isVariantOf(s4Saja.item, aoTItem("rentang", "Attack on Titan S1-S4")))
        assertTrue(Logic.isVariantOf(s4Saja.item, utama.item))
        assertFalse(
            Logic.isVariantOf(
                s4Saja.item,
                aoTItem("film2015", "Attack on Titan", type = "movie", year = "2015")
            )
        )
        assertFalse(
            Logic.isVariantOf(
                s4Saja.item,
                aoTItem("junior", "Attack on Titan: Junior High", year = "2015")
            )
        )
        val pilihan = Logic.selectVariantMatches(
            merged.item,
            listOf(
                utama.item,
                s4Saja.item,
                aoTItem("rentang", "Attack on Titan S1-S4"),
                aoTItem("film2015", "Attack on Titan", type = "movie", year = "2015")
            ),
            excludeIds = merged.dubs.map { it.id }.toSet() + merged.item.id
        )
        assertEquals(listOf("rentang"), pilihan.map { it.id })
    }

    // STB pemilik 2027-01-01: Dunia Terbalik S16 E1 sumber
    // kosong berulang. Subject per-season series panjang
    // tahunnya tahun season itu, beda dari wakil: penanda
    // season eksplisit (S16 / rentang) boleh beda tahun,
    // remake tanpa penanda tetap ditolak beda tahun.
    @Test fun varianSeasonPanjangBedaTahunBoleh() {
        val wakil = aoTItem(
            "wakil",
            "Dunia Terbalik",
            year = "2017"
        )
        assertTrue(
            Logic.isVariantOf(
                wakil,
                aoTItem("s16", "Dunia Terbalik S16", year = "2023")
            )
        )
        assertTrue(
            Logic.isVariantOf(
                aoTItem("s16b", "Dunia Terbalik S16", year = "2023"),
                wakil
            )
        )
        assertTrue(
            Logic.isVariantOf(
                wakil,
                aoTItem(
                    "rentang16",
                    "Dunia Terbalik S1-S16",
                    year = "2023"
                )
            )
        )
        assertTrue(
            Logic.isVariantOf(
                wakil,
                aoTItem(
                    "season16",
                    "Dunia Terbalik Season 16",
                    year = "2023"
                )
            )
        )
    }

    @Test fun remakeBedaTahunBukanVarian() {
        val wakil = aoTItem(
            "wakil",
            "Dunia Terbalik",
            year = "2017"
        )
        // Remake film/series tanpa penanda season: beda
        // tahun tetap bukan varian (Avengers 2012 vs 1998).
        assertFalse(
            Logic.isVariantOf(
                aoTItem("av2012", "Avengers", "movie", "2012"),
                aoTItem("av1998", "Avengers", "movie", "1998")
            )
        )
        assertFalse(
            Logic.isVariantOf(
                wakil,
                aoTItem("remake", "Dunia Terbalik", year = "2023")
            )
        )
        // Penanda S1 saja bukan bukti series panjang:
        // remake S1 beda tahun tetap ditolak.
        assertFalse(
            Logic.isVariantOf(
                aoTItem("lama", "Judul Lama", year = "2000"),
                aoTItem("baru", "Judul Lama S1", year = "2024")
            )
        )
        // Film berpenanda season bukan series: tetap tolak.
        assertFalse(
            Logic.isVariantOf(
                aoTItem("film", "Dunia Terbalik", "movie", "2017"),
                aoTItem(
                    "filmS16",
                    "Dunia Terbalik S16",
                    "movie",
                    "2023"
                )
            )
        )
    }

    // Pemilihan varian sadar season tujuan: subject pemilik
    // S16 tidak terpotong cap oleh varian polos rating
    // tinggi, termasuk di kolam cache 12 dan saat tahun
    // wakil kosong (filter tahun terbanyak). Fallback
    // sumber kosong memakai sampai 12 kandidat.
    @Test fun pilihanVarianSadarSeasonTujuanDanCap12() {
        val wakil = aoTItem(
            "wakil",
            "Dunia Terbalik",
            year = "2017"
        )
        val polos = (1..12).map {
            aoTItem("polos$it", "Dunia Terbalik", year = "2017")
        }
        val s16 = aoTItem(
            "s16",
            "Dunia Terbalik S16",
            year = "2023",
            rating = "5.0"
        )
        val kolam = Logic.selectVariantMatches(
            wakil,
            polos + s16,
            excludeIds = emptySet(),
            max = Logic.MAX_VARIANT_FALLBACK
        )
        assertEquals(12, Logic.MAX_VARIANT_FALLBACK)
        assertTrue(kolam.any { it.id == "s16" })
        val tujuan = Logic.selectVariantMatches(
            wakil,
            polos + s16,
            excludeIds = emptySet(),
            max = 6,
            options = Logic.VariantSelectOptions(
                targetSeason = 16
            )
        )
        assertEquals("s16", tujuan.first().id)
        // Tahun wakil kosong: S16 beda tahun tidak dibuang
        // filter tahun terbanyak.
        val wakilTanpaTahun = aoTItem(
            "wakil2",
            "Dunia Terbalik",
            year = ""
        )
        val tanpaTahun = Logic.selectVariantMatches(
            wakilTanpaTahun,
            polos + s16,
            excludeIds = emptySet(),
            max = 6,
            options = Logic.VariantSelectOptions(
                targetSeason = 16
            )
        )
        assertEquals("s16", tanpaTahun.first().id)
    }

    @Test fun varianTercakupDicobaUlangSaatJalurUtamaKosong() {
        val wakil = aoTItem(
            "wakil",
            "Dunia Terbalik",
            year = "2017"
        )
        val s16 = aoTItem(
            "s16",
            "Dunia Terbalik S16",
            year = "2023",
            rating = "5.0"
        )
        // Subject S16 yang sudah tercakup dub gabungan
        // hanya dicoba ulang fallback bila jalur utama
        // kosong (remap episode), bukan selalu.
        val tercakup = Logic.selectVariantMatches(
            wakil,
            listOf(s16),
            excludeIds = setOf("s16"),
            max = 12,
            options = Logic.VariantSelectOptions(
                targetSeason = 16
            )
        )
        assertTrue(tercakup.isEmpty())
        val cobaUlang = Logic.selectVariantMatches(
            wakil,
            listOf(s16),
            excludeIds = setOf("s16"),
            max = 12,
            options = Logic.VariantSelectOptions(
                targetSeason = 16,
                includeCoveredSeasonMatch = true
            )
        )
        assertEquals(listOf("s16"), cobaUlang.map { it.id })
    }

    // Remap episode varian: subject S16 episode internalnya
    // se=1, minta se=1 ep sama; subject season lain tidak
    // di-remap jadi episode salah season.
    @Test fun remapEpisodeVarianSatuSeason() {
        val internalS1 = (1..10).map { Episode(1, it, "") }
        assertEquals(
            Episode(1, 1, ""),
            Logic.variantEpisode(
                "Dunia Terbalik S16",
                internalS1,
                Episode(16, 1, "")
            )
        )
        // Tepat ada: pakai tepat.
        assertEquals(
            Episode(16, 2, ""),
            Logic.variantEpisode(
                "Dunia Terbalik S16",
                listOf(Episode(16, 1, ""), Episode(16, 2, "")),
                Episode(16, 2, "")
            )
        )
        // Subject S15 bukan pemilik S16: tidak remap.
        assertEquals(
            Episode(16, 1, ""),
            Logic.variantEpisode(
                "Dunia Terbalik S15",
                internalS1,
                Episode(16, 1, "")
            )
        )
        // Judul polos satu season: tidak remap (bisa S1).
        assertEquals(
            Episode(16, 1, ""),
            Logic.variantEpisode(
                "Dunia Terbalik",
                internalS1,
                Episode(16, 1, "")
            )
        )
        // Ep tidak ada di season tunggal: tetap episode
        // tujuan (daftar bisa tidak lengkap).
        assertEquals(
            Episode(16, 99, ""),
            Logic.variantEpisode(
                "Dunia Terbalik S16",
                internalS1,
                Episode(16, 99, "")
            )
        )
        // Film se0/ep0: episode pertama varian.
        assertEquals(
            Episode(1, 1, ""),
            Logic.variantEpisode(
                "Film Apa",
                internalS1,
                Episode(0, 0, "Film")
            )
        )
    }

    // Screenshot pemilik 2027-01-01 10.08: judul nyata
    // "Dunia Terbalik S16-S30" 2017, S16 E1 kosong sebab
    // dub-2-var-0 di v0.1.53. Cap season 20 membuat
    // penanda S30 tidak terbaca, wakil sendiri selalu
    // dibuang fallback, dan rentang relatif tidak
    // di-remap. Ketiganya wajib jalan sekarang.
    @Test fun chunkS16S30PenandaRemapDanFallbackWakil() {
        val wakil = aoTItem(
            "wakil",
            "Dunia Terbalik S16-S30",
            year = "2017"
        )
        assertEquals(16..30, Logic.seasonMarker(wakil.title))
        assertTrue(Logic.titleCoversSeason(wakil.title, 16))
        assertTrue(Logic.titleCoversSeason(wakil.title, 30))
        assertFalse(Logic.titleCoversSeason(wakil.title, 15))
        assertEquals(15, Logic.seasonRangeSpan(wakil.title))
        // Beda tahun chunk rentang panjang tetap varian.
        assertTrue(
            Logic.isVariantOf(
                aoTItem("polos", "Dunia Terbalik", year = "2017"),
                aoTItem(
                    "chunk",
                    "Dunia Terbalik S16-S30",
                    year = "2023"
                )
            )
        )
        // Wakil sendiri tercakup dicoba ulang fallback
        // saat jalur utama kosong, bukan var-0.
        val cobaUlang = Logic.selectVariantMatches(
            wakil,
            listOf(wakil),
            excludeIds = setOf("wakil"),
            max = 12,
            options = Logic.VariantSelectOptions(
                targetSeason = 16,
                includeCoveredSeasonMatch = true
            )
        )
        assertEquals(listOf("wakil"), cobaUlang.map { it.id })
        // Tanpa ownEmpty wakil sendiri tetap tidak dobel.
        val biasa = Logic.selectVariantMatches(
            wakil,
            listOf(wakil),
            excludeIds = emptySet(),
            max = 12,
            options = Logic.VariantSelectOptions(
                targetSeason = 16
            )
        )
        assertTrue(biasa.isEmpty())
    }

    @Test fun chunkS16S30RemapEpisodeRelatif() {
        val wakil = aoTItem(
            "wakil",
            "Dunia Terbalik S16-S30",
            year = "2017"
        )
        // Daftar episode relatif 1..15: S16 E1 -> se=1,
        // S30 E2 -> se=15.
        val relatif = (1..15).flatMap { se ->
            (1..3).map { ep -> Episode(se, ep, "") }
        }
        assertEquals(
            Episode(1, 1, ""),
            Logic.variantEpisode(
                wakil.title,
                relatif,
                Episode(16, 1, "")
            )
        )
        assertEquals(
            Episode(15, 2, ""),
            Logic.variantEpisode(
                wakil.title,
                relatif,
                Episode(30, 2, "")
            )
        )
        // Daftar absolut 16..30: tepat, tidak di-remap.
        val absolut = (16..30).flatMap { se ->
            (1..3).map { ep -> Episode(se, ep, "") }
        }
        assertEquals(
            Episode(16, 1, ""),
            Logic.variantEpisode(
                wakil.title,
                absolut,
                Episode(16, 1, "")
            )
        )
        // Daftar rata satu season ep global: tidak remap
        // (episode awal series bukan S16 E1).
        val rata = (1..500).map { Episode(1, it, "") }
        assertEquals(
            Episode(16, 1, ""),
            Logic.variantEpisode(
                wakil.title,
                rata,
                Episode(16, 1, "")
            )
        )
    }

    @Test fun chunkS16S30NomorInternalCadangan() {
        val wakil = aoTItem(
            "wakil",
            "Dunia Terbalik S16-S30",
            year = "2017"
        )
        // Nomor internal cadangan jalur utama kosong.
        assertEquals(1, Logic.titleRemapSeason(wakil.title, 16))
        assertEquals(15, Logic.titleRemapSeason(wakil.title, 30))
        assertEquals(
            null,
            Logic.titleRemapSeason(wakil.title, 15)
        )
        assertEquals(
            1,
            Logic.titleRemapSeason("Dunia Terbalik S16", 16)
        )
        assertEquals(
            null,
            Logic.titleRemapSeason("Attack on Titan S1-S6", 4)
        )
        assertEquals(
            null,
            Logic.titleRemapSeason("Dunia Terbalik", 16)
        )
    }

    // Log pemilik 2027-01-01 v0.1.54: S16 E1 kosong
    // dub-2-var-0-pi0-rs9-dt8-h58. Kata cari varian
    // mempertahankan "S16-S30" sehingga subject polos/
    // chunk tidak pernah masuk kandidat (var-0), tag
    // season hilang, remap tidak jalan, dan stream
    // resource/detector berlabel relatif tersaring
    // episodeMatches. Keempatnya wajib tertutup.
    @Test fun kataCariVarianBuangPenandaChunk() {
        assertEquals(
            "Dunia Terbalik",
            Logic.variantSearchTitle("Dunia Terbalik S16-S30")
        )
        assertEquals(
            "Attack on Titan",
            Logic.variantSearchTitle("Attack on Titan S1-S6")
        )
        assertEquals(
            "Dunia Terbalik",
            Logic.variantSearchTitle("Dunia Terbalik S16")
        )
        assertEquals(
            "Dunia Terbalik",
            Logic.variantSearchTitle("Dunia Terbalik Season 16")
        )
        // Tanpa penanda: utuh, bukan dipotong membabi buta.
        assertEquals(
            "Dunia Terbalik",
            Logic.variantSearchTitle("Dunia Terbalik")
        )
        assertEquals(
            "Film 2017",
            Logic.variantSearchTitle("Film 2017")
        )
    }

    @Test fun labelEpisodeRelatifChunkDiterimaDuaArah() {
        val chunkDub = Dub(
            "chunk",
            "Indonesian Dub",
            "dchunk",
            seasonFrom = 16,
            seasonTo = 30
        )
        // Jalur utama minta absolut S16: label relatif
        // S1E1 subject chunk adalah episode itu.
        val alt = Logic.chunkAltSeason(
            chunkDub,
            "chunk",
            "Dunia Terbalik S16-S30",
            16
        )
        assertEquals(1, alt)
        assertTrue(Logic.episodeMatchesAlt("S01E01", 16, 1, alt))
        assertTrue(Logic.episodeMatchesAlt("S16E01", 16, 1, alt))
        // Season relatif lain tetap ditolak.
        assertFalse(Logic.episodeMatchesAlt("S02E01", 16, 1, alt))
        assertFalse(Logic.episodeMatchesAlt("S17E01", 16, 1, alt))
        assertFalse(Logic.episodeMatchesAlt("S01E02", 16, 1, alt))
        // Retry minta relatif se=1: label absolut S16E1
        // juga episode itu, S1E2/S17E1 bukan.
        assertTrue(Logic.episodeMatchesAlt("S16E01", 1, 1, 16))
        assertFalse(Logic.episodeMatchesAlt("S16E02", 1, 1, 16))
        // Dub polos tanpa tag bukan wakil: tidak ditebak
        // (S1E1-nya bisa season 1 sungguhan).
        val polos = Dub("polos", "Original Audio", "dpolos")
        assertEquals(
            0,
            Logic.chunkAltSeason(
                polos,
                "chunk",
                "Dunia Terbalik S16-S30",
                16
            )
        )
        assertFalse(Logic.episodeMatchesAlt("S01E01", 16, 1, 0))
        // Wakil sendiri berjudul chunk tanpa tag dub:
        // penanda judul cukup.
        assertEquals(
            1,
            Logic.chunkAltSeason(
                Dub("chunk", "Original Audio", "dchunk"),
                "chunk",
                "Dunia Terbalik S16-S30",
                16
            )
        )
        // Rentang mulai S1 nomornya absolut: tanpa alt.
        assertEquals(
            0,
            Logic.chunkAltSeason(
                Dub(
                    "aot",
                    "Original Audio",
                    "daot",
                    seasonFrom = 1,
                    seasonTo = 6
                ),
                "aot",
                "Attack on Titan S1-S6",
                4
            )
        )
    }

    @Test fun chunkRelatifTidakLengkapTetapRemap() {
        // Daftar relatif chunk belum lengkap (1..10 dari
        // S16-S30): S16 tetap se=1, bukan menuntut 1..15
        // persis. Rata satu season tetap ditolak.
        val sebagian = (1..10).flatMap { se ->
            (1..3).map { ep -> Episode(se, ep, "") }
        }
        assertEquals(
            Episode(1, 1, ""),
            Logic.variantEpisode(
                "Dunia Terbalik S16-S30",
                sebagian,
                Episode(16, 1, "")
            )
        )
        val rata = (1..500).map { Episode(1, it, "") }
        assertEquals(
            Episode(16, 1, ""),
            Logic.variantEpisode(
                "Dunia Terbalik S16-S30",
                rata,
                Episode(16, 1, "")
            )
        )
    }

    @Test fun mergeDubsPertahankanTagSeason() {
        val server = listOf(
            Dub("chunk", "Indonesian Dub", "dchunk")
        )
        val device = listOf(
            Dub(
                "chunk",
                "Indonesian Dub",
                "",
                seasonFrom = 16,
                seasonTo = 30
            )
        )
        val merged = Logic.mergeDubs(server, device)
        assertEquals(1, merged.size)
        assertEquals(16, merged[0].seasonFrom)
        assertEquals(30, merged[0].seasonTo)
        assertEquals("dchunk", merged[0].detailPath)
    }

    // Dub gabungan ditag penanda season varian pemiliknya
    // supaya retry nomor internal hanya ke chunk itu.
    @Test fun dubGabunganDitagaSeasonChunk() {
        val chunk = DetailParts(
            aoTItem(
                "chunk",
                "Dunia Terbalik S16-S30",
                year = "2017"
            ),
            "",
            "",
            (16..30).map { Episode(it, 1, "") },
            listOf(Dub("chunk", "Indonesian Dub", "dchunk"))
        )
        val polos = DetailParts(
            aoTItem("polos", "Dunia Terbalik", year = "2017"),
            "",
            "",
            listOf(Episode(1, 1, "")),
            listOf(Dub("polos", "Original Audio", "dpolos"))
        )
        val merged = Logic.mergedDetailParts(listOf(chunk, polos))
        val dubChunk = merged.dubs.first { it.id == "chunk" }
        assertEquals(16, dubChunk.seasonFrom)
        assertEquals(30, dubChunk.seasonTo)
        assertEquals(1, Logic.dubRemapSeason(dubChunk, 16))
        val dubPolos = merged.dubs.first { it.id == "polos" }
        assertEquals(0, dubPolos.seasonFrom)
        assertEquals(null, Logic.dubRemapSeason(dubPolos, 16))
    }

    // Sebab sumber kosong hanya hitungan dub/varian,
    // lolos whitelist log klien apa adanya.
    @Test fun sebabSumberKosongHitunganSaja() {
        assertEquals(
            "dub-3-var-0",
            Logic.clientLogSumberKosongSebab(3, 0)
        )
        assertEquals(
            "dub-0-var-12",
            Logic.clientLogSumberKosongSebab(-1, 99)
        )
        val e = Logic.clientLogEvent(
            ClientLogEvent(
                0,
                "sumber",
                status = "kosong",
                provider = Logic.FILM_PROVIDER,
                se = 16,
                ep = 1,
                sebab = Logic.clientLogSumberKosongSebab(3, 0)
            )
        )
        assertEquals("dub-3-var-0", e?.sebab)
        // Diag tahap: angka saja, <=30 char whitelist
        // server, lolos whitelist klien apa adanya.
        val diag = Logic.clientLogSumberKosongDiag(
            2,
            3,
            SourceDiag(playInfo = 0, resource = 5, h5 = 12)
        )
        assertEquals("dub-2-var-3-pi0-rs5-dt0-h59", diag)
        assertTrue(diag.length <= 30)
        val e2 = Logic.clientLogEvent(
            ClientLogEvent(
                0,
                "sumber",
                status = "kosong",
                provider = Logic.FILM_PROVIDER,
                se = 16,
                ep = 1,
                sebab = diag
            )
        )
        assertEquals(diag, e2?.sebab)
    }

    @Test fun detailWakilS1S6BukanVarianIndonesian66() {
        fun item(id: String, title: String, rating: String) = CatalogItem(
            id,
            title,
            "series",
            "",
            "2013",
            "",
            rating,
            "d$id",
            Logic.FILM_PROVIDER,
            indonesianDub = Logic.isIndonesianVariant(title)
        )
        val s4Saja = DetailParts(
            item(
                "5767902122117418256",
                "Attack on Titan [Indonesian]",
                "6.6"
            ),
            "",
            "",
            (1..16).map { Episode(4, it, "S4 E$it") },
            listOf(
                Dub(
                    "5767902122117418256",
                    "Indonesian sub",
                    "d5767902122117418256"
                )
            )
        )
        val utama = DetailParts(
            item("utama", "Attack on Titan", "9.0"),
            "Deskripsi series utama.",
            "Jepang",
            (1..4).flatMap { se ->
                (1..13).map { ep -> Episode(se, ep, "S$se E$ep") }
            },
            listOf(Dub("utama", "Original Audio", "dutama"))
        )
        // Subject benar menurut aplikasi upstream pemilik:
        // "Attack on Titan S1-S6" 2013 rating 9.1, pemilih
        // Indonesian dub, episode 01 dst (rata satu
        // season). Wakil detail harus subject itu, bukan
        // varian [Indonesian] 6.6 S4 Indonesian sub, dan
        // episode tidak dobel oleh penomoran per-season
        // varian lain.
        val s1s6 = DetailParts(
            item("s1s6", "Attack on Titan S1-S6", "9.1"),
            "Deskripsi S1-S6.",
            "Jepang",
            (1..87).map { Episode(1, it, "Episode $it") },
            listOf(
                Dub("s1s6", "Original Audio", "ds1s6"),
                Dub("dubid", "Indonesian Dub", "ddubid")
            )
        )
        val gabungan = Logic.mergedDetailParts(
            listOf(s4Saja, utama, s1s6)
        )
        assertEquals("s1s6", gabungan.item.id)
        assertEquals("Attack on Titan S1-S6", gabungan.item.title)
        assertEquals("9.1", gabungan.item.rating)
        assertEquals(87, gabungan.episodes.size)
        assertEquals(1, gabungan.episodes.first().se)
        assertEquals(1, gabungan.episodes.first().ep)
        assertTrue(gabungan.item.indonesianDub)
        assertEquals(
            "Dub Indonesia",
            Logic.detailDubLabel(gabungan.item, gabungan.dubs)
        )
        assertEquals(
            setOf("5767902122117418256", "utama", "dubid", "s1s6"),
            gabungan.dubs.map { it.id }.toSet()
        )
    }

    @Test fun auditInputLiarDanUrlServer() {
        // Episode upstream angka raksasa tidak crash.
        assertFalse(Logic.episodeMatches("S9999999999E1", 1, 1))
        assertFalse(Logic.episodeMatches("S1E9999999999", 1, 1))
        // Caption "Bahasa X" bukan Indonesia.
        assertFalse(Logic.isIndonesianCaption("Bahasa Arab"))
        assertFalse(Logic.isIndonesianCaption("Bahasa Inggris"))
        assertTrue(Logic.isIndonesianCaption("Bahasa Indonesia"))
        assertTrue(Logic.isIndonesianCaption("Bahasa"))
        // URL media absolut server hanya path API, traversal
        // ter-encode ditolak, normalisasi huruf besar jalan.
        val stream = S.E_STREAM + "abc123"
        assertFalse(
            Logic.isAllowedServerMediaUrl(Logic.SERVER_BASE + "/healthz")
        )
        assertFalse(
            Logic.isAllowedServerMediaUrl(
                Logic.SERVER_BASE + "/api/%2e%2e/healthz"
            )
        )
        assertFalse(Logic.isAllowedServerMediaUrl("/api/%2e%2e/healthz"))
        assertEquals(
            stream,
            Logic.serverMediaPath(
                Logic.SERVER_BASE.uppercase() + stream
            )
        )
        // Mp4 langsung: userinfo/IP privat bentuk lain ditolak.
        val mp4 = PlaySource(
            "https://cdn.example.com/a.mp4",
            "Original Audio",
            480,
            "h264",
            "mp4",
            "browser"
        )
        for (url in listOf(
            "https://x@127.0.0.1/a.mp4",
            "https://0177.0.0.1/a.mp4",
            "https://2130706433/a.mp4",
            "https://0x7f000001/a.mp4",
            "https://192.168.1.1/a.mp4",
            "https://cdn.example.com:8443/a.mp4",
            "https://localhost/a.mp4"
        )) {
            assertEquals(url, "", Logic.directMp4Candidate(mp4.copy(url = url)))
        }
        assertEquals(mp4.url, Logic.directMp4Candidate(mp4))
    }

    @Test fun auditRiwayatDanSumberOtomatis() {
        // Riwayat: pemisah di semua kolom tidak menggeser flag.
        val item = CatalogItem(
            "id\t1", "Judul\nX", "movie", "poster\tx", "2024",
            "Ecchi", "", "path\tjahat", Logic.FILM_PROVIDER
        )
        val round = Logic.decodeHistory(
            Logic.encodeHistory(
                listOf(item),
                mapOf(Logic.historyKey(item) to Episode(1, 2, ""))
            )
        )
        assertEquals(1, round.size)
        assertTrue(round[0].adult)
        assertEquals(
            Episode(1, 2, ""),
            Logic.decodeHistoryEpisodes(
                Logic.encodeHistory(
                    listOf(item),
                    mapOf(Logic.historyKey(item) to Episode(1, 2, ""))
                )
            ).values.first()
        )
        // Sumber otomatis kualitas tak diketahui tidak
        // mengalahkan kualitas dikenal di dalam cap.
        fun src(label: String, quality: Int) = PlaySource(
            "https://x/$label$quality",
            label,
            quality,
            "",
            "mpd",
            "browser"
        )
        val sources = listOf(src("Original", 0), src("Original", 720))
        assertEquals(720, Logic.preferredAutoSource(sources, 720)?.quality)
    }

    @Test fun auditCacheDetailDanFilmRoomDewasa() {
        // Cache detail terpisah id/mode + validasi tahun/dewasa.
        val clicked = CatalogItem(
            "1",
            "Avengers",
            "movie",
            "",
            "2012",
            "",
            "",
            "avengers",
            Logic.FILM_PROVIDER
        )
        val cachedOld = clicked.copy(id = "2", year = "1998")
        assertFalse(Logic.cachedDetailMatches(clicked, cachedOld, false))
        assertTrue(
            Logic.cachedDetailMatches(
                clicked,
                clicked.copy(id = "9"),
                false
            )
        )
        assertFalse(
            Logic.cachedDetailMatches(
                clicked,
                clicked.copy(genre = "Ecchi"),
                false
            )
        )
        assertTrue(
            Logic.detailCacheKey(clicked, false) !=
                Logic.detailCacheKey(clicked, true)
        )
        // Film room dewasa terdeteksi walau meta tidak menandai.
        assertTrue(Logic.remoteAdult(false, "xvideos", "Judul"))
        assertTrue(Logic.remoteAdult(false, Logic.FILM_PROVIDER, "Chuhai Lips Ecchi"))
        assertFalse(Logic.remoteAdult(false, Logic.FILM_PROVIDER, "Sex Education"))
    }

    @Test
    fun feedLangsungSinkronHarian() {
        // 2027-01-01 00:30 WIB = 2026-12-31 17:30 UTC.
        val wib = java.time.Instant.parse("2026-12-31T17:30:00Z")
            .toEpochMilli()
        assertEquals("2027-01-01", Logic.jakartaDayKey(wib))
        assertTrue(Logic.catalogCacheFresh("2027-01-01", wib, wib + 60000))
        assertFalse(
            Logic.catalogCacheFresh("2026-12-31", wib - 60000, wib)
        )
        assertFalse(
            Logic.catalogCacheFresh(
                "2027-01-01",
                wib,
                wib + 31 * 60 * 1000L
            )
        )
        assertEquals("abc", Logic.feedSectionCode("feed:abc"))
        assertEquals("", Logic.feedSectionCode("genre:action"))
        assertEquals("", Logic.feedSectionCode(""))
    }

    @Test
    fun clientLogWhitelistKetat() {
        // Jenis asing dibuang; nilai bebas (URL/token/
        // signCookie/host/judul) tidak pernah lolos field
        // mana pun, provider id dikenal jadi inisial saja.
        assertEquals(
            null,
            Logic.clientLogEvent(
                ClientLogEvent(1L, "https://contoh.invalid/x")
            )
        )
        val e = Logic.clientLogEvent(
            ClientLogEvent(
                t = 1000L,
                jenis = "play",
                status = "https://cdn.contoh.invalid/film.mp4",
                provider = Logic.FILM_PROVIDER,
                jumlah = -5,
                se = 2,
                ep = 3,
                kualitas = 99999,
                ext = "mp4?signCookie=rahasia",
                kode = 99999999,
                sebab = "token=rahasia host sumber"
            )
        )!!
        assertEquals("", e.status)
        assertEquals("MVB", e.provider)
        assertEquals(0, e.jumlah)
        assertEquals(2, e.se)
        assertEquals(3, e.ep)
        assertEquals(Logic.MAX_RES, e.kualitas)
        assertEquals("", e.ext)
        assertEquals(999999, e.kode)
        assertEquals("", e.sebab)
        // Host/provider asing tidak terkirim apa adanya.
        assertEquals(
            "",
            Logic.clientLogEvent(
                ClientLogEvent(
                    1L, "sumber", provider = "cdn.contoh.invalid"
                )
            )!!.provider
        )
        assertEquals(
            "R34",
            Logic.clientLogEvent(
                ClientLogEvent(
                    1L, "sumber", provider = "rule34video"
                )
            )!!.provider
        )
    }

    @Test
    fun clientLogProviderWebLamaDibuang() {
        // MVW dibuang dari whitelist log; provider lama
        // Provider web lama dinormalisasi jadi MVB internal saja.
        assertEquals(
            "",
            Logic.clientLogEvent(
                ClientLogEvent(
                    t = 1L,
                    jenis = "sumber",
                    provider = "MVW"
                )
            )!!.provider
        )
        assertEquals(
            "MVB",
            Logic.clientLogEvent(
                ClientLogEvent(
                    t = 1L,
                    jenis = "sumber",
                    provider = Logic.FILM_PROVIDER_OLD
                )
            )!!.provider
        )
    }

    @Test
    fun clientLogSebabDanVersiWhitelist() {
        // Sebab kelas exception sederhana lolos, pesan tidak.
        assertEquals(
            "IOException",
            Logic.clientLogSebabKelas(
                java.io.IOException("https://x.invalid/?t=1")
            )
        )
        assertEquals(
            "exception",
            Logic.clientLogSebabKelas(Throwable("x"))
        )
        // Kategori dub tanpa label mentah upstream.
        assertEquals("dub-id", Logic.clientLogDubSebab("Dub Indonesia"))
        assertEquals("original", Logic.clientLogDubSebab(""))
        assertEquals("lain", Logic.clientLogDubSebab("English"))
        // Versi payload digit/titik saja.
        assertEquals("0.1.52", Logic.sanitizeClientLogVersion("0.1.52"))
        assertEquals("", Logic.sanitizeClientLogVersion("0.1.52-x"))
        assertEquals("", Logic.sanitizeClientLogVersion(null))
    }

    @Test
    fun clientLogAntreBatchDanGagal() {
        val events = (1..250).map {
            Logic.clientLogEvent(
                ClientLogEvent(it.toLong(), "katalog", status = "ok")
            )!!
        }
        val trimmed = Logic.trimClientLogQueue(events)
        assertEquals(Logic.CLIENT_LOG_MAX_QUEUE, trimmed.size)
        assertEquals(51L, trimmed.first().t)
        // Batch penuh langsung kirim; sedikit menunggu jadwal.
        assertTrue(Logic.shouldFlushClientLog(20, 1000L, 1000L))
        assertFalse(Logic.shouldFlushClientLog(3, 1000L, 2000L))
        assertTrue(Logic.shouldFlushClientLog(3, 1000L, 16000L))
        assertFalse(Logic.shouldFlushClientLog(0, 0L, 999999L))
        // 401/403 ditahan tunggu token baru; gagal lain
        // diulang terbatas lalu batch dibuang.
        assertEquals("tahan", Logic.clientLogFailureAction(401, 9))
        assertEquals("tahan", Logic.clientLogFailureAction(403, 9))
        assertEquals("ulang", Logic.clientLogFailureAction(500, 1))
        assertEquals("ulang", Logic.clientLogFailureAction(0, 2))
        assertEquals("buang", Logic.clientLogFailureAction(500, 3))
        assertEquals("buang", Logic.clientLogFailureAction(404, 3))
        // Buffering tidak membanjiri antre.
        assertFalse(Logic.clientLogBufferingAllowed(1000L, 2000L))
        assertTrue(Logic.clientLogBufferingAllowed(1000L, 31000L))
    }

    @Test
    fun clientLogCrashTersimpanRingkas() {
        val raw = Logic.encodeCrashLog("IOException", 123, 4567L)
        val e = Logic.decodeCrashLog(raw)!!
        assertEquals("crash", e.jenis)
        assertEquals("gagal", e.status)
        assertEquals("IOException", e.sebab)
        assertEquals(123, e.kode)
        assertEquals(4567L, e.t)
        // Isi prefs rusak/asing tidak jadi kejadian.
        assertEquals(null, Logic.decodeCrashLog(null))
        assertEquals(null, Logic.decodeCrashLog("rusak"))
        assertEquals(null, Logic.decodeCrashLog("a|b|c"))
        val asing = Logic.decodeCrashLog("https://x.invalid|1|2")!!
        assertEquals("", asing.sebab)
    }

    @Test
    fun epAbsolutChunkDariLabelResource() {
        // Dunia Terbalik S16 E1: label resource ep absolut
        // 1501 (website 0.20.277), petunjuk jalur TV server.
        fun absOf(labels: List<Pair<String?, String?>>) =
            Logic.absoluteEpisodeOf(labels, 16, 1)
        assertEquals(1501, absOf(listOf("1501" to "16")))
        assertEquals(1501, absOf(listOf("S16E1501" to null)))
        // Kode se*10000+absolut.
        assertEquals(1501, absOf(listOf("161501" to "16")))
        // Kode normal 1601 = S16E1, bukan absolut 1601.
        assertEquals(0, absOf(listOf("1601" to "16")))
        // Season lain / selisih bukan kelipatan 100 ditolak.
        assertEquals(0, absOf(listOf("1501" to "15")))
        assertEquals(0, absOf(listOf("1550" to "16")))
        // Terkecil menang, film/ep UI 0 tanpa petunjuk.
        val dua = listOf("1601" to "16", "1501" to "16")
        assertEquals(1501, absOf(dua))
        assertEquals(0, Logic.absoluteEpisodeOf(dua, 0, 0))
        assertEquals(0, absOf(emptyList()))
    }

    @Test
    fun fallbackTvServerHanyaBilaBelumTerbukti() {
        val mp4 = PlaySource(
            "https://x.invalid/a.mp4", "Dub Indonesia", 720,
            "h264", "mp4", "browser"
        )
        val dash = mp4.copy(url = "https://x.invalid/a.mpd", ext = "mpd")
        val server = mp4.copy(origin = "server")
        fun need(sources: List<PlaySource>, absEp: Int) =
            Logic.needsTvServerFallback(sources, 1, absEp)
        // Mp4 perangkat saja + petunjuk absolut: cari TV.
        assertTrue(need(listOf(mp4), 1501))
        assertTrue(need(emptyList(), 1501))
        // DASH/sumber server sudah terbukti: jangan cari.
        assertFalse(need(listOf(mp4, dash), 1501))
        assertFalse(need(listOf(server), 1501))
        // Tanpa petunjuk absolut tidak ada jalur TV.
        assertFalse(need(listOf(mp4), 0))
        assertFalse(need(listOf(mp4), 1))
    }

    @Test
    fun jalurTvChunkJalanAwalTanpaDobelAkhir() {
        // Chunk banyak episode (Dunia Terbalik S16 E1):
        // ep absolut turunan penanda judul sudah diketahui
        // di awal, jalur TV server jalan paralel sejak
        // awal, bukan antre sesudah retry sumber kosong.
        assertEquals(1501, Logic.earlyTvAbsEp(1501, 1))
        // Judul non-chunk / ep tidak sah: perilaku lama,
        // tidak ada jalur TV awal.
        assertEquals(0, Logic.earlyTvAbsEp(0, 1))
        assertEquals(0, Logic.earlyTvAbsEp(1, 1))
        assertEquals(0, Logic.earlyTvAbsEp(1501, 0))
        val mp4 = PlaySource(
            "https://x.invalid/a.mp4", "Dub Indonesia", 720,
            "h264", "mp4", "browser"
        )
        // Jalur awal sudah jalan: fallback akhir tidak
        // mengulang TV walau baru mp4 perangkat / kosong.
        assertEquals(0, Logic.finalTvAbsEp(1501, true))
        assertFalse(
            Logic.needsTvServerFallback(
                listOf(mp4), 1, Logic.finalTvAbsEp(1501, true)
            )
        )
        assertFalse(
            Logic.needsTvServerFallback(
                emptyList(), 1, Logic.finalTvAbsEp(1501, true)
            )
        )
        // Turunan 0 tapi label resource belakangan memberi
        // petunjuk: fallback akhir tetap jalan (lama).
        assertEquals(1501, Logic.finalTvAbsEp(1501, false))
        assertTrue(
            Logic.needsTvServerFallback(
                listOf(mp4), 1, Logic.finalTvAbsEp(1501, false)
            )
        )
    }

    @Test
    fun epAbsolutChunkDariPenandaJudul() {
        // Dunia Terbalik 2027-01-02: resource kosong
        // (isVip) -> label tidak ada -> petunjuk absolut
        // tidak terbentuk -> fallback TV tidak jalan.
        // Penanda chunk judul/detail yang aplikasi punya
        // menurunkan ep absolut yang sama: S16 E1 = 1501.
        fun absOf(title: String, se: Int, ep: Int) =
            Logic.chunkAbsoluteEpisodeOf(title, emptyList(), se, ep)
        assertEquals(1501, absOf("Dunia Terbalik S16-S30", 16, 1))
        assertEquals(1502, absOf("Dunia Terbalik S16-S30", 16, 2))
        assertEquals(1601, absOf("Dunia Terbalik S16-S30", 17, 1))
        assertEquals(1501, absOf("Dunia Terbalik S16", 16, 1))
        // Rentang mulai S1 bukan chunk sinetron panjang:
        // nomor absolutnya tidak ditebak.
        assertEquals(0, absOf("Attack on Titan S1-S6", 4, 1))
        // Season di luar penanda / tanpa penanda / film.
        assertEquals(0, absOf("Dunia Terbalik S16-S30", 15, 1))
        assertEquals(0, absOf("Dunia Terbalik S16-S30", 31, 1))
        assertEquals(0, absOf("Dunia Terbalik", 16, 1))
        assertEquals(0, absOf("Dunia Terbalik S16-S30", 16, 0))
        // Judul wakil polos: tag season dub gabungan
        // pemilik chunk tetap menurunkan petunjuk.
        val dub = Dub(
            "9",
            "Dub Indonesia",
            "dunia-terbalik",
            seasonFrom = 16,
            seasonTo = 30,
        )
        assertEquals(
            1501,
            Logic.chunkAbsoluteEpisodeOf(
                "Dunia Terbalik",
                listOf(dub),
                16,
                1,
            )
        )
        // Tag dub rentang S1 / season lain tidak ditebak.
        val dubS1 = dub.copy(seasonFrom = 1, seasonTo = 6)
        assertEquals(
            0,
            Logic.chunkAbsoluteEpisodeOf(
                "Dunia Terbalik",
                listOf(dubS1),
                4,
                1,
            )
        )
    }

    @Test
    fun identitasNormalBilaStreamMinimalVipLockedSemua() {
        // Stream minimal ada tapi semua vipLocked
        // (pratinjau tersaring): jangan berhenti di situ,
        // identitas normal terbukti dicoba. Satu stream
        // bebas saja cukup mempertahankan identitas
        // minimal yang terbukti membuka judul terkunci
        // penuh di perangkat pemilik.
        assertTrue(
            Logic.needsNormalIdentityFallback(emptyList())
        )
        assertTrue(
            Logic.needsNormalIdentityFallback(listOf(true, true))
        )
        assertFalse(
            Logic.needsNormalIdentityFallback(listOf(true, false))
        )
        assertFalse(
            Logic.needsNormalIdentityFallback(listOf(false))
        )
    }

    @Test
    fun captionDummyTuiDisaring() {
        // Caption dummy <=50 byte (website 0.20.289);
        // tanpa ukuran / 0 / >50 bukan dummy.
        assertTrue(Logic.captionDummy(34))
        assertTrue(Logic.captionDummy(50))
        assertTrue(Logic.captionDummy(null, fileSize = 20))
        assertTrue(Logic.captionDummy(null, captionSize = 20))
        assertFalse(Logic.captionDummy(51))
        assertFalse(Logic.captionDummy(0))
        assertFalse(Logic.captionDummy(null))
    }

    @Test
    fun noticeSempitTuiTidakMembuangJudulSah() {
        val cdn = "macdn.example1.com/other/"
        assertTrue(Logic.isBlockedSourceUrl("https://macdn.example1.com/other/notice.mp4", cdn))
        assertTrue(Logic.isBlockedSourceUrl("https://cdn.example.com/notice.mp4?x=1", ""))
        val hash = "https://cdn.example.com/b164fbfb4347792950bdfbfb563d39d9.mp4"
        assertTrue(Logic.isBlockedSourceUrl(hash, ""))
        assertFalse(Logic.isBlockedSourceUrl("https://cdn.example.com/red-notice-720.mp4", ""))
        assertFalse(Logic.isBlockedSourceUrl("https://cdn.example.com/film-720.mp4", ""))
    }

    @Test
    fun resourcePositionTuiMemulihkanPlaceholder() {
        // Hanya id + se/ep persis, https, bukan
        // placeholder lagi; kualitas/signCookie kosong
        // mewarisi item asal.
        val want = ResourceWant("r1", 1, 2, quality = 720, signCookie = "tanda=1")
        val candidate = ResourceCandidate("r1", 1, 2, "https://cdn.example.com/film-720.mp4", 0)
        val ok = Logic.resourcePositionRecovered(listOf(candidate), want)
        assertEquals("https://cdn.example.com/film-720.mp4", ok?.url)
        assertEquals(720, ok?.quality)
        assertEquals("tanda=1", ok?.signCookie)
        val bad = listOf(
            ResourceCandidate("r1", 1, 3, "https://cdn.example.com/x.mp4", 720),
            ResourceCandidate("lain", 1, 2, "https://cdn.example.com/x.mp4", 720),
            ResourceCandidate("r1", 1, 2, "https://macdn.example1.com/other/notice.mp4", 720),
            ResourceCandidate("r1", 1, 2, "http://cdn.example.com/x.mp4", 720),
            ResourceCandidate("r1", 0, 2, "https://cdn.example.com/x.mp4", 720)
        )
        for (candidate in bad) {
            assertEquals(null, Logic.resourcePositionRecovered(listOf(candidate), want))
        }
        assertEquals(null, Logic.resourcePositionRecovered(emptyList(), want))
        // Label chunk alternatif dua arah: se relatif
        // + ep absolut Dunia Terbalik.
        val chunk = ResourceWant("r9", 16, 1, altSe = 1, altEp = 1501)
        val dt = ResourceCandidate("r9", 1, 1501, "https://cdn.example.com/dt.mp4", 480)
        assertTrue(Logic.resourcePositionRecovered(listOf(dt), chunk) != null)
    }

    @Test fun auditTampilanPlayerChatDanRiwayatCari() {
        // Langkah seek D-pad ~10 detik di durasi berapa pun.
        assertEquals(10, Logic.seekKeyIncrement(0))
        assertEquals(4, Logic.seekKeyIncrement(2_700_000))
        assertEquals(1, Logic.seekKeyIncrement(7_200_000))
        assertEquals(33, Logic.seekKeyIncrement(300_000))
        // Tombol media remote.
        assertEquals("toggle", Logic.mediaKeyAction("play-pause"))
        assertEquals("forward", Logic.mediaKeyAction("fast-forward"))
        assertEquals("", Logic.mediaKeyAction("stop"))
        // Judul player: film tanpa embel "Film", tag dub bersih.
        val film = CatalogItem(
            id = "1", title = "Avengers [Indonesian]", type = "movie",
            poster = "", year = "2012", genre = "", rating = "",
            detailPath = "avengers", provider = Logic.FILM_PROVIDER
        )
        assertEquals("Avengers", Logic.playerTitle(film, Episode(0, 0, "Film")))
        assertEquals(
            "Avengers · S1 E2",
            Logic.playerTitle(film, Episode(1, 2, ""))
        )
        // Gabung pertama: banner, bukan diseret masuk film.
        assertFalse(Logic.shouldAutoEnterRoomFilm("", true))
        assertFalse(Logic.shouldAutoEnterRoomFilm("catalog", true))
        assertTrue(Logic.shouldAutoEnterRoomFilm("player", true))
        assertFalse(Logic.shouldAutoEnterRoomFilm("player", false))
        // Riwayat pencarian: parse/push/hapus per entri.
        assertEquals(
            listOf("a", "b"),
            Logic.parseSearchHistory("a\n\nb\na")
        )
        assertEquals(
            listOf("b", "a"),
            Logic.pushSearchHistory(listOf("a", "b"), "b")
        )
        assertEquals(
            listOf("a"),
            Logic.removeSearchHistory(listOf("a", "b"), "b")
        )
        assertEquals("a\nb", Logic.encodeSearchHistory(listOf("a", "b", "a")))
        // Chat tidak merampas posisi baca di atas.
        assertTrue(Logic.chatShouldAutoScroll(atBottom = true, force = false))
        assertFalse(Logic.chatShouldAutoScroll(atBottom = false, force = false))
        assertTrue(Logic.chatShouldAutoScroll(atBottom = false, force = true))
    }

    @Test fun crashPosterGlideModuleManifest() {
        // Meta-data manifest android:value="GlideModule"
        // dibaca ManifestParser Glide yang menuntut instanceof
        // com.bumptech.glide.module.GlideModule; AppGlideModule
        // bukan implementasinya, jadi v0.1.64 crash
        // RuntimeException saat poster pertama dimuat.
        assertTrue(
            com.bumptech.glide.module.GlideModule::class.java
                .isAssignableFrom(PosterGlideModule::class.java)
        )
    }

    @Test fun ketahananResolverTui077() {
        // 1) Bearer H5 basi: 401/403 dengan bearer lama
        // diulang sekali tanpa bearer; tanpa bearer atau
        // sudah diulang tidak berputar, kode lain tidak.
        assertTrue(Logic.h5StaleBearerRetry(401, true, false))
        assertTrue(Logic.h5StaleBearerRetry(403, true, false))
        assertFalse(Logic.h5StaleBearerRetry(401, false, false))
        assertFalse(Logic.h5StaleBearerRetry(403, true, true))
        assertFalse(Logic.h5StaleBearerRetry(200, true, false))
        assertFalse(Logic.h5StaleBearerRetry(500, true, false))
        // 2) Failover host: sticky sukses tetap pertama,
        // semua 5 host dicoba (bukan take 3), host
        // cooldown turun ke belakang urut masa tunggu,
        // tidak ada host dibuang walau semua cooldown.
        assertEquals(
            listOf(2, 0, 1, 3, 4),
            Logic.hostFailoverOrder(2, 5, List(5) { 0L }, 1000L)
        )
        assertEquals(
            listOf(1, 3, 4, 0, 2),
            Logic.hostFailoverOrder(
                2,
                5,
                listOf(9000L, 0L, 20000L, 0L, 0L),
                1000L
            )
        )
        assertEquals(
            listOf(1, 0, 3, 4, 2),
            Logic.hostFailoverOrder(
                0,
                5,
                listOf(5000L, 2000L, 9000L, 7000L, 8000L),
                1000L
            )
        )
        // Cooldown hanya gagal jaringan/5xx/429; 429
        // menghormati Retry-After detik dengan cap kecil,
        // header rusak/absen jatuh ke jeda bawaan kecil.
        assertEquals(
            Logic.HOST_COOLDOWN_MS,
            Logic.hostCooldownMs(null, null)
        )
        assertEquals(
            Logic.HOST_COOLDOWN_MS,
            Logic.hostCooldownMs(503, null)
        )
        assertEquals(0L, Logic.hostCooldownMs(401, null))
        assertEquals(0L, Logic.hostCooldownMs(404, null))
        assertEquals(3000L, Logic.hostCooldownMs(429, "3"))
        assertEquals(
            Logic.HOST_RETRY_AFTER_CAP_MS,
            Logic.hostCooldownMs(429, "3600")
        )
        assertTrue(Logic.hostCooldownMs(429, null) > 0L)
        assertTrue(
            Logic.hostCooldownMs(429, "rusak") <=
                Logic.HOST_RETRY_AFTER_CAP_MS
        )
        // Deadline per request tidak dilonggarkan: host
        // pertama selalu dicoba, host berikut hanya
        // selama anggaran lama (3 x call timeout) sisa.
        assertTrue(Logic.hostAttemptAllowed(0L, 999999L, 0))
        assertTrue(Logic.hostAttemptAllowed(0L, 89999L, 4))
        assertFalse(Logic.hostAttemptAllowed(0L, 90000L, 1))
    }

    @Test fun ketahananResolverTokenDeadline077() {
        // 3) Single-flight token: refresh hanya bila
        // bearer masih yang basi/kosong; bearer segar
        // hasil thread lain tidak di-refresh ulang.
        assertTrue(Logic.tokenRefreshNeeded("lama", "lama"))
        assertTrue(Logic.tokenRefreshNeeded("", "lama"))
        assertFalse(Logic.tokenRefreshNeeded("segar", "lama"))
        // 4) Deadline resolver: pass utama 2 x call
        // timeout, retry chunk tetap dapat jatah sampai
        // total 4 x call timeout, sisa tidak negatif.
        assertEquals(
            60000L,
            Logic.resolverPassDeadlineMs(0L, 0L, true)
        )
        assertEquals(
            120000L,
            Logic.resolverPassDeadlineMs(0L, 60000L, false)
        )
        assertEquals(
            70000L,
            Logic.resolverPassDeadlineMs(0L, 10000L, false)
        )
        assertEquals(
            0L,
            Logic.resolverRemainingMs(0L, 999999L, 60000L)
        )
        assertEquals(
            30000L,
            Logic.resolverRemainingMs(0L, 30000L, 60000L)
        )
    }
}
