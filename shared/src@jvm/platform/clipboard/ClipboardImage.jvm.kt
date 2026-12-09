package com.mrboomdev.scrollix.platform.clipboard

import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

actual fun copyImageToClipboard(bytes: ByteArray): Boolean {
    if (bytes.isEmpty()) return false

    return runCatching {
        val image = ImageIO.read(ByteArrayInputStream(bytes)) ?: return false

        val transferable = object : Transferable {
            override fun getTransferDataFlavors(): Array<DataFlavor> =
                arrayOf(DataFlavor.imageFlavor)

            override fun isDataFlavorSupported(flavor: DataFlavor): Boolean =
                flavor == DataFlavor.imageFlavor

            override fun getTransferData(flavor: DataFlavor): Any {
                require(flavor == DataFlavor.imageFlavor) {
                    "Unsupported clipboard flavor: $flavor"
                }
                return image
            }
        }

        Toolkit.getDefaultToolkit().systemClipboard.setContents(transferable, null)
        true
    }.getOrDefault(false)
}
