package com.liskovsoft.youtubeapi.browse.v2.transport

import okhttp3.Request

/** Selects only SmartTube's exact YouTube Browse API POST endpoint. */
internal object BrowseH3Route {
    private const val BROWSE_PATH = "/youtubei/v1/browse"
    private val BROWSE_HOSTS = setOf("www.youtube.com", "m.youtube.com")

    fun matches(request: Request): Boolean {
        val url = request.url()
        return request.method() == "POST" &&
            url.isHttps &&
            url.host() in BROWSE_HOSTS &&
            url.encodedPath() == BROWSE_PATH
    }
}
