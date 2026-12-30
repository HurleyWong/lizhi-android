package io.github.hurleywong.lizhi

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ModelTest {
    private val albums = parseCatalog(File("src/main/assets/catalog.tsv").readLines())

    @Test fun uniqueCatalog() {
        val songs = albums.flatMap { it.tracks }
        assertEquals(24, albums.size)
        assertEquals(291, songs.size)
        assertEquals(songs.size, songs.distinctBy { it.key }.size)
        assertEquals(songs.size, songs.distinctBy { it.uri }.size)
        assertTrue(songs.all { it.playable && it.isOnline && !it.isLocal })
        assertEquals(1, songs.count { it.uri.endsWith(".flac") })
        assertEquals(290, songs.count { it.uri.endsWith(".mp3") })
        assertTrue(songs.all { it.uri.startsWith("$ONLINE_AUDIO_BASE/") })
        assertTrue(songs.all { it.uri.all { ch -> ch.code in 0x21..0x7e } })
    }

    @Test fun onlineAudioUrlsAndMirrors() {
        val reHe = albums.first { it.title == "1701" }.tracks.first { it.title == "热河" }
        assertEquals("$ONLINE_AUDIO_BASE/1701/%E7%83%AD%E6%B2%B3.mp3", reHe.uri)

        val heyJude = albums.first { it.title == "8" }.tracks.first { it.title == "Hey Jude" }
        assertEquals("$ONLINE_AUDIO_BASE/8/Hey%20Jude.mp3", heyJude.uri)

        val qingChun = albums.first { it.title == "108个关键词" }.tracks.first { it.title == "青春" }
        assertEquals(
            "$ONLINE_AUDIO_BASE/108%E4%B8%AA%E5%85%B3%E9%94%AE%E8%AF%8D/%E9%9D%92%E6%98%A5.flac",
            qingChun.uri
        )

        assertEquals(
            listOf(
                "https://testingcf.jsdelivr.net/gh/nj-lizhi/song@master/audio/1701/%E7%83%AD%E6%B2%B3.mp3",
                "https://cdn.jsdelivr.net/gh/nj-lizhi/song@master/audio/1701/%E7%83%AD%E6%B2%B3.mp3",
                "https://fastly.jsdelivr.net/gh/nj-lizhi/song@master/audio/1701/%E7%83%AD%E6%B2%B3.mp3",
                "https://raw.githubusercontent.com/nj-lizhi/song/main/audio/1701/%E7%83%AD%E6%B2%B3.mp3",
            ),
            onlineAudioMirrors(reHe.uri)
        )
        assertEquals(listOf("content://media/1"), onlineAudioMirrors("content://media/1"))
    }

    @Test fun albumResolvesDuplicateTitles() {
        assertEquals("1701", matchSong(albums,"06 热河",null,"1701")?.album)
        assertEquals("我爱南京", matchSong(albums,"李志 - 倒影","专辑-我爱南京",null)?.album)
        assertNull(matchSong(albums,"倒影",null,null))
        assertNull(matchSong(albums,"未收录的歌曲",null,"1701"))
    }

    @Test fun stableNumericVersionsOnly() {
        assertTrue(versionIsNewer("0.10.0","0.9.9"))
        assertTrue(versionIsNewer("1.0.0","0.10.0"))
        assertTrue(versionIsNewer("0.1.1","0.1.0"))
        assertFalse(versionIsNewer("0.1.0","0.1.0"))
        assertFalse(versionIsNewer("0.1.0","1.0.0"))
        listOf("1.0","1.0.0-beta","1.1.1.1","../x","-1.0.0","01.0.1").forEach {
            assertThrows(IllegalArgumentException::class.java) { versionIsNewer(it,"0.1.0") }
        }
    }

    @Test fun queueTransitions() {
        assertEquals(0,nextIndex(3,2,1,Mode.LOOP,true))
        assertEquals(2,nextIndex(3,0,-1,Mode.LOOP))
        assertEquals(2,nextIndex(3,2,1,Mode.ONE,true))
        assertEquals(1,nextIndex(3,0,1,Mode.ONE))
        assertEquals(0,nextIndex(1,0,1,Mode.SHUFFLE))
        repeat(100) { assertTrue(nextIndex(3,1,1,Mode.SHUFFLE) in listOf(0,2)) }
    }

    @Test fun checksumBoundToApkName() {
        val hash = "a".repeat(64)
        assertEquals(hash, parseChecksum("$hash  app.apk\n","app.apk"))
        listOf("$hash  other.apk","abc  app.apk","$hash  app.apk\n$hash  another.apk").forEach {
            assertThrows(IllegalArgumentException::class.java) { parseChecksum(it,"app.apk") }
        }
    }

    @Test fun timeLabels() {
        assertEquals("0:00",formatTime(-1))
        assertEquals("3:05",formatTime(185999))
        assertEquals("62:00",formatTime(3720000))
        assertEquals("0:00", formatDuration(-1))
        assertEquals("14:08", formatDuration(848_000))
        assertEquals("2:42:25", formatDuration(9_745_000))
    }

    @Test fun liveConcertVideosAndMirrors() {
        assertEquals(4, liveVideos.size)
        assertEquals(4, liveVideos.map { it.id }.distinct().size)
        assertTrue(liveVideos.all { it.url.startsWith("https://testingcf.jsdelivr.net/gh/nj-lizhi/") })
        assertTrue(liveVideos.all { it.url.endsWith("@main/video/roadmap.js") })
        val first = liveVideos.first()
        assertEquals(
            listOf(
                "https://testingcf.jsdelivr.net/gh/nj-lizhi/kn-2009-wanj@main/video/roadmap.js",
                "https://cdn.jsdelivr.net/gh/nj-lizhi/kn-2009-wanj@main/video/roadmap.js",
                "https://fastly.jsdelivr.net/gh/nj-lizhi/kn-2009-wanj@main/video/roadmap.js",
                "https://raw.githubusercontent.com/nj-lizhi/kn-2009-wanj/main/video/roadmap.js",
            ),
            liveVideoMirrors(first.url)
        )
    }

    @Test fun albumCoversAreComplete() {
        val covers = File("src/main/assets/covers.tsv").readLines().map { it.split('\t') }
        assertEquals(albums.map { it.title }, covers.map { it[0] })
        assertEquals(22, covers.map { it[1] }.distinct().size)
        assertTrue(covers.all { it[2].endsWith("/${it[0]}/cover.png") })
    }

    @Test fun distinguishDeviceRecordings() {
        val matcher = DeviceMatcher(albums)
        assertEquals("1701", matcher.find("06 热河", "1701", "<unknown>", "06 热河", "Music/")?.album)
        assertEquals("北京不插电", matcher.find("热河", "北京不插电", "李志", "06 热河", "Music/")?.album)
        assertEquals("我爱南京", matcher.find("李志 - 倒影", "", "", "", "Music/我爱南京/")?.album)
        assertEquals("1701", matcher.find("", "", "", "04 李志 - 定西", "Music/1701/")?.album)
        assertEquals("未分类", matcher.find("倒影", "", "李志", "", "Music/")?.album)
        assertNull(matcher.find("倒影", "", "<unknown>", "", "Music/"))
        assertNull(matcher.find("倒影", "我爱南京", "其他歌手", "", "Music/"))
    }

    @Test fun explicitChoicesSurviveRefresh() {
        val manual = Track("热河","1701",uri="content://provider/1",grant="content://provider/")
        val auto = manual.copy(uri="content://media/external/audio/media/22",grant="")
        val other = auto.copy(title="定西",uri="content://media/external/audio/media/23")
        assertEquals(listOf(manual,other),mergeMusic(listOf(manual),listOf(auto,other)))
        assertEquals(listOf(manual),mergeMusic(listOf(manual),emptyList()))
    }

    @Test fun markdownReleaseNotesParser() {
        val sample = """
            ## 更新内容

            - **黑胶唱盘**：支持 `33 RPM` 旋转与唱臂落盘动画。
              - 支持手动拖动唱针定位进度。
            1. 查看 [发布页](https://github.com/HurleyWong/lizhi-android/releases)
            > 支持覆盖安装。
            ---
            普通段落包含 *斜体* 与 ~~删除线~~。
        """.trimIndent()
        val blocks = parseMarkdownBlocks(sample)
        assertEquals(
            listOf(
                MdBlock.Heading(2, "更新内容"),
                MdBlock.Bullet(0, "**黑胶唱盘**：支持 `33 RPM` 旋转与唱臂落盘动画。"),
                MdBlock.Bullet(1, "支持手动拖动唱针定位进度。"),
                MdBlock.Ordered("1", 0, "查看 [发布页](https://github.com/HurleyWong/lizhi-android/releases)"),
                MdBlock.Quote("支持覆盖安装。"),
                MdBlock.Divider,
                MdBlock.Paragraph("普通段落包含 *斜体* 与 ~~删除线~~。"),
            ),
            blocks,
        )
        assertEquals(
            listOf(
                MdInline.Bold("黑胶唱盘"),
                MdInline.Text("：支持 "),
                MdInline.Code("33 RPM"),
                MdInline.Text(" 旋转与唱臂落盘动画。"),
            ),
            parseMarkdownInline("**黑胶唱盘**：支持 `33 RPM` 旋转与唱臂落盘动画。"),
        )
        assertEquals(
            listOf(
                MdInline.Text("查看 "),
                MdInline.Link("发布页", "https://github.com/HurleyWong/lizhi-android/releases"),
            ),
            parseMarkdownInline("查看 [发布页](https://github.com/HurleyWong/lizhi-android/releases)"),
        )
    }
}
