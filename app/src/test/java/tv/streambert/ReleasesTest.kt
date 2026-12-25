package tv.streambert

import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest

class ReleasesTest {
    private val digest = "sha256:" + "a".repeat(64)
    private fun release(code: Int, preview: Boolean = true, tag: String = "tv-v0.3.$code") = """
        {"tag_name":"$tag","prerelease":$preview,"draft":false,"body":"Notes",
         "assets":[{"state":"uploaded","size":50000,"digest":"$digest",
         "name":"Streambert-TV-$code.apk",
         "browser_download_url":"https://github.com/$REPOSITORY/releases/download/$tag/Streambert-TV-$code.apk"}]}
    """

    @Test fun previewAndStableUseHighestEligibleCode() {
        val feed = "[${release(6)},${release(7,false)},${release(10)},${release(42,false,"v3.0.0")}]"
        assertEquals(10, latestTvRelease(feed,true)?.code)
        assertEquals(7, latestTvRelease(feed,false)?.code)
        assertNull(latestTvRelease("[${release(10)}]", false))
    }

    @Test fun rejectUntrustedAssets() {
        val valid = "[${release(6)}]"
        for (invalid in listOf(valid.replace("github.com", "example.org"), valid.replace(digest, ""),
            valid.replace("uploaded","open"), valid.replace("50000","200000000"),
            valid.replace("draft\":false", "draft\":true"))) assertNull(latestTvRelease(invalid,true))
    }

    @Test fun manualChecksOverrideSkipButNeverDowngrade() {
        val item = latestTvRelease("[${release(6)}]", true)
        assertTrue(shouldOffer(item,5,6,true))
        assertFalse(shouldOffer(item,5,6,false))
        assertFalse(shouldOffer(item,6,-1,true))
        assertFalse(shouldOffer(item,7,-1,true))
        assertFalse(shouldOffer(null,5,-1,true))
    }

    @Test fun requireExactPackageVersionAndSigner() {
        val item = latestTvRelease("[${release(6)}]", true)!!
        fun verify(code: Int = 6, pkg: String = "tv.streambert", signer: String = "release") =
            checkIdentity(item,5,"tv.streambert",setOf("release"),code,pkg,setOf(signer))
        verify()
        assertThrows(IllegalStateException::class.java) { verify(signer="debug") }
        assertThrows(IllegalStateException::class.java) { verify(pkg="other") }
        assertThrows(IllegalStateException::class.java) { verify(code=8) }
    }

    @Suppress("DEPRECATION")
    @Test fun androidNineAndTenCollectArchiveCertificates() {
        val legacy = android.content.pm.PackageManager.GET_SIGNATURES
        val current = android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
        assertEquals(legacy, archiveSignerFlags(27))
        assertEquals(legacy or current, archiveSignerFlags(28))
        assertEquals(legacy or current, archiveSignerFlags(29))
        assertEquals(current, archiveSignerFlags(30))
        assertEquals(current, archiveSignerFlags(36))
    }

    @Test fun distinguishMissingCertificatesFromDifferentSigners() {
        val item = latestTvRelease("[${release(6)}]", true)!!
        fun errorFor(installed: Set<String>, candidate: Set<String>) =
            assertThrows(IllegalStateException::class.java) {
                checkIdentity(item, 5, "tv.streambert", installed, 6, "tv.streambert", candidate)
            }.message!!
        val key = setOf("release")
        assertTrue(errorFor(emptySet(), key).contains("installed app"))
        assertTrue(errorFor(key, emptySet()).contains("downloaded APK"))
        assertTrue(errorFor(emptySet(), emptySet()).contains("installed app"))
        assertTrue(errorFor(key, key + "other").contains("different signing certificate"))
    }

    @Test fun githubDigestFormat() {
        val sha = MessageDigest.getInstance("SHA-256")
        sha.update("abc".toByteArray())
        assertEquals("sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", hashText(sha))
    }
}
