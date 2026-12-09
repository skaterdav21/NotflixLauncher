package com.nuvio.tv.core.tmdb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TvdbToTmdbTest {
    @Test fun readsTvdbIds() {
        assertEquals("81189", TvdbToTmdb.tvdbIdOf("tvdb:81189"))
        assertEquals("81189", TvdbToTmdb.tvdbIdOf("series:tvdb:81189"))
        assertEquals("81189", TvdbToTmdb.tvdbIdOf("tvdb:81189:2:5"))
        assertEquals("81189", TvdbToTmdb.tvdbIdOf("TVDB:81189"))
    }

    @Test fun ignoresOtherIds() {
        assertNull(TvdbToTmdb.tvdbIdOf("tt0133093"))
        assertNull(TvdbToTmdb.tvdbIdOf("tmdb:123"))
        assertNull(TvdbToTmdb.tvdbIdOf("kitsu:456"))
        assertNull(TvdbToTmdb.tvdbIdOf("tvdb:"))
        assertNull(TvdbToTmdb.tvdbIdOf("tvdb:abc"))
        assertNull(TvdbToTmdb.tvdbIdOf("12345"))
    }
}
