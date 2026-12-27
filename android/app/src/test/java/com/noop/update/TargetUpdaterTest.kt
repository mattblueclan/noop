package com.noop.update

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetUpdaterTest {
    private fun release(vararg names: String) = JSONObject().put(
        "assets",
        org.json.JSONArray().apply {
            names.forEach { put(JSONObject().put("name", it).put("browser_download_url", "https://github.com/x/releases/download/v1/$it")) }
        },
    )

    @Test fun picksTheTargetApkNotTheStagingOne() {
        val url = TargetUpdater.pickApk(release("NOOP-android-v12.2.2.apk", "Target-android-v12.2.2.apk"))
        assertEquals("https://github.com/x/releases/download/v1/Target-android-v12.2.2.apk", url)
    }

    @Test fun noApkMeansNull() {
        assertNull(TargetUpdater.pickApk(release("NOOP-android-v12.2.2.apk")))
        assertNull(TargetUpdater.pickApk(JSONObject()))
    }

    @Test fun debugSuffixedInstallSeesTheNewerRelease() {
        assertTrue(UpdateCheck.isNewer("12.2.2", "12.1.4-debug"))
        assertTrue(!UpdateCheck.isNewer("12.2.2", "12.2.2-debug"))
    }
}
