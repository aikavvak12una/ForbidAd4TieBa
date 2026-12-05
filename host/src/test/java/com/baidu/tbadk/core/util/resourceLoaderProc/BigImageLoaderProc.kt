package com.baidu.tbadk.core.util.resourceLoaderProc

import java.io.File
import java.net.URI

object BigImageLoaderProc {
    @JvmStatic fun getFileInfo(source: String): File = File(URI(source))
}
