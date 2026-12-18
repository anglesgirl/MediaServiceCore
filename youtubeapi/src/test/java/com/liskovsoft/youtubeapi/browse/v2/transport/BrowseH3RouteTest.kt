package com.liskovsoft.youtubeapi.browse.v2.transport

import okhttp3.Request
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowseH3RouteTest {
    @Test
    fun acceptsExactBrowsePostForDesktopAndMobileHosts() {
        assertTrue(BrowseH3Route.matches(request("https://www.youtube.com/youtubei/v1/browse?key=secret")))
        assertTrue(BrowseH3Route.matches(request("https://m.youtube.com/youtubei/v1/browse?prettyPrint=false")))
    }

    @Test
    fun rejectsNeighboringPathsMethodsAndHosts() {
        assertFalse(BrowseH3Route.matches(request("https://www.youtube.com/youtubei/v1/guide")))
        assertFalse(BrowseH3Route.matches(request("https://www.youtube.com/youtubei/v1/browse/")))
        assertFalse(BrowseH3Route.matches(request("https://youtube.com/youtubei/v1/browse")))
        assertFalse(BrowseH3Route.matches(request("https://evil.youtube.com/youtubei/v1/browse")))
        assertFalse(BrowseH3Route.matches(request("http://www.youtube.com/youtubei/v1/browse")))
        assertFalse(BrowseH3Route.matches(request("https://www.youtube.com/youtubei/v1/browse", "GET")))
    }

    private fun request(url: String, method: String = "POST"): Request {
        val builder = Request.Builder().url(url)
        if (method == "POST") builder.post(okhttp3.RequestBody.create(null, ByteArray(0)))
        else builder.get()
        return builder.build()
    }
}
