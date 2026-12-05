package com.forbidad4tieba.hook.feature.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeOfflineArchivePathPolicyTest {
    @Test fun archiveAcceptsPhotoRenditionsOnlyUnderTheMatchingShard() {
        val appData = "/data/user/0/com.baidu.tieba"
        val images = "$appData/no_backup/offline_threads/library/blobs/images"
        val key = "a".repeat(64)
        assertTrue(NativeOfflineArchivePathPolicy.ownsPhotoPath(appData, "$images/aa/$key.jpg"))
        assertTrue(NativeOfflineArchivePathPolicy.ownsPhotoPath("/data/data/com.baidu.tieba", "$images/aa/$key.jpg"))
        assertTrue(NativeOfflineArchivePathPolicy.ownsPhotoPath(appData, "$images/aa/$key.orig.jpg"))
        assertTrue(NativeOfflineArchivePathPolicy.ownsPhotoPath(appData, "$images/aa/$key.prev.jpg"))
        assertTrue(NativeOfflineArchivePathPolicy.ownsPhotoPath(appData, "$images/aa/$key.gallery.jpg"))
        assertFalse(NativeOfflineArchivePathPolicy.ownsPhotoPath(appData, "$images/ab/$key.orig.jpg"))
        assertFalse(NativeOfflineArchivePathPolicy.ownsPhotoPath(appData, "$images/aa/$key.orig.tmp"))
        assertFalse(NativeOfflineArchivePathPolicy.ownsPhotoPath(appData, "$images/aa/$key.backup.jpg"))
        assertFalse(NativeOfflineArchivePathPolicy.ownsPhotoPath(appData, "${images.replace("/images", "/avatars")}/aa/$key.jpg"))
        assertFalse(NativeOfflineArchivePathPolicy.ownsPhotoPath(appData, "$images/aa/../aa/$key.jpg"))
        assertFalse(NativeOfflineArchivePathPolicy.ownsPhotoPath(appData, "$appData/no_backup/offline_threads/native_offline_trial_34_media_${"a".repeat(32)}/$key"))
    }
}
