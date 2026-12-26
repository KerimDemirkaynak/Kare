package com.kare

import java.io.*
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RepositoriesTest {
    private val key="AB".repeat(32)
    private val url="https://example.org/store/"
    private val legacy="""[{"name":"Tachiyomi: Manga","pkg":"test.plugin","apk":"reader.apk","lang":"all","version":"1.4.9","code":9,"sources":[{"name":"Seriler","lang":"tr"}]}]"""
    private val meta="""{"meta":{"name":"Kitap","signingKeyFingerprint":"$key"}}"""
    private fun reader()=RepoReader { (if(it.encodedPath.endsWith("repo.json")) meta else legacy).toByteArray() }

    @Test fun legacyAndSigning()=runBlocking {
        val catalog=reader().read(url+"index.min.json")
        val listing=catalog.items.single()
        assertEquals("Kitap",catalog.repo.name)
        assertEquals("Manga",listing.name)
        assertEquals(url+"apk/reader.apk",listing.apk.toString())
        assertTrue("tr" in listing.languages)
        assertEquals(listing,reader().read(url).items.single())
        val fixture=Plugin(File("dummy"),"test.plugin",emptyList(),key.chunked(2).joinToString(":"),9)
        listing.verify(fixture,catalog.repo)
        for(bad in listOf(fixture.copy(version=8),fixture.copy(pkg="bad.pkg"),fixture.copy(fingerprint="11".repeat(32)))) {
            assertThrows(IllegalArgumentException::class.java) { listing.verify(bad,catalog.repo) }
        }
    }

    @Test fun compressedV2()=runBlocking {
        val index="""{"name":"Catalog","signingKey":"$key","extensionListUrl":"files/list.json.gz"}"""
        val payload="""{"extensions":[{"name":"Strip","packageName":"test.strip","versionCode":2,"versionName":"1.4.2","contentWarning":"CONTENT_WARNING_NSFW","resources":{"apkUrl":"strip.apk"},"sources":[{"name":"Alias","language":"en"}]}]}"""
        val bytes=ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { it.write(payload.toByteArray()) }
        val catalog=RepoReader { if(it.encodedPath.endsWith(".gz")) bytes.toByteArray() else index.toByteArray() }.read(url)
        val listing=catalog.items.single()
        assertEquals(url+"files/strip.apk",listing.apk.toString())
        assertTrue(listing.adult)
        assertEquals("Alias",listing.aliases)
    }

    @Test fun insecureOrMalformedRepositoriesRejected() {
        for(address in listOf("http://example.org/","file:///test","https://user:pass@example.org/")) {
            assertThrows(IllegalArgumentException::class.java) { runBlocking { reader().read(address) } }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { RepoReader { legacy.replace("reader.apk","../bad.apk").toByteArray() }.read(url) }
        }
    }
}
