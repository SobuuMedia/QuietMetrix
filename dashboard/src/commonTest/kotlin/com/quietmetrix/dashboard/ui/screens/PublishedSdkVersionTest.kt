package com.quietmetrix.dashboard.ui.screens

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PublishedSdkVersionTest {
    @Test
    fun selectsPublishedSdkReleaseInsteadOfUnrelatedOrPrereleaseTags() {
        val releases = """[
          {"tag_name":"v9.0.0","draft":false,"prerelease":false,"assets":[]},
          {"tag_name":"sdk-v0.9.0","draft":false,"prerelease":true,"assets":[{"name":"QuietMetrix-0.9.0.xcframework.zip"}]},
          {"tag_name":"sdk-v0.8.2","draft":false,"prerelease":false,"assets":[{"name":"QuietMetrix-0.8.2.xcframework.zip"}]}
        ]"""
        assertEquals("0.8.2", publishedSdkVersion(releases))
    }

    @Test
    fun unavailableOrMalformedResponseDoesNotInventVersion() {
        assertNull(publishedSdkVersion("{}"))
        assertNull(publishedSdkVersion("[]"))
        assertNull(publishedSdkVersion("invalid"))
    }
}
