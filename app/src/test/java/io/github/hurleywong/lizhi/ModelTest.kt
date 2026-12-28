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
        assertTrue(songs.none { it.playable })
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
    }
}
